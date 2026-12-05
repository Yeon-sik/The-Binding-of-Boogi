/** 무작위 던전의 방 내부를 타일 좌표와 게임 좌표로 연결한다. */
final class MvpRoomGrid {
    static final int COLUMNS = 19;
    static final int ROWS = 11;
    static final int TILE_SIZE = 42;
    static final Size DUNGEON = new Size(COLUMNS * TILE_SIZE, ROWS * TILE_SIZE);
    static final Size CLASSIC = new Size(MvpGameRules.WIDTH, MvpGameRules.HEIGHT);

    private MvpRoomGrid() { }

    record Size(int width, int height) {
        // 방의 가로 중앙 좌표를 구한다.
        int centerX() { return width / 2; }
        // 방의 세로 중앙 좌표를 구한다.
        int centerY() { return height / 2; }
    }

    // 좌상단이 (0, 0)이며, 열은 오른쪽으로 행은 아래로 증가한다.
    record Tile(int column, int row) {
        // 타일의 행과 열이 방 격자 안인지 확인한다.
        Tile {
            if (column < 0 || column >= COLUMNS || row < 0 || row >= ROWS) {
                throw new IllegalArgumentException("Tile outside the room grid");
            }
        }

        // 타일 왼쪽의 전장 가로 좌표를 구한다.
        int x() { return column * TILE_SIZE; }
        // 타일 위쪽의 전장 세로 좌표를 구한다.
        int y() { return row * TILE_SIZE; }
        // 타일의 가로 중심을 전장 좌표로 구한다.
        int centerX() { return x() + TILE_SIZE / 2; }
        // 타일의 세로 중심을 전장 좌표로 구한다.
        int centerY() { return y() + TILE_SIZE / 2; }
    }

    // 게임 상태가 사용하는 전장 크기를 반환한다.
    static Size sizeOf(GameSnapshot game) {
        return game != null && game.dungeon() != null && game.dungeon().layout() != null ? DUNGEON : CLASSIC;
    }
}
