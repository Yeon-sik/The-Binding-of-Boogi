package networkgame.game.coop;

import networkgame.game.api.GameSnapshot;

// 방 크기와 타일 크기를 모아 이동 판정과 화면이 같은 내부 공간을 사용하도록 한다.
/** 무작위 던전의 방 내부를 타일 좌표와 게임 좌표로 연결한다. */
public final class MvpRoomGrid {
    static final int COLUMNS = 19;
    static final int ROWS = 11;
    public static final int TILE_SIZE = 42;
    public static final Size DUNGEON = new Size(COLUMNS * TILE_SIZE, ROWS * TILE_SIZE);
    static final Size CLASSIC = new Size(MvpGameRules.WIDTH, MvpGameRules.HEIGHT);

    private MvpRoomGrid() { }

    public record Size(int width, int height) {
        public int centerX() { return width / 2; }
        public int centerY() { return height / 2; }
    }

    // 좌상단이 (0, 0)이며, 열은 오른쪽으로 행은 아래로 증가한다.
    public record Tile(int column, int row) {
        public Tile {
            if (column < 0 || column >= COLUMNS || row < 0 || row >= ROWS) {
                throw new IllegalArgumentException("Tile outside the room grid");
            }
        }

        int x() { return column * TILE_SIZE; }
        int y() { return row * TILE_SIZE; }
        public int centerX() { return x() + TILE_SIZE / 2; }
        public int centerY() { return y() + TILE_SIZE / 2; }
    }

    // 현재 던전 진행 상태에 맞는 방 크기를 구해 이동과 화면 배치에 사용하게 한다.
    public static Size sizeOf(GameSnapshot game) {
        return game != null && game.dungeon() != null && game.dungeon().layout() != null ? DUNGEON : CLASSIC;
    }
}
