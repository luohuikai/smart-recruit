#!/usr/bin/env node
// 给已有的在招岗位补“岗位介绍”（职位亮点、关键词、“我们在找谁？”、关键职责）。
//
// 走的是 HR 发布岗位时用的同一套接口：POST /biz/jobs/detail/ai 整理出草稿，再 PUT /biz/jobs/{id} 保存。
// 所以整理规则、逐条对照岗位原文的检查、来源标记和调用日志都和 HR 手动操作完全一致，这里没有另一套实现。
//
// 用法（先启动后端，并配好大模型的 Key）：
//   node scripts/backfill-job-detail.mjs                                 # 整理还没有岗位介绍的在招岗位
//   node scripts/backfill-job-detail.mjs --all                          # 已有的也重新整理
//   node scripts/backfill-job-detail.mjs --ids 204,211                  # 只重新整理这几个岗位（不管有没有介绍）
//   node scripts/backfill-job-detail.mjs --dedupe                       # 关闭冗余的岗位（三条规则见 duplicateIds）
//   node scripts/backfill-job-detail.mjs --out sql/job_detail_data.sql  # 整理后导出成 SQL，新库导入演示数据后直接执行
//   node scripts/backfill-job-detail.mjs --budget 360                  # 最多整理 360 秒就停，没轮到的留到下一次（脚本可以接着跑）
//
// 整理岗位介绍不需要很强的模型，免费或便宜的就够，例如智谱：
//   $env:LLM_MODEL="glm-4.5-flash"
// 免费模型对并发有限制，并发高了会返回 429。CONCURRENCY 是同时整理几个岗位（默认 2），一般不用改。
//
// 岗位属于哪个 HR 就用哪个 HR 的账号保存：演示账号的密码默认 123456（可用 HR_PASSWORD 指定），
// 这些账号已有的登录会失效。每次整理在 ai_call_log 里留一行。
// 降级成本地规则的结果默认不保存（加 --allow-rule 才保存）。
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const argv = process.argv.slice(2);
const option = (name, fallback) => {
    const index = argv.indexOf(name);
    return index >= 0 && argv[index + 1] ? argv[index + 1] : fallback;
};
const BASE = process.env.BASE_URL || `http://127.0.0.1:${process.env.GATEWAY_PORT || 8080}/api`;
const ALL = argv.includes('--all');
const DEDUPE = argv.includes('--dedupe');
const ALLOW_RULE = argv.includes('--allow-rule');
const OUT = option('--out');
// 只整理这些岗位（逗号分隔的 ID），已有的介绍也重新整理：用来重整个别出了问题的岗位
const IDS = option('--ids', '').split(',').map((id) => Number(id.trim())).filter((id) => Number.isInteger(id) && id > 0);
// 这次最多整理多少秒；0 表示不限
const BUDGET_SECONDS = Number(option('--budget', '0'));
// 同时整理几个岗位。免费的模型并发高了会被限流（429），所以默认只开 2 个
const CONCURRENCY = Number(process.env.CONCURRENCY || 2);
// 同一个岗位因为模型限流而降级时，最多隔一会儿再整理几次
const MAX_MODEL_TRIES = 4;
const DB_USER = process.env.DB_USER || 'root';
const DB_NAME = process.env.DB_NAME || 'smart_recruit';
const DB_PASSWORD = process.env.DB_PASSWORD || '123456';
const HR_PASSWORD = process.env.HR_PASSWORD || '123456';

/**
 * 冗余岗位的判定。去重和导出用的都是这一套规则，所以不管 --dedupe 是哪一次运行的，导出的 SQL 都一样。
 * 只关闭、不删除，投递和面试记录不受影响：
 *   1. 同一企业里名称相同的岗位，除了内容最全的那个（内容一样多时是先发布的，ID 小），其余都算冗余；
 *   2. 职责和别的职位名称的岗位一字不差（套话式的职责，看不出这个岗位具体做什么），而别的企业有同名的、
 *      职责写得不一样的岗位：套话的这个算冗余；
 *   3. 不同企业里名称相同、职责和要求又高度相似（字符二元组的 Jaccard 不低于 0.6）的岗位，每一组最多留 2 个。
 * onlyPublished 为 true 时只看还在招的岗位（去重时用），否则连同已经关闭的一起算（导出时用）
 */
