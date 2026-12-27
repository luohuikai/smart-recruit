package com.recruit.launcher;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * 智能招聘与面试评估系统 - 后端统一启动类
 *
 * 微服务架构下 4 个服务各有自己的 Spring Boot 启动类：
 *   gateway      -> com.recruit.gateway.GatewayApplication   (8080)
 *   user-service -> com.recruit.user.UserServiceApplication  (8081)
 *   biz-service  -> com.recruit.biz.BizServiceApplication    (8082)
 *   agent-service-> com.recruit.agent.AgentServiceApplication(8083)
 *
 * 本类用于「一键启动整个后端」：自动启动 Nacos（单机模式）并依次拉起 4 个服务，
 * 每个服务日志输出到 backend/logs/{服务名}.log，Ctrl+C 结束时自动回收子进程。
 *
 * 使用方式：
 *   1) IDE 中直接运行 main 方法（工作目录任意，自动定位 backend 目录）
 *   2) java -jar launcher/target/launcher-1.0.0.jar
 *   可选参数： --no-nacos   跳过启动 Nacos（假设 Nacos 已在运行）
 *
 * 前置条件：已执行过 mvn -DskipTests package，且 4 个服务 target 下存在可执行 jar。
 */
public class BackendLauncher {

    private static final String[] MODULES = {"user-service", "biz-service", "agent-service", "gateway"};
    private static final String[] JARS = {
            "user-service-1.0.0.jar", "biz-service-1.0.0.jar", "agent-service-1.0.0.jar", "gateway-1.0.0.jar"
    };
    private static final int[] PORTS = {8081, 8082, 8083, 8080};
    private static final String[] TITLES = {"用户服务", "业务服务", "智能体服务", "网关"};

    private static final String NACOS_HOME_DEFAULT = "D:\\nacos-server-2.3.2";
    private static final String NACOS_READINESS = "http://127.0.0.1:8848/nacos/v1/console/health/readiness";

    private static final List<Process> PROCESSES = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        boolean skipNacos = false;
        for (String a : args) {
            if ("--no-nacos".equalsIgnoreCase(a)) {
                skipNacos = true;
            }
        }
        System.out.println("============================================================");
        System.out.println("  智能招聘与面试评估系统 · 后端统一启动类 (BackendLauncher)");
        System.out.println("============================================================");

        // 1. 定位 backend 目录
        Path backendDir = findBackendDir();
        System.out.println("[定位] backend 目录: " + backendDir);

        // 2. 检查 4 个服务的 jar 是否已构建
        for (int i = 0; i < MODULES.length; i++) {
            Path jar = backendDir.resolve(MODULES[i]).resolve("target").resolve(JARS[i]);
            if (!Files.exists(jar)) {
                System.err.println("[错误] 未找到 " + jar);
                System.err.println("       请先在 backend 目录执行: mvn -DskipTests package");
                System.exit(1);
            }
        }

        // 3. 启动 Nacos（除非 --no-nacos 或已在运行）
        if (skipNacos) {
            System.out.println("[Nacos] 已指定 --no-nacos，跳过启动（要求 Nacos 已在 8848 运行）");
        } else if (nacosReady()) {
            System.out.println("[Nacos] 检测到 Nacos 已在运行，跳过启动");
        } else {
            startNacos();
        }
        if (!waitForNacos(60)) {
            System.err.println("[错误] Nacos 在 60 秒内未就绪，启动中止");
            shutdownAll();
            System.exit(1);
        }
        System.out.println("[Nacos] 就绪: " + NACOS_READINESS);

        // 4. 逐个启动 4 个微服务：等前一个端口就绪再起下一个，错开内存峰值（低内存环境更稳）
        Path logsDir = backendDir.resolve("logs");
        Files.createDirectories(logsDir);
        boolean allUp = true;
        for (int i = 0; i < MODULES.length; i++) {
            startService(backendDir, logsDir, i);
            boolean up = waitForPort(PORTS[i], 90);
            if (up) {
                System.out.println("[就绪] " + TITLES[i] + " (" + MODULES[i] + ") : http://127.0.0.1:" + PORTS[i]);
            } else {
                allUp = false;
                System.err.println("[超时] " + TITLES[i] + " (" + MODULES[i] + ") 端口 " + PORTS[i]
                        + " 90 秒内未就绪，请查看日志 " + logsDir.resolve(MODULES[i] + ".log"));
                break;
            }
        }
        if (allUp) {
            System.out.println();
            System.out.println("============================================================");
            System.out.println("  后端已全部启动，统一接口入口: http://127.0.0.1:8080/api");
            System.out.println("  gateway      : 8080   user-service : 8081");
            System.out.println("  biz-service  : 8082   agent-service: 8083");
            System.out.println("  日志目录: " + logsDir);
            System.out.println("  演示账号: seeker01/123456  hr01/123456  admin/admin123");
            System.out.println("  按 Ctrl+C 结束并停止全部服务...");
            System.out.println("============================================================");
        }

