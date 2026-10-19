public final class GameProtocol {
    public static final int DEFAULT_PORT = 5000;
    public static final int WIDTH = 720;
    public static final int HEIGHT = 420;
    public static final int PLAYER_SIZE = 28;
    public static final int STEP = 16;

    private GameProtocol() { }

    public static boolean inBounds(int x, int y) {
        return x >= 0 && x <= WIDTH - PLAYER_SIZE
                && y >= 0 && y <= HEIGHT - PLAYER_SIZE;
    }
}
