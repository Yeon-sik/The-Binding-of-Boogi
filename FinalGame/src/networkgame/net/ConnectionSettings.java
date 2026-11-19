package networkgame.net;

import java.nio.file.Path;

import networkgame.protocol.GameProtocol;
import networkgame.protocol.RoomCodec;

// 서버와 클라이언트에서 주소, 프로토콜 버전, 저장 위치 같은 설정을 한곳에서 읽는다.
/** Shared defaults. PORT is authoritative; client properties override client environment variables. */
public final class ConnectionSettings {
    private ConnectionSettings() { }

    static String value(String property, String environment, String fallback) {
        String value = System.getProperty(property);
        if (value == null) { value = System.getenv(environment); }
        return value == null ? fallback : value.trim();
    }

    public static String clientHost() {
        return value("networkgame.host", "NETWORK_GAME_HOST", "127.0.0.1");
    }

    public static int clientPort() {
        return Integer.parseInt(value("networkgame.port", "NETWORK_GAME_PORT", Integer.toString(GameProtocol.DEFAULT_PORT)));
    }

    public static String fingerprint() {
        return value("networkgame.fingerprint", "NETWORK_GAME_SERVER_FINGERPRINT", "");
    }

    // 환경변수 PORT를 우선 읽고, 없으면 JVM 설정과 기본 포트를 차례로 사용한다.
    public static int serverPort() {
        String port = System.getenv("PORT");
        return Integer.parseInt(port == null
                ? System.getProperty("networkgame.listenPort", Integer.toString(GameProtocol.DEFAULT_PORT)) : port.trim());
    }

    public static String serverProtocolVersion() {
        String version = value("networkgame.protocolVersion", "NETWORK_GAME_PROTOCOL_VERSION", RoomCodec.DUNGEON_VERSION);
        if (!version.equals(GameProtocol.VERSION) && !RoomCodec.supports(version)) {
            throw new IllegalArgumentException("NETWORK_GAME_PROTOCOL_VERSION must be 5, 7, or 8");
        }
        return version;
    }

    public static boolean railwayEnvironment() {
        return System.getenv("RAILWAY_PROJECT_ID") != null || System.getenv("RAILWAY_ENVIRONMENT_ID") != null
                || System.getenv("RAILWAY_SERVICE_ID") != null;
    }

    /** Explicit operator acknowledgement, not detection of a mounted Railway Volume. */
    public static boolean requirePersistentIdentity() {
        String flag = System.getenv("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY");
        if (flag != null && !flag.equals("true") && !flag.equals("false")) {
            throw new IllegalArgumentException("NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY must be true or false");
        }
        boolean required = "true".equals(flag);
        if (railwayEnvironment() && !required) {
            throw new IllegalArgumentException("Railway requires NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true; "
                    + "mount a persistent Volume at /data before enabling it");
        }
        return required;
    }

    // 영속 인증서 설정이 요구되는 경우 /data/server-identity 경로만 허용한다.
    public static Path validateIdentityDirectory(Path directory) {
        Path resolved = directory.toAbsolutePath().normalize();
        if (requirePersistentIdentity() && !resolved.equals(Path.of("/data/server-identity").toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Persistent identity mode requires /data/server-identity");
        }
        return resolved;
    }

    private static Path dataDirectory() {
        return Path.of(value("networkgame.dataDir", "NETWORK_GAME_DATA_DIR", requirePersistentIdentity()
                ? "/data" : Path.of(System.getProperty("user.home"), ".network-game").toString()));
    }

    public static Path identityDirectory() {
        return validateIdentityDirectory(Path.of(value("networkgame.identityDir", "NETWORK_GAME_IDENTITY_DIR",
                dataDirectory().resolve("server-identity").toString())));
    }

    public static Path accountDatabase() {
        Path directory = dataDirectory().toAbsolutePath().normalize();
        if (requirePersistentIdentity() && !directory.equals(Path.of("/data").toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Persistent account storage requires /data");
        }
        return directory.resolve("accounts/accounts.db");
    }
}
