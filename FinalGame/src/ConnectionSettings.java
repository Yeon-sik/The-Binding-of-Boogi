import java.nio.file.Path;

/** Shared defaults; JVM properties override environment variables. No implicit trust. */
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

    public static int serverPort() {
        return Integer.parseInt(value("networkgame.listenPort", "PORT", Integer.toString(GameProtocol.DEFAULT_PORT)));
    }

    public static Path identityDirectory() {
        String data = value("networkgame.dataDir", "NETWORK_GAME_DATA_DIR",
                Path.of(System.getProperty("user.home"), ".network-game").toString());
        return Path.of(value("networkgame.identityDir", "NETWORK_GAME_IDENTITY_DIR",
                Path.of(data, "server-identity").toString())).toAbsolutePath().normalize();
    }
}
