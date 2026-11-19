package networkgame.server;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import networkgame.client.GameClient;
import networkgame.net.ConnectionSettings;
import networkgame.net.NetworkSecurity;
import networkgame.protocol.ProtocolTestSupport;
import networkgame.protocol.RoomCodec;

// 자식 JVM을 실행해 서버의 포트 우선순위, 운영 설정 검증, 실제 리스닝 포트를 확인한다.
/** Real child JVMs verify environment precedence and failure before identity creation. */
public final class DeploymentAcceptanceTest {
    private DeploymentAcceptanceTest() { }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--settings")) {
            System.out.println("PORT=" + ConnectionSettings.serverPort());
            System.out.println("IDENTITY_DIR=" + ConnectionSettings.identityDirectory());
            System.out.println("REQUIRE_PERSISTENT_IDENTITY=" + ConnectionSettings.requirePersistentIdentity());
            return;
        }
        if (args[0].equals("--explicit-identity")) {
            NetworkSecurity.createIdentity(Path.of(args[1]));
            throw new AssertionError("Invalid explicit identity path was accepted");
        }
        Path root = Path.of(args[0]).toAbsolutePath().resolve("deployment");
        Files.createDirectories(root);
        settings(root);
        failFast(root);
        actualPort(root);
        Files.writeString(root.resolve("result.txt"), "PASS: defaults, environment precedence, actual TLS listener, "
                + "operating mode acknowledgement, invalid paths, no identity writes on invalid configuration\n");
        System.out.println("ALL DEPLOYMENT ACCEPTANCE TESTS PASSED: 3 groups");
    }

    private static void settings(Path root) throws Exception {
        Path output = root.resolve("settings.txt");
        String local = execute(output, Map.of(), List.of(), DeploymentAcceptanceTest.class.getName(), "--settings");
        check(local.contains("PORT=5000") && local.contains("REQUIRE_PERSISTENT_IDENTITY=false"), "local defaults");
        String override = execute(output, Map.of("PORT", "8080"), List.of("-Dnetworkgame.listenPort=5001"),
                DeploymentAcceptanceTest.class.getName(), "--settings");
        check(override.contains("PORT=8080"), "PORT overrides JVM property");
        String persistent = execute(output, Map.of("RAILWAY_ENVIRONMENT_ID", "acceptance",
                "NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "true"), List.of(), DeploymentAcceptanceTest.class.getName(), "--settings");
        check(persistent.contains("REQUIRE_PERSISTENT_IDENTITY=true") && persistent.contains("IDENTITY_DIR="
                + Path.of("/data/server-identity").toAbsolutePath().normalize()), "persistent path default");
        System.out.println("[PASS] deployment defaults, PORT precedence and explicit persistent mode settings");
    }

    private static void failFast(Path root) throws Exception {
        Path unexpected = root.resolve("must-not-exist");
        Map<String, String> railway = Map.of("RAILWAY_PROJECT_ID", "acceptance", "NETWORK_GAME_DATA_DIR", unexpected.toString());
        rejected(root, railway, List.of(), "NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", GameServer.class.getName());
        rejected(root, Map.of("RAILWAY_SERVICE_ID", "acceptance", "NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "false"),
                List.of(), "NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", GameServer.class.getName());
        rejected(root, Map.of("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "yes"),
                List.of(), "NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", GameServer.class.getName());
        Map<String, String> wrongData = Map.of("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "true",
                "NETWORK_GAME_DATA_DIR", unexpected.toString());
        rejected(root, wrongData, List.of(), "/data/server-identity", GameServer.class.getName());
        Map<String, String> wrongIdentity = Map.of("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "true",
                "NETWORK_GAME_IDENTITY_DIR", unexpected.toString());
        rejected(root, wrongIdentity, List.of(), "/data/server-identity", GameServer.class.getName());
        Map<String, String> persistent = Map.of("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "true");
        rejected(root, persistent, List.of("-Dnetworkgame.identityDir=" + unexpected), "/data/server-identity", GameServer.class.getName());
        rejected(root, persistent, List.of(), "/data/server-identity", DeploymentAcceptanceTest.class.getName(), "--explicit-identity", unexpected.toString());
        rejected(root, persistent, List.of(), "0.0.0.0", GameServer.class.getName(), "--bind", "127.0.0.1");
        rejected(root, Map.of("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY", "true", "PORT", "0"),
                List.of(), "listen port", GameServer.class.getName());
        rejected(root, Map.of("PORT", "invalid", "NETWORK_GAME_DATA_DIR", unexpected.toString()),
                List.of(), "NumberFormatException", GameServer.class.getName());
        rejected(root, Map.of("NETWORK_GAME_PROTOCOL_VERSION", "9", "NETWORK_GAME_DATA_DIR", unexpected.toString()),
                List.of(), "NETWORK_GAME_PROTOCOL_VERSION", GameServer.class.getName());
        check(!Files.exists(unexpected), "invalid configuration must fail before creating an identity directory");
        Path damagedRoot = root.resolve("damaged-accounts");
        Path damagedDatabase = damagedRoot.resolve("accounts/accounts.db");
        Files.createDirectories(damagedDatabase.getParent());
        Files.writeString(damagedDatabase, "invalid SQLite file");
        rejected(root, Map.of("NETWORK_GAME_DATA_DIR", damagedRoot.toString()), List.of(),
                "SQLite account database", GameServer.class.getName(), "--port", "0");
        check(Files.readString(damagedDatabase).equals("invalid SQLite file"),
                "a damaged account database must not be overwritten");
        System.out.println("[PASS] missing/false/malformed acknowledgement, wrong paths, bind and port fail before identity creation");
    }

    // 서버가 보고한 포트에 TLS 클라이언트를 연결해 설정이 실제 소켓에 적용됐는지 확인한다.
    private static void actualPort(Path root) throws Exception {
        int port;
        try (ServerSocket reservation = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = reservation.getLocalPort();
        }
        Path identity = root.resolve("local-identity");
        Path output = root.resolve("server.log");
        Process process = ProtocolTestSupport.launch(output, Map.of("PORT", Integer.toString(port),
                "NETWORK_GAME_IDENTITY_DIR", identity.toString(), "NETWORK_GAME_DATA_DIR", root.toString()),
                List.of("-Dnetworkgame.listenPort=1"),
                GameServer.class.getName(), "--port", "0");
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            String log;
            do {
                log = Files.readString(output, StandardCharsets.UTF_8);
                if (log.contains("REQUIRE_PERSISTENT_IDENTITY=false")) { break; }
                check(process.isAlive(), "server exited: " + log);
                Thread.sleep(30);
            } while (System.nanoTime() < deadline);
            check(log.contains("LISTENING=127.0.0.1:" + port) && log.contains("LISTEN_PORT=" + port),
                    "PORT controls the actual listener despite property and CLI overrides: " + log);
            check(log.contains("IDENTITY_DIR=" + identity), "actual identity directory logged");
            check(log.contains("PROTOCOL_VERSION=" + RoomCodec.DUNGEON_VERSION), "server defaults to v8");
            String fingerprint = log.lines().filter(line -> line.startsWith("SERVER_FINGERPRINT="))
                    .findFirst().orElseThrow().substring("SERVER_FINGERPRINT=".length());
            CountDownLatch ready = new CountDownLatch(1);
            try (GameClient client = new GameClient("127.0.0.1", port, fingerprint, RoomCodec.DUNGEON_VERSION,
                    line -> { if (line.startsWith("WELCOME|" + RoomCodec.DUNGEON_VERSION + "|")) { ready.countDown(); } }, ignored -> { })) {
                client.connect();
                check(ready.await(5, TimeUnit.SECONDS), "TLS client joins the PORT listener");
            }
            String password = Files.readString(identity.resolve("server.password"));
            check(!log.contains(password) && !log.contains("PRIVATE KEY"), "startup must not log private identity material");
            process.getOutputStream().write("quit\n".getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().flush();
            check(process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0, "server shuts down cleanly");
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS); }
        }
        System.out.println("[PASS] PORT controls actual listen port; valid pinned client joins; startup logs contain public settings only");
    }

    private static void rejected(Path root, Map<String, String> env, List<String> properties,
            String expected, String... args) throws Exception {
        Path output = root.resolve("rejected.log");
        Process process = ProtocolTestSupport.launch(output, env, properties, args);
        try {
            check(process.waitFor(10, TimeUnit.SECONDS), "invalid configuration did not fail fast");
            String log = Files.readString(output, StandardCharsets.UTF_8);
            check(process.exitValue() != 0 && log.contains(expected) && !log.contains("LISTENING="),
                    "unexpected failure result: " + log);
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS); }
        }
    }

    private static String execute(Path output, Map<String, String> env, List<String> properties, String... args) throws Exception {
        Process process = ProtocolTestSupport.launch(output, env, properties, args);
        try {
            check(process.waitFor(10, TimeUnit.SECONDS), "settings probe timed out");
            String log = Files.readString(output, StandardCharsets.UTF_8);
            check(process.exitValue() == 0, "settings probe failed: " + log);
            return log;
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS); }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
