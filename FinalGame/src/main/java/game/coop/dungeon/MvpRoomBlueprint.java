import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 한 칸에 한 글자로 바닥, 장애물과 생성 위치를 함께 편집하는 방 설계도다. */
record MvpRoomBlueprint(List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> monsterSpawns,
        List<Integer> floorTiles, List<MvpRoomGrid.Tile> fences, List<MvpRoomGrid.Tile> pits) {
    private static final int AREA = MvpRoomGrid.COLUMNS * MvpRoomGrid.ROWS;
    private static final int[][] NEIGHBORS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    // 벽, 몬스터 배치와 바닥 타일을 복사하고 방 구조를 검사한다.
    MvpRoomBlueprint {
        walls = List.copyOf(walls);
        monsterSpawns = List.copyOf(monsterSpawns);
        floorTiles = List.copyOf(floorTiles);
        fences = List.copyOf(fences);
        pits = List.copyOf(pits);
        if (floorTiles.size() != AREA || floorTiles.stream().anyMatch(tile -> tile < -1 || tile > 5)) {
            throw new IllegalArgumentException("Room floor needs 19 by 11 tiles with indices -1 to 5");
        }
        validateConnectedFloor(walls);
    }

    // 기존 석재 방은 별도 울타리 없이 그대로 읽는다.
    MvpRoomBlueprint(List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> monsterSpawns, List<Integer> floorTiles) {
        this(walls, monsterSpawns, floorTiles, List.of(), List.of());
    }

    MvpRoomBlueprint(List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> monsterSpawns,
            List<Integer> floorTiles, List<MvpRoomGrid.Tile> fences) {
        this(walls, monsterSpawns, floorTiles, fences, List.of());
    }

    // 벽과 몬스터 시작 지점에 기본 바닥을 붙여 방 청사진을 만든다.
    static MvpRoomBlueprint fromTiles(List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> spawns) {
        return new MvpRoomBlueprint(walls, spawns, Collections.nCopies(AREA, -1));
    }

    // . = 자동 바닥, 0~5 = 바닥 번호, # = 석재, F = 울타리, O = 구멍, M = 몬스터.
    static MvpRoomBlueprint parse(String grid) {
        List<String> rows = grid.lines().toList();
        if (rows.size() != MvpRoomGrid.ROWS) {
            throw new IllegalArgumentException("Room blueprint must have " + MvpRoomGrid.ROWS + " rows");
        }
        var walls = new ArrayList<MvpRoomGrid.Tile>();
        var spawns = new ArrayList<MvpRoomGrid.Tile>();
        var fences = new ArrayList<MvpRoomGrid.Tile>();
        var pits = new ArrayList<MvpRoomGrid.Tile>();
        var floors = new ArrayList<Integer>(AREA);
        for (int row = 0; row < rows.size(); row++) {
            String line = rows.get(row);
            if (line.length() != MvpRoomGrid.COLUMNS) {
                throw new IllegalArgumentException("Room row " + row + " must have " + MvpRoomGrid.COLUMNS + " columns");
            }
            for (int column = 0; column < line.length(); column++) {
                char symbol = line.charAt(column);
                var tile = new MvpRoomGrid.Tile(column, row);
                switch (symbol) {
                    case '.' -> { }
                    case '#' -> walls.add(tile);
                    case 'F' -> fences.add(tile);
                    case 'O' -> pits.add(tile);
                    case 'M' -> spawns.add(tile);
                    default -> {
                        if (symbol < '0' || symbol > '5') {
                            throw new IllegalArgumentException("Unknown room symbol '" + symbol + "' at " + column + "," + row);
                        }
                    }
                }
                floors.add(symbol >= '0' && symbol <= '5' ? symbol - '0' : -1);
            }
        }
        return new MvpRoomBlueprint(walls, spawns, floors, fences, pits);
    }

    // 격자의 열과 행에 해당하는 바닥 타일을 반환한다.
    int floorAt(int column, int row) { return floorTiles.get(row * MvpRoomGrid.COLUMNS + column); }

    // 벽을 제외한 바닥 칸이 모두 연결되는지 검사한다.
    private static void validateConnectedFloor(List<MvpRoomGrid.Tile> walls) {
        boolean[] blocked = new boolean[AREA];
        for (var wall : walls) { blocked[wall.row() * MvpRoomGrid.COLUMNS + wall.column()] = true; }
        int first = 0;
        while (first < AREA && blocked[first]) { first++; }
        if (first == AREA) { throw new IllegalArgumentException("Room has no walkable floor"); }
        boolean[] visited = new boolean[AREA];
        var pending = new ArrayDeque<Integer>();
        pending.add(first);
        visited[first] = true;
        while (!pending.isEmpty()) {
            int index = pending.removeFirst();
            for (int[] offset : NEIGHBORS) {
                int column = index % MvpRoomGrid.COLUMNS + offset[0];
                int row = index / MvpRoomGrid.COLUMNS + offset[1];
                if (column < 0 || column >= MvpRoomGrid.COLUMNS || row < 0 || row >= MvpRoomGrid.ROWS) { continue; }
                int next = row * MvpRoomGrid.COLUMNS + column;
                if (!blocked[next] && !visited[next]) { visited[next] = true; pending.addLast(next); }
            }
        }
        for (int index = 0; index < AREA; index++) {
            if (!blocked[index] && !visited[index]) {
                throw new IllegalArgumentException("Room wall disconnects the floor at "
                        + index % MvpRoomGrid.COLUMNS + "," + index / MvpRoomGrid.COLUMNS);
            }
        }
    }
}