        // 6. 注册关闭钩子并阻塞
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println();
            System.out.println("[退出] 正在停止全部后端服务...");
            shutdownAll();
            System.out.println("[退出] 已停止");
        }));
        new CountDownLatch(1).await();
    }

    // ======================= Nacos =======================

    private static boolean nacosReady() {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(NACOS_READINESS))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private static void startNacos() throws IOException {
        String nacosHome = System.getenv("NACOS_HOME");
        if (nacosHome == null || nacosHome.isBlank()) {
            nacosHome = NACOS_HOME_DEFAULT;
        }
        Path bin = Paths.get(nacosHome, "bin");
        if (!Files.exists(bin.resolve("startup.cmd"))) {
            System.err.println("[错误] 未找到 Nacos: " + bin.resolve("startup.cmd") + "（可用环境变量 NACOS_HOME 指定）");
            System.exit(1);
        }
        System.out.println("[Nacos] 启动 Nacos 单机模式 (" + bin + ") ...");
        ProcessBuilder pb = new ProcessBuilder("cmd", "/c", "startup.cmd", "-m", "standalone");
        pb.directory(bin.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        PROCESSES.add(pb.start());
    }

    private static boolean waitForNacos(int timeoutSeconds) throws InterruptedException {
        for (int i = 0; i < timeoutSeconds; i++) {
            if (nacosReady()) {
                return true;
            }
            Thread.sleep(1000);
        }
        return false;
    }

    // ======================= 服务 =======================

    private static void startService(Path backendDir, Path logsDir, int index) throws IOException {
        String module = MODULES[index];
        Path moduleDir = backendDir.resolve(module);
        Path jar = moduleDir.resolve("target").resolve(JARS[index]);
        File log = logsDir.resolve(module + ".log").toFile();

        String javaExe = Paths.get(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toString();
        // 限制每个服务 JVM 堆大小并使用 SerialGC：低内存环境下减少原生内存占用，避免 OOM（errno=1455）
        ProcessBuilder pb = new ProcessBuilder(javaExe,
                "-Xms64m", "-Xmx288m", "-XX:MaxMetaspaceSize=128m", "-XX:+UseSerialGC",
                "-jar", jar.toString());
        pb.directory(moduleDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.to(log));
        Process p = pb.start();
        PROCESSES.add(p);
        System.out.println("[启动] " + TITLES[index] + " (" + module + ") jar=" + jar.getFileName()
                + " 日志=" + log.getPath());
    }

    private static boolean waitForPort(int port, int timeoutSeconds) throws InterruptedException {
        for (int i = 0; i < timeoutSeconds; i++) {
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 400);
                return true;
            } catch (IOException ignored) {
                Thread.sleep(1000);
            }
        }
        return false;
    }

    // ======================= 退出清理 =======================

    private static void shutdownAll() {
        for (int i = PROCESSES.size() - 1; i >= 0; i--) {
            Process p = PROCESSES.get(i);
            try {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
        PROCESSES.clear();
    }

    // ======================= 工具 =======================

    /**
     * 自动定位 backend 目录：
     *   - 工作目录为 backend（含 gateway/target/*.jar）→ 直接返回
     *   - 工作目录为 launcher 模块 → 上一级 backend
     *   - 工作目录为项目根（含 backend/gateway）→ 返回 backend
     */
    private static Path findBackendDir() {
        Path p = Paths.get("").toAbsolutePath();
        for (int level = 0; level < 5 && p != null; level++, p = p.getParent()) {
            if (Files.exists(p.resolve("gateway").resolve("pom.xml"))) {
                return p;
            }
            Path sub = p.resolve("backend");
            if (Files.exists(sub.resolve("gateway").resolve("pom.xml"))) {
                return sub;
            }
        }
        return Paths.get("").toAbsolutePath();
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