function duplicateIds(onlyPublished) {
    const rows = query(`SELECT JSON_OBJECT('id', j.id, 'company', j.company_id, 'title', j.title, 'description', j.description,
        'requirements', j.requirements, 'length', CHAR_LENGTH(j.description) + CHAR_LENGTH(j.requirements))
        FROM job j WHERE j.status IN (${onlyPublished ? "'PUBLISHED'" : "'PUBLISHED', 'CLOSED'"})`);
    const closed = new Set();
    const rank = (job) => job.length * 1e6 - job.id;
    const better = (a, b) => rank(a) > rank(b);
    const byTitle = new Map();
    for (const row of rows) {
        if (!byTitle.has(row.title)) byTitle.set(row.title, []);
        byTitle.get(row.title).push(row);
    }
    const kept = () => rows.filter((job) => !closed.has(job.id));

    for (const jobs of byTitle.values()) {
        for (const job of jobs) {
            if (jobs.some((other) => other !== job && other.company === job.company && better(other, job))) closed.add(job.id);
        }
    }

    // 一段职责出现在几个职位名称下：出现在两个及以上，说明它不是为这个岗位写的
    const titlesOf = new Map();
    for (const job of kept()) {
        if (!titlesOf.has(job.description)) titlesOf.set(job.description, new Set());
        titlesOf.get(job.description).add(job.title);
    }
    const boilerplate = (job) => titlesOf.get(job.description)?.size >= 2;
    for (const job of kept()) {
        const hasSpecificTwin = byTitle.get(job.title).some((other) => other !== job && !closed.has(other.id)
            && other.description !== job.description && !boilerplate(other));
        if (boilerplate(job) && hasSpecificTwin) closed.add(job.id);
    }

    const grams = (text) => {
        const out = new Set();
        const clean = `${text.description || ''}${text.requirements || ''}`.toLowerCase().replace(/\s+/g, '');
        for (let i = 0; i < clean.length - 1; i++) out.add(clean.slice(i, i + 2));
        return out;
    };
    const similar = (a, b) => {
        let hit = 0;
        for (const gram of a) if (b.has(gram)) hit++;
        return hit / (a.size + b.size - hit);
    };
    for (const jobs of byTitle.values()) {
        const left = kept().filter((job) => jobs.includes(job));
        if (left.length < 3) continue;
        const sets = left.map(grams);
        const parent = left.map((_, i) => i);
        const find = (i) => (parent[i] === i ? i : (parent[i] = find(parent[i])));
        for (let i = 0; i < left.length; i++) {
            for (let k = i + 1; k < left.length; k++) {
                if (similar(sets[i], sets[k]) >= 0.6) parent[find(i)] = find(k);
            }
        }
        const groups = new Map();
        left.forEach((job, i) => {
            const root = find(i);
            if (!groups.has(root)) groups.set(root, []);
            groups.get(root).push(job);
        });
        for (const group of groups.values()) {
            group.sort((a, b) => rank(b) - rank(a));
            group.slice(2).forEach((job) => closed.add(job.id));
        }
    }
    return [...closed].sort((a, b) => a - b);
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** 每行一个 JSON 对象的查询（SQL 里自己用 JSON_OBJECT 拼好） */
function query(sql) {
    const res = spawnSync(process.env.MYSQL_BIN || 'mysql', [
        '-u', DB_USER, '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names', DB_NAME,
    ], { input: sql, encoding: 'utf8', env: { ...process.env, MYSQL_PWD: DB_PASSWORD } });
    if (res.error || res.status !== 0) {
        throw new Error(`SQL 执行失败：${res.error?.message || (res.stderr || '').trim().slice(0, 200)}`);
    }
    return res.stdout.split(/\r?\n/).filter((line) => line !== '').map((line) => JSON.parse(line));
}

async function request(token, method, urlPath, body) {
    const headers = {};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (token) headers.Authorization = 'Bearer ' + token;
    try {
        const res = await fetch(BASE + urlPath, {
            method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(180000),
        });
        const json = await res.json().catch(() => null);
        return { http: res.status, code: json?.code, message: json?.message, data: json?.data };
    } catch (err) {
        return { http: 0, code: 0, message: err.message };
    }
}

/** 被限流（429）或网关一时不通时等一会儿再试；业务错误直接抛出 */
async function withRetry(label, send) {
    for (let attempt = 1; ; attempt++) {
        const res = await send();
        const transient = res.http === 429 || res.code === 429 || res.http === 0 || res.http >= 502;
        if (!transient || attempt >= 6) return res;
        console.log(`  ${label}：HTTP ${res.http} code=${res.code}，第 ${attempt} 次重试`);
        await sleep(res.http === 429 || res.code === 429 ? 2500 * attempt : 2000);
    }
}

/** 发给接口的岗位内容：和 HR 在表单里填的一样 */
function contentOf(job) {
    return {
        title: job.title, category: job.category, city: job.city, salaryMin: job.salaryMin, salaryMax: job.salaryMax,
        jobType: job.jobType, educationReq: job.educationReq, experienceReq: job.experienceReq, headcount: job.headcount,
        skills: job.skills, description: job.description, requirements: job.requirements, status: job.status,
    };
}

async function organize(token, job) {
    const content = contentOf(job);
    let draft;
    let meta;
    for (let attempt = 1; ; attempt++) {
        draft = await withRetry(`#${job.id} 整理`, () => request(token, 'POST', '/biz/jobs/detail/ai', content));
        if (draft.code !== 200) throw new Error(`整理失败：HTTP ${draft.http} code=${draft.code} ${draft.message || ''}`);
        meta = (draft.data || {}).aiMeta || {};
        // 模型服务限流时后端会降级成规则结果（MODEL_ERROR）：隔一会儿再整理一次，几次都不行才放弃
        if (ALLOW_RULE || meta.source === 'MODEL' || meta.fallbackReason !== 'MODEL_ERROR' || attempt >= MAX_MODEL_TRIES) break;
        await sleep(3000 * attempt);
    }
    const detail = draft.data || {};
    const hasContent = ['highlights', 'keywords', 'responsibilities'].some((key) => (detail[key] || []).length) || !!detail.lookingFor;
    if (!hasContent) return 'empty';
    if (meta.source !== 'MODEL' && !ALLOW_RULE) {
        const notConfigured = meta.fallbackReason === 'NOT_CONFIGURED';
        throw Object.assign(new Error(notConfigured ? '没有配置大模型 Key：服务是按本地规则启动的' : '大模型调用失败，降级为规则的结果不保存'),
            { outcome: notConfigured ? 'rule-not-configured' : 'rule-model-error' });
    }
    const saved = await withRetry(`#${job.id} 保存`, () => request(token, 'PUT', `/biz/jobs/${job.id}`, {
        ...content,
        highlights: detail.highlights || [], keywords: detail.keywords || [], lookingFor: detail.lookingFor || '',
        responsibilities: detail.responsibilities || [], detailSource: meta.source,
    }));
    if (saved.code !== 200) throw new Error(`保存失败：HTTP ${saved.http} code=${saved.code} ${saved.message || ''}`);
    return 'saved';
}

/**
 * 从队列里一个一个取岗位整理，最多 CONCURRENCY 个同时进行。超过时间预算 or 遇到“没配 Key”时就不再取新的
 */
async function drain(queue, stats, problems, stop, started, budgetMs) {
    let done = 0;
    async function worker() {
        while (queue.length && !stop.reason) {
            if (budgetMs && Date.now() - started > budgetMs) break;
            const { hr, job } = queue.shift();
            try {
                const outcome = await organize(hr.token, job);
                stats[outcome] = (stats[outcome] || 0) + 1;
                if (outcome !== 'saved') problems.push({ id: job.id, title: job.title, outcome });
            } catch (err) {
                const outcome = err.outcome || 'error';
                stats[outcome] = (stats[outcome] || 0) + 1;
                problems.push({ id: job.id, title: job.title, outcome: outcome === 'error' ? 'error: ' + err.message : outcome });
                if (outcome === 'error') console.log(`  ✗ #${job.id} ${job.title}：${err.message}`);
                // 没配 Key 时每个岗位都会这样，继续跑没有意义
                if (outcome === 'rule-not-configured') stop.reason = err.message;
            }
            done++;
            if (done % 10 === 0 || queue.length === 0) {
                console.log(`  已处理 ${done}，排队中 ${queue.length}`);
            }
        }
    }
    await Promise.all(Array.from({ length: Math.min(CONCURRENCY, queue.length) }, worker));
    if (stop.reason) throw new Error(stop.reason);
    return done;
}

const sqlString = (text) => "'" + String(text).replaceAll('\\', '\\\\').replaceAll("'", "\\'").replaceAll('\n', '\\n').replaceAll('\r', '') + "'";

/** 空数组存 NULL，和 HR 手动保存时一致：这一块没有内容 */
function listValue(json) {
    let items;
    try {
        items = JSON.parse(json || '[]');
    } catch {
        items = [];
    }
    return Array.isArray(items) && items.length ? sqlString(json) : 'NULL';
}

function exportSql(rows, closed, model) {
    const lines = [
        '-- ============================================================',
        '-- 演示数据的岗位介绍（职位亮点、关键词、“我们在找谁？”、关键职责）',
        '-- 来源: scripts/backfill-job-detail.mjs 用大模型逐个整理。正文是中文的岗位，每一条都由程序对照过岗位原文，对不上的没有采用；',
        '--       正文是英文的岗位由模型翻译成中文（另有 2 个岗位的“我们在找谁”里夹着的英文人工改成了中文）',
        '-- 用途: 新库导入演示数据后执行本文件，岗位详情页就有整理好的岗位介绍，不需要再调用大模型',
        '-- 幂等性: 可以重复执行（按岗位 ID 覆盖写）',
        `-- 生成时间: ${new Date().toISOString().slice(0, 10)}   模型: ${model || '未知'}`,
        '-- ============================================================',
        'USE smart_recruit;',
        '',
    ];
    if (closed.length) {
        lines.push('-- 冗余的岗位只关闭、不删除（投递和面试记录不受影响）。三条规则：同一企业里名称相同的只留内容最全的一个；',
            '-- 职责是和别的职位名称一字不差的套话、而别的企业有同名且写了具体职责的岗位；不同企业里名称相同、正文高度相似的每组最多留 2 个');
        lines.push(`UPDATE job SET status = 'CLOSED' WHERE id IN (${closed.join(', ')});`, '');
    }
    lines.push('-- 岗位介绍');
    for (const row of rows) {
        lines.push(`UPDATE job SET highlights_json = ${listValue(row.highlights)}, keywords_json = ${listValue(row.keywords)}, `
            + `looking_for = ${row.lookingFor == null ? 'NULL' : sqlString(row.lookingFor)}, `
            + `responsibilities_json = ${listValue(row.responsibilities)}, detail_source = ${sqlString(row.source)} WHERE id = ${row.id};`);
    }
    return lines.join('\n') + '\n';
}

async function main() {
    if (DEDUPE) {
        const published = query(`SELECT JSON_OBJECT('id', j.id) FROM job j WHERE j.status = 'PUBLISHED'`).length;
        const closed = duplicateIds(true);
        if (closed.length) {
            query(`UPDATE job SET status = 'CLOSED' WHERE id IN (${closed.join(', ')})`);
        }
        console.log(`[去重] 在招岗位 ${published} 个，按三条冗余规则关闭了 ${closed.length} 个，剩 ${published - closed.length} 个`);
    }
    const condition = IDS.length
        ? ` AND j.id IN (${IDS.join(', ')})`
        : ALL ? '' : ` AND j.highlights_json IS NULL AND j.keywords_json IS NULL AND j.looking_for IS NULL AND j.responsibilities_json IS NULL`;
    const jobs = query(`SELECT JSON_OBJECT('id', j.id, 'hr', j.hr_user_id, 'username', u.username, 'title', j.title, 'category', j.category,
        'city', j.city, 'salaryMin', j.salary_min, 'salaryMax', j.salary_max, 'jobType', j.job_type, 'educationReq', j.education_req,
        'experienceReq', j.experience_req, 'headcount', j.headcount, 'skills', j.skills, 'description', j.description,
        'requirements', j.requirements, 'status', j.status)
        FROM job j JOIN sys_user u ON u.id = j.hr_user_id WHERE j.status = 'PUBLISHED' ${condition} ORDER BY j.id`);
    console.log(`入口 ${BASE}；要整理的在招岗位 ${jobs.length} 个${ALL ? '（全部重新整理）' : ''}`);
    if (jobs.length === 0) {
        console.log('没有需要整理的岗位。');
    }
    const byHr = new Map();
    const active = [];
    for (const job of jobs) {
        if (!byHr.has(job.username)) byHr.set(job.username, { username: job.username, token: null, jobs: [] });
        byHr.get(job.username).jobs.push(job);
    }
    for (const hr of byHr.values()) {
        const res = await request(null, 'POST', '/user/auth/login', { username: hr.username, password: HR_PASSWORD });
        hr.token = res.data?.token || null;
        if (hr.token) active.push(hr);
        if (!hr.token) console.log(`  ${hr.username} 登录失败：HTTP ${res.http} code=${res.code} ${res.message || ''}`);
    }
    if (jobs.length > 0 && active.length === 0) {
        throw new Error('没有一个 HR 账号能登录：后端没有启动（或入口不对），或者 HR_PASSWORD 不对');
    }
    for (const hr of byHr.values()) {
        if (!hr.token) console.log(`  [跳过] ${hr.username} 的 ${hr.jobs.length} 个岗位`);
    }
    // 队列按 HR 轮流排：同一时刻并发的请求落在不同 HR 上，每个账号都离“每用户每分钟 30 次”的限流远一点
    const queue = [];
    for (let round = 0; active.some((hr) => round < hr.jobs.length); round++) {
        for (const hr of active) {
            if (round < hr.jobs.length) queue.push({ hr, job: hr.jobs[round] });
        }
    }
    const started = Date.now();
    const stats = {};
    const problems = [];
    const stop = { reason: '' };
    const done = await drain(queue, stats, problems, stop, started, BUDGET_SECONDS * 1000);
    console.log(`\n结果：整理并保存 ${stats.saved || 0} 个，没整理出内容 ${stats.empty || 0} 个，模型多次限流、放弃 `
        + `${stats['rule-model-error'] || 0} 个，出错 ${stats.error || 0} 个；本次处理 ${done} 个，没轮到的 ${queue.length} 个；用时 ${Math.round((Date.now() - started) / 1000)} 秒`);
    if (problems.length) {
        console.log('  ' + problems.map((p) => `#${p.id} ${p.title}（${p.outcome}）`).join('\n  '));
    }
    const coverage = query(`SELECT JSON_OBJECT(
        'published', SUM(status = 'PUBLISHED'),
        'withDetail', SUM(status = 'PUBLISHED' AND (highlights_json IS NOT NULL OR keywords_json IS NOT NULL OR looking_for IS NOT NULL OR responsibilities_json IS NOT NULL)),
        'highlights', SUM(status = 'PUBLISHED' AND highlights_json IS NOT NULL), 'keywords', SUM(status = 'PUBLISHED' AND keywords_json IS NOT NULL),
        'lookingFor', SUM(status = 'PUBLISHED' AND looking_for IS NOT NULL), 'responsibilities', SUM(status = 'PUBLISHED' AND responsibilities_json IS NOT NULL),
        'model', SUM(status = 'PUBLISHED' AND detail_source = 'MODEL'), 'rule', SUM(status = 'PUBLISHED' AND detail_source = 'RULE'))
        FROM job`)[0];
    console.log(`在招岗位 ${coverage.published} 个：有岗位介绍的 ${coverage.withDetail} 个（职位亮点 ${coverage.highlights}、关键词 ${coverage.keywords}、`
        + `我们在找谁 ${coverage.lookingFor}、关键职责 ${coverage.responsibilities}；大模型整理 ${coverage.model}、本地规则 ${coverage.rule}）`);

    if (OUT) {
        const rows = query(`SELECT JSON_OBJECT('id', j.id, 'highlights', j.highlights_json, 'keywords', j.keywords_json, 'lookingFor', j.looking_for,
            'responsibilities', j.responsibilities_json, 'source', j.detail_source)
            FROM job j WHERE j.status = 'PUBLISHED' AND (j.highlights_json IS NOT NULL OR j.keywords_json IS NOT NULL
                OR j.looking_for IS NOT NULL OR j.responsibilities_json IS NOT NULL) ORDER BY j.id`);
        const model = query(`SELECT JSON_OBJECT('model', model) FROM ai_call_log WHERE purpose = 'JOB_DETAIL' AND source = 'MODEL' ORDER BY id DESC LIMIT 1`)[0]?.model;
        const file = path.resolve(ROOT, OUT);
        fs.writeFileSync(file, exportSql(rows, duplicateIds(false), model), 'utf8');
        console.log(`已导出 ${rows.length} 个岗位的介绍到 ${path.relative(ROOT, file)}`);
    }
}

main().catch((err) => {
    console.error('\n中断：' + err.message);
    process.exit(1);
});
