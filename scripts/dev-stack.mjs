#!/usr/bin/env node
/**
 * 后端一键启停（低内存模式）
 *
 * 与 start-backend.bat / BackendLauncher 的区别：
 *   1. 每个进程使用更小的初始堆，按需增长；
 *   2. 每启动一个进程前检查系统"提交内存"余量，不足时拒绝启动并回滚已启动的进程
 *      （本机曾因提交内存耗尽导致 JVM 崩溃，见 Nacos 目录下 hs_err_pid*.log）。
 *
 * 用法:
 *   node scripts/dev-stack.mjs up                 启动 Nacos(单机) + 4 个服务，等待就绪后退出
 *   node scripts/dev-stack.mjs up --wait          同上，但阻塞到 Ctrl+C，退出时自动停止全部进程
 *   node scripts/dev-stack.mjs down               停止 4 个服务和 Nacos
 *   node scripts/dev-stack.mjs status             查看端口占用、就绪状态与内存余量
 *   node scripts/dev-stack.mjs restart <服务名>   重启指定服务（如 user-service biz-service）
 *   node scripts/dev-stack.mjs stop <服务名>      只停指定服务，Nacos 不动（重新打包前用）
 *
 * 注意：有些终端 / 自动化环境会在脚本退出时连带回收它启动的子进程，
 * 这类环境下请用 up --wait（或 node scripts/smoke-test.mjs --with-stack）。
 *
 * 只启停本项目的服务：按进程的命令行里有没有本项目的 jar 来认，不单凭端口或状态文件里的 PID。
 * 端口被别的程序占着时（例如另一个项目的开发服务器也用 8080），up 会在启动任何进程之前报错，down 不会去结束它。
 *
 * 环境变量:
 *   JAVA_HOME            JDK 目录（默认取 PATH 上的 java）
 *   NACOS_HOME           Nacos 目录（默认 D:\nacos-server-2.3.2）
 *   MIN_FREE_COMMIT_MB   启动每个进程前要求的最低提交内存余量，默认 700
 *   大模型 Key           agent-service 启动时读 backend/secrets.env（不进 git），没有这个文件时才读环境变量
 *                        LLM_API_KEY（或原来的 DEEPSEEK_API_KEY），本脚本原样透传环境变量。都没有则 AI 能力走本地规则降级
 *   GATEWAY_PORT         网关端口，默认 8080。8080 被别的程序占着时换一个（如 18080），其余服务的端口不变
 */

