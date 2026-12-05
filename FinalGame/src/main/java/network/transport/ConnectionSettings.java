import java.nio.file.Path;

/** Shared defaults. PORT is authoritative; client properties override client environment variables. */
public final class ConnectionSettings {
    private ConnectionSettings() { }

    // 시스템 속성, 환경 변수, 기본값 순으로 설정을 읽는다.
    static String value(String property, String environment, String fallback) {
        String value = System.getProperty(property);
        if (value == null) { value = System.getenv(environment); }
        return value == null ? fallback : value.trim();
    }

    // 클라이언트가 접속할 서버 주소를 반환한다.
    public static String clientHost() {
        return value("networkgame.host", "NETWORK_GAME_HOST", "127.0.0.1");
    }

    // 클라이언트가 접속할 서버 포트를 읽는다.
    public static int clientPort() {
        return Integer.parseInt(value("networkgame.port", "NETWORK_GAME_PORT", Integer.toString(GameProtocol.DEFAULT_PORT)));
    }

    // 클라이언트가 검증할 서버 인증서 지문을 읽는다.
    public static String fingerprint() {
        return value("networkgame.fingerprint", "NETWORK_GAME_SERVER_FINGERPRINT", "");
    }

    // 배포 환경의 PORT를 우선해 서버 포트를 정한다.
    public static int serverPort() {
        String port = System.getenv("PORT");
        return Integer.parseInt(port == null
                ? System.getProperty("networkgame.listenPort", Integer.toString(GameProtocol.DEFAULT_PORT)) : port.trim());
    }

    // 서버가 사용할 프로토콜 버전을 읽고 검사한다.
    static String serverProtocolVersion() {
        String version = value("networkgame.protocolVersion", "NETWORK_GAME_PROTOCOL_VERSION", RoomCodec.DUNGEON_VERSION);
        if (!version.equals(GameProtocol.VERSION) && !RoomCodec.supports(version)) {
            throw new IllegalArgumentException("NETWORK_GAME_PROTOCOL_VERSION must be 5, 7, or 8");
        }
        return version;
    }

    // Railway 배포 환경인지 확인한다.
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

    // 서버 인증서 저장 경로를 정규화하고 영속 경로 요구를 확인한다.
    public static Path validateIdentityDirectory(Path directory) {
        Path resolved = directory.toAbsolutePath().normalize();
        if (requirePersistentIdentity() && !resolved.equals(Path.of("/data/server-identity").toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Persistent identity mode requires /data/server-identity");
        }
        return resolved;
    }

    // 계정과 서버 인증서를 보관할 데이터 폴더를 정한다.
    private static Path dataDirectory() {
        return Path.of(value("networkgame.dataDir", "NETWORK_GAME_DATA_DIR", requirePersistentIdentity()
                ? "/data" : Path.of(System.getProperty("user.home"), ".network-game").toString()));
    }

    // 서버 인증서를 보관할 폴더를 정한다.
    public static Path identityDirectory() {
        return validateIdentityDirectory(Path.of(value("networkgame.identityDir", "NETWORK_GAME_IDENTITY_DIR",
                dataDirectory().resolve("server-identity").toString())));
    }

    // 계정 데이터베이스 파일 경로를 정한다.
    static Path accountDatabase() {
        Path directory = dataDirectory().toAbsolutePath().normalize();
        if (requirePersistentIdentity() && !directory.equals(Path.of("/data").toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Persistent account storage requires /data");
        }
        return directory.resolve("accounts/accounts.db");
    }
}