import { spawn, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const BACKEND = path.join(ROOT, 'backend');
const LOG_DIR = path.join(BACKEND, 'logs');
const STATE_FILE = path.join(LOG_DIR, 'dev-stack.json');

const NACOS_HOME = process.env.NACOS_HOME || 'D:\\nacos-server-2.3.2';
const MIN_FREE_COMMIT_MB = Number(process.env.MIN_FREE_COMMIT_MB || 700);
const NACOS_READINESS = 'http://127.0.0.1:8848/nacos/v1/console/health/readiness';
// 网关端口可以用 GATEWAY_PORT 改，用于 8080 被别的程序占着的时候（例如另一个项目的开发服务器）；
// 其余服务的端口固定，它们之间靠 Nacos 按服务名发现，不受网关端口影响
const GATEWAY_PORT = Number(process.env.GATEWAY_PORT || 8080);
const GATEWAY_LOGIN = `http://127.0.0.1:${GATEWAY_PORT}/api/user/auth/login`;

const NACOS = { name: 'nacos', port: 8848 };
// 启动顺序与 BackendLauncher 一致：user -> biz -> agent -> gateway
const SERVICES = [
    { name: 'user-service', port: 8081 },
    { name: 'biz-service', port: 8082 },
    { name: 'agent-service', port: 8083 },
    { name: 'gateway', port: GATEWAY_PORT },
];

const SERVICE_JVM_OPTS = [
    '-Xms32m', '-Xmx256m', '-XX:MaxMetaspaceSize=128m', '-XX:ReservedCodeCacheSize=48m',
    '-Xss512k', '-XX:+UseSerialGC', '-XX:-UsePerfData',
];
const NACOS_JVM_OPTS = [
    '-Xms256m', '-Xmx448m', '-Xmn160m', '-XX:MaxMetaspaceSize=192m', '-XX:ReservedCodeCacheSize=64m',
    '-XX:+UseSerialGC', '-XX:-UsePerfData',
];

const isWindows = process.platform === 'win32';

function javaExe() {
    if (process.env.JAVA_HOME) {
        return path.join(process.env.JAVA_HOME, 'bin', isWindows ? 'java.exe' : 'java');
    }
    return 'java';
}

function portOpen(port) {
    return new Promise((resolve) => {
        const socket = net.connect({ host: '127.0.0.1', port });
        const finish = (ok) => {
            socket.destroy();
            resolve(ok);
        };
        socket.setTimeout(600, () => finish(false));
        socket.on('connect', () => finish(true));
        socket.on('error', () => finish(false));
    });
}

async function waitPort(port, timeoutSeconds) {
    const deadline = Date.now() + timeoutSeconds * 1000;
    while (Date.now() < deadline) {
        if (await portOpen(port)) {
            return true;
        }
        await sleep(1000);
    }
    return false;
}

/** 系统提交内存剩余（MB）；无法读取时返回 null */
function freeCommitMb() {
    if (!isWindows) {
        return null;
    }
    const out = spawnSync('powershell', ['-NoProfile', '-Command',
        '(Get-CimInstance Win32_OperatingSystem).FreeVirtualMemory'], { encoding: 'utf8' });
    const kb = Number((out.stdout || '').trim());
    return Number.isFinite(kb) && kb > 0 ? Math.round(kb / 1024) : null;
}

function assertMemory(name) {
    const free = freeCommitMb();
    if (free !== null && free < MIN_FREE_COMMIT_MB) {
        throw new Error(`提交内存余量不足（剩余 ${free} MB，要求 ≥ ${MIN_FREE_COMMIT_MB} MB），拒绝启动 ${name}。`
            + '请先关闭一些占内存的程序，或调低 MIN_FREE_COMMIT_MB。');
    }
    return free;
}

function readState() {
    try {
        return JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'));
    } catch {
        return {};
    }
}

function writeState(state) {
    fs.mkdirSync(LOG_DIR, { recursive: true });
    fs.writeFileSync(STATE_FILE, JSON.stringify(state, null, 2));
}

/** 按监听端口查找进程 PID（状态文件丢失时兜底） */
function findPidByPort(port) {
    const out = spawnSync('netstat', ['-ano', '-p', 'tcp'], { encoding: 'utf8' });
    for (const line of (out.stdout || '').split(/\r?\n/)) {
        const parts = line.trim().split(/\s+/);
        // 形如: TCP 0.0.0.0:8081 0.0.0.0:0 LISTENING 12345
        if (parts.length >= 5 && parts[3] === 'LISTENING' && parts[1].endsWith(':' + port)) {
            const pid = Number(parts[4]);
            if (pid > 0) {
                return pid;
            }
        }
    }
    return null;
}

/** 名称对应的服务：Nacos 或 4 个服务之一 */
function targetNamed(name) {
    return [NACOS, ...SERVICES].find((t) => t.name === name);
}

const processInfoCache = new Map();

/** 进程的名称与命令行；进程已退出或读不到时返回 null */
function processInfo(pid) {
    if (!pid || processInfoCache.has(pid)) {
        return processInfoCache.get(pid) ?? null;
    }
    const out = isWindows
        ? spawnSync('powershell', ['-NoProfile', '-Command',
            `Get-CimInstance Win32_Process -Filter "ProcessId=${pid}" | Select-Object Name,CommandLine | ConvertTo-Json -Compress`],
            { encoding: 'utf8' })
        : spawnSync('ps', ['-p', String(pid), '-o', 'args='], { encoding: 'utf8' });
    let info = null;
    try {
        if (isWindows) {
            const found = JSON.parse(out.stdout);
            info = found?.Name ? { name: found.Name, commandLine: found.CommandLine || '' } : null;
        } else {
            const args = (out.stdout || '').trim();
            info = args ? { name: args.split(/\s+/)[0], commandLine: args } : null;
        }
    } catch {
        info = null;
    }
    processInfoCache.set(pid, info);
    return info;
}

/** 这个进程是不是 target 对应的服务：命令行里带着本项目的 jar，或者 IDE 启动时的模块编译目录。
 *  不能只凭端口或状态文件里的 PID 判断：端口可能被别的程序占着，旧 PID 也可能已经分给了别的进程 */
function isOurProcess(target, info) {
    if (!info) {
        return false;
    }
    const commandLine = info.commandLine.replace(/\//g, '\\');
    if (target === NACOS) {
        return commandLine.includes('nacos-server.jar');
    }
    return commandLine.includes(`${target.name}-1.0.0.jar`) || commandLine.includes(`\\${target.name}\\target\\`);
}

function describe(info) {
    return info ? `，${info.name}` : '';
}

/** pid 的子进程 PID（只看一层）。PATH 上的 java 可能只是个转发器，真正的 JVM 是它启动的子进程 */
function childPids(pid) {
    const out = isWindows
        ? spawnSync('powershell', ['-NoProfile', '-Command',
            `@(Get-CimInstance Win32_Process -Filter "ParentProcessId=${pid}" | Select-Object -ExpandProperty ProcessId) | ConvertTo-Json -Compress`],
            { encoding: 'utf8' })
        : spawnSync('ps', ['-o', 'pid=', '--ppid', String(pid)], { encoding: 'utf8' });
    const text = (out.stdout || '').trim();
    if (!text) {
        return [];
    }
    try {
        return (isWindows ? [].concat(JSON.parse(text)) : text.split(/\s+/)).map(Number).filter((n) => n > 0);
    } catch {
        return [];
    }
}

/** 端口被不是本项目的进程占着时，返回 { pid, info }；端口空闲、或者占用者就是对应的服务时返回 null */
async function foreignOccupant(target) {
    if (!(await portOpen(target.port))) {
        return null;
    }
    const pid = findPidByPort(target.port);
    const info = processInfo(pid);
    return isOurProcess(target, info) ? null : { pid, info };
}

function occupiedMessage(target, occupant) {
    return `端口 ${target.port} 已被其它程序占用（PID ${occupant.pid ?? '未知'}${describe(occupant.info)}），无法启动 ${target.name}`;
}

async function startProcess({ name, args, cwd, logFile, port, timeoutSeconds }) {
    if (await portOpen(port)) {
        const occupant = await foreignOccupant(targetNamed(name));
        if (occupant) {
            throw new Error(`${occupiedMessage(targetNamed(name), occupant)}。请先结束占用端口的程序，或让它换一个端口`);
        }
        console.log(`[跳过] ${name} 已在运行（端口 ${port}），不重复启动`);
        return false;
    }
    const free = assertMemory(name);
    fs.mkdirSync(path.dirname(logFile), { recursive: true });
    const logFd = fs.openSync(logFile, 'w');
    const child = spawn(javaExe(), args, {
        cwd,
        env: process.env,
        stdio: ['ignore', logFd, logFd],
        windowsHide: true,
        // 必须脱离本进程：Node 在 Windows 上会把没有 detached 的子进程放进一个“父进程一退出就全部结束”的 Job 里，
        // 本脚本打印“就绪”后一退出，刚启动的服务就全被带走。脱离之后服务在脚本退出后继续运行，用 stop / down 停
        detached: true,
    });
    child.on('error', (err) => console.error(`[错误] ${name} 启动失败: ${err.message}`));
    // 不让子进程拖住本脚本：就绪检查完成后由 startProcess 返回，脚本即可退出
    child.unref();
    const state = readState();
    state[name] = { pid: child.pid, port, startedAt: new Date().toISOString() };
    writeState(state);
    console.log(`[启动] ${name} PID ${child.pid}（启动前提交内存余量 ${free ?? '未知'} MB，日志 ${path.relative(ROOT, logFile)}）`);
    if (!(await waitPort(port, timeoutSeconds))) {
        throw new Error(`${name} 在 ${timeoutSeconds} 秒内未监听端口 ${port}，请查看日志 ${logFile}`);
    }
    return true;
}

async function nacosReady() {
    try {
        const res = await fetch(NACOS_READINESS, { signal: AbortSignal.timeout(3000) });
        return res.ok;
    } catch {
        return false;
    }
}

/** 参数与 Nacos 官方 startup.cmd -m standalone 保持一致，仅调小了 JVM 内存 */
async function startNacos() {
    if (await nacosReady()) {
        console.log('[跳过] Nacos 已在运行');
        return false;
    }
    const home = NACOS_HOME;
    const jar = path.join(home, 'target', 'nacos-server.jar');
    if (!fs.existsSync(jar)) {
        throw new Error(`未找到 ${jar}，请用环境变量 NACOS_HOME 指定 Nacos 目录`);
    }
    return startProcess({
        name: NACOS.name,
        args: [
            ...NACOS_JVM_OPTS,
            '-Dnacos.standalone=true',
            `-Dloader.path=${home}/plugins,${home}/plugins/health,${home}/plugins/cmdb,${home}/plugins/selector`,
            `-Dnacos.home=${home}`,
            '-jar', jar,
            `--spring.config.additional-location=file:${home}/conf/`,
            `--logging.config=${home}/conf/nacos-logback.xml`,
            'nacos.nacos',
        ],
        cwd: path.join(home, 'bin'),
        logFile: path.join(LOG_DIR, 'dev-nacos.log'),
        port: NACOS.port,
        timeoutSeconds: 120,
    });
}

async function startService(service) {
    const moduleDir = path.join(BACKEND, service.name);
    const jar = path.join(moduleDir, 'target', `${service.name}-1.0.0.jar`);
    if (!fs.existsSync(jar)) {
        throw new Error(`未找到 ${jar}，请先在 backend 目录执行 mvn -DskipTests package`);
    }
    // 网关的端口来自环境变量，用启动参数覆盖 application.yml 里的固定值
    const overrides = service.name === 'gateway' ? [`--server.port=${service.port}`] : [];
    return startProcess({
        name: service.name,
        args: [...SERVICE_JVM_OPTS, '-jar', jar, ...overrides],
        cwd: moduleDir,
        logFile: path.join(LOG_DIR, `dev-${service.name}.log`),
        port: service.port,
        timeoutSeconds: 120,
    });
}

/** 网关能读到 Nacos 实例并把请求转发到 user-service 才算真正就绪 */
async function waitGatewayRouting(timeoutSeconds) {
    const deadline = Date.now() + timeoutSeconds * 1000;
    while (Date.now() < deadline) {
        try {
            const res = await fetch(GATEWAY_LOGIN, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: '{}',
                signal: AbortSignal.timeout(5000),
            });
            const body = await res.json();
            if (typeof body.code === 'number' && body.code !== 503) {
                return true;
            }
        } catch {
            // 网关或下游尚未就绪，继续等待
        }
        await sleep(1000);
    }
    return false;
}

/** 结束进程；waitForPort 为 true 时等到端口释放（调用方确认过它就是端口的占用者） */
function stopPid(pid, port, waitForPort = true) {
    try {
        process.kill(pid);
    } catch (err) {
        if (err.code !== 'ESRCH') {
            console.error(`[错误] 停止 PID ${pid} 失败: ${err.message}`);
        }
    }
    return waitForPort ? waitPortClosed(port, 15) : true;
}

function waitPortClosed(port, timeoutSeconds) {
    const deadline = Date.now() + timeoutSeconds * 1000;
    return new Promise((resolve) => {
        const tick = async () => {
            if (!(await portOpen(port)) || Date.now() > deadline) {
                resolve(true);
                return;
            }
            setTimeout(tick, 500);
        };
        tick();
    });
}

async function stopOne(target) {
    const state = readState();
    const recorded = state[target.name]?.pid;
    // 按端口找一遍，再看状态文件里记下的 PID 及其子进程：服务还在启动、没来得及监听端口时，只有后者找得到它。
    // 记下的 PID 可能是 java 转发器，真正的 JVM 是它的子进程，所以子进程也要算进来
    const owner = findPidByPort(target.port);
    const candidates = [...new Set([owner, recorded, ...(recorded ? childPids(recorded) : [])]
        .filter(Boolean))];
    let stopped = false;
    for (const pid of candidates) {
        const info = processInfo(pid);
        if (isOurProcess(target, info)) {
            console.log(`[停止] ${target.name} PID ${pid}`);
            await stopPid(pid, target.port, pid === owner);
            stopped = true;
        } else if (pid === owner) {
            console.log(`[跳过] 端口 ${target.port} 上的进程（PID ${pid}${describe(info)}）不是 ${target.name}，没有停止它`);
        }
    }
    if (recorded) {
        delete state[target.name];
        writeState(state);
    }
    return stopped;
}

export async function up() {
    // 先把所有端口检查一遍：有端口被别的程序占着就一次列全并报错，一个进程都不启动
    const conflicts = [];
    for (const target of [NACOS, ...SERVICES]) {
        const occupant = await foreignOccupant(target);
        if (occupant) {
            conflicts.push(occupiedMessage(target, occupant));
        }
    }
    if (conflicts.length) {
        throw new Error(`${conflicts.join('；')}。请先结束占用端口的程序，或让它们换一个端口；网关端口可以用 GATEWAY_PORT 改`);
    }
    await startNacos();
    for (const service of SERVICES) {
        await startService(service);
    }
    if (!(await waitGatewayRouting(90))) {
        throw new Error('网关在 90 秒内未能把请求转发到 user-service，请查看 logs/dev-gateway.log');
    }
    console.log(`[就绪] 统一入口 http://127.0.0.1:${GATEWAY_PORT}/api，提交内存余量 ${freeCommitMb() ?? '未知'} MB`);
}

export async function down() {
    for (const service of [...SERVICES].reverse()) {
        await stopOne(service);
    }
    await stopOne(NACOS);
    console.log('[完成] 后端服务与 Nacos 已停止');
}

export async function restart(names) {
    const targets = knownServices(names);
    if (!(await nacosReady())) {
        throw new Error('Nacos 未运行，请先执行 up');
    }
    for (const service of targets) {
        await stopOne(service);
        await startService(service);
    }
    console.log(`[就绪] 已重启 ${names.join(', ')}`);
}

/** 只停指定的服务，Nacos 不动：重新打包之前用（服务在运行时 jar 被占着，打不了包） */
export async function stop(names) {
    for (const service of knownServices(names)) {
        await stopOne(service);
    }
    console.log(`[完成] 已停止 ${names.join(', ')}（Nacos 没有动）`);
}

function knownServices(names) {
    const targets = SERVICES.filter((s) => names.includes(s.name));
    if (targets.length !== names.length) {
        throw new Error(`未知的服务名: ${names.join(', ')}（可选: ${SERVICES.map((s) => s.name).join(', ')}）`);
    }
    return targets;
}

export async function status() {
    const state = readState();
    const rows = [NACOS, ...SERVICES].map((t) => {
        const pid = findPidByPort(t.port);
        let state = '未运行';
        if (pid) {
            const info = processInfo(pid);
            state = isOurProcess(t, info) ? `运行中 (PID ${pid})` : `被其它程序占用 (PID ${pid}${describe(info)})`;
        }
        return `${t.name.padEnd(14)} 端口 ${String(t.port).padEnd(5)} ${state}`;
    });
    console.log(rows.join('\n'));
    console.log(`提交内存余量 ${freeCommitMb() ?? '未知'} MB（要求 ≥ ${MIN_FREE_COMMIT_MB} MB）`);
}

function sleep(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

async function main(argv) {
    const [command, ...rest] = argv;
    switch (command) {
        case 'up':
            try {
                await up();
            } catch (err) {
                console.error(`[错误] ${err.message}`);
                console.error('[回滚] 正在停止本次已启动的进程...');
                await down();
                process.exit(1);
            }
            if (rest.includes('--wait')) {
                console.log('按 Ctrl+C 停止全部进程...');
                // 子进程已 unref，事件循环里没有其它引用时进程会直接退出；挂一个定时器把本进程留在前台
                const keepAlive = setInterval(() => {}, 60000);
                await new Promise((resolve) => {
                    process.on('SIGINT', () => resolve());
                    process.on('SIGTERM', () => resolve());
                });
                clearInterval(keepAlive);
                await down();
            }
            break;
        case 'down':
            await down();
            break;
        case 'restart':
            if (rest.length === 0) {
                console.error('用法: node scripts/dev-stack.mjs restart <服务名...>');
                process.exit(1);
            }
            try {
                await restart(rest);
            } catch (err) {
                console.error(`[错误] ${err.message}`);
                process.exit(1);
            }
            break;
        case 'stop':
            if (rest.length === 0) {
                console.error('用法: node scripts/dev-stack.mjs stop <服务名...>');
                process.exit(1);
            }
            try {
                await stop(rest);
            } catch (err) {
                console.error(`[错误] ${err.message}`);
                process.exit(1);
            }
            break;
        case 'status':
            await status();
            break;
        default:
            console.log('用法: node scripts/dev-stack.mjs up [--wait] | down | status | restart <服务名...> | stop <服务名...>');
            process.exit(command ? 1 : 0);
    }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    main(process.argv.slice(2)).catch((err) => {
        console.error(`[错误] ${err.message}`);
        process.exit(1);
    });
}
