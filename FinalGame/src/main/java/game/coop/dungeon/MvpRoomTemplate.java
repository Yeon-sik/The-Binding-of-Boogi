import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** 벽이 차지하는 타일과 몬스터가 생성될 타일을 정의한다. */
enum MvpRoomTemplate {
    OPEN(Set.of(DungeonLayout.Kind.values()), List.of(),
            List.of(new MvpRoomGrid.Tile(12, 5))),
    TWO_PILLARS(Set.of(DungeonLayout.Kind.NORMAL),
            List.of(new MvpRoomGrid.Tile(5, 2), new MvpRoomGrid.Tile(13, 8)),
            List.of(new MvpRoomGrid.Tile(12, 5))),
    CORNER_BLOCKS(Set.of(DungeonLayout.Kind.NORMAL),
            List.of(new MvpRoomGrid.Tile(3, 2), new MvpRoomGrid.Tile(15, 2),
                    new MvpRoomGrid.Tile(3, 8), new MvpRoomGrid.Tile(15, 8)),
            List.of(new MvpRoomGrid.Tile(12, 5))),
    // 19열 × 11행. 이 정의를 복사하면 지도 생성·충돌·화면에 새 일반방이 함께 등록된다.
    STONE_COURT(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...11.........11...
            ...###.......###...
            ...#4.........4#...
            .........2.........
            ............M......
            .........2.........
            ...#4.........4#...
            ...###.......###...
            ...11.........11...
            ...................
            """)),
    RAT_MAZE(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            .....#...###.#.....
            .....#.M.....#.....
            .....#...#...#.M...
            .....#...#...#.....
            .....#...#...#.....
            .........#.M.......
            .....###.#.........
            ...................
            ...................
            """), MvpSangchiMovement.KIND_ID),
    RAT_RUNWAYS(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            .........M.........
            ...#############...
            .........#.........
            ....M.........M....
            .........#.........
            ...#############...
            ...................
            ...................
            ...................
            """), MvpSangchiMovement.KIND_ID),
    CHICKEN_COOPS(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ...................
            ...OOOOO...OOOOO...
            ...OM..O...OM..O...
            ...O...O...O...O...
            ...O..MO...O..MO...
            ...OOOOO...OOOOO...
            ...................
            ...................
            ...................
            """), MvpGameRules.CHICKEN),
    CHICKEN_COURTYARD(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ...................
            .....M###..........
            ......#............
            .........M.........
            ............#......
            ..........###M.....
            ...................
            ...................
            ...................
            """), MvpGameRules.CHICKEN),
    NYANG_CROSSFIRE(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ...................
            .....#.M.....#.....
            .....#.......#.....
            ..............M....
            ...................
            .....#.....M.#.....
            .....#.......#.....
            ...................
            ...................
            """), MvpNyangAttack.KIND_ID),
    NYANG_BARRICADES(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ...................
            ....####...........
            .........#..M......
            ...................
            ......M..#.........
            ...........####....
            ...................
            ...................
            ...................
            """), MvpNyangAttack.KIND_ID),
    PIT_BRIDGES(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ....OOOO...OOOO....
            ....OOOO.M.OOOO....
            ....OOOO...OOOO....
            ......M.....M......
            ....OOOO...OOOO....
            ....OOOO...OOOO....
            ....OOOO...OOOO....
            ...................
            ...................
            """)),
    PIT_ISLANDS(Set.of(DungeonLayout.Kind.NORMAL), MvpRoomBlueprint.parse("""
            ...................
            ...................
            ...................
            ....OOOOO.OOOOO....
            ....O...O.O...O....
            ....O.M.O.O.M.O....
            ....O...O.O...O....
            ....OOOOO.OOOOO....
            ...................
            ...................
            ...................
            """), MvpNyangAttack.KIND_ID);

    private final Set<DungeonLayout.Kind> kinds;
    private final MvpRoomBlueprint blueprint;
    private final List<Block> blocks;
    private final List<Block> walls;
    private final List<Block> fences;
    private final List<Block> pits;
    private final List<MvpRoomGrid.Tile> monsterSpawns;
    private final String preferredMonster;
    private final boolean[] playerFloor;

    // 벽과 몬스터 타일 목록으로 방 템플릿을 만든다.
    MvpRoomTemplate(Set<DungeonLayout.Kind> kinds, List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> monsterSpawns) {
        this(kinds, MvpRoomBlueprint.fromTiles(walls, monsterSpawns));
    }

    // 방 청사진에서 장애물을 만들고 지원하는 방 종류를 보관한다.
    MvpRoomTemplate(Set<DungeonLayout.Kind> kinds, MvpRoomBlueprint blueprint) {
        this(kinds, blueprint, null);
    }

    // 특징 방은 구조와 어울리는 몬스터 종류도 함께 지정한다.
    MvpRoomTemplate(Set<DungeonLayout.Kind> kinds, MvpRoomBlueprint blueprint, String preferredMonster) {
        this.kinds = Set.copyOf(kinds);
        this.blueprint = blueprint;
        List<MvpRoomGrid.Tile> walls = blueprint.walls();
        List<MvpRoomGrid.Tile> monsterSpawns = blueprint.monsterSpawns();
        if (Set.copyOf(walls).size() != walls.size() || Set.copyOf(monsterSpawns).size() != monsterSpawns.size()
                || Set.copyOf(blueprint.fences()).size() != blueprint.fences().size()
                || walls.stream().anyMatch(blueprint.fences()::contains)
                || Set.copyOf(blueprint.pits()).size() != blueprint.pits().size()
                || blueprint.pits().stream().anyMatch(tile -> walls.contains(tile) || blueprint.fences().contains(tile))) {
            throw new IllegalArgumentException("Duplicate room tile");
        }
        if (monsterSpawns.size() > GameSnapshot.MAX_MONSTERS || monsterSpawns.isEmpty() && kinds.stream().anyMatch(DungeonLayout.Kind::combat)) {
            throw new IllegalArgumentException("Invalid number of monster spawns");
        }
        this.walls = walls.stream().map(Block::new).toList();
        this.fences = blueprint.fences().stream().map(Block::new).toList();
        this.pits = blueprint.pits().stream().map(Block::new).toList();
        this.blocks = java.util.stream.Stream.of(this.walls, this.fences, this.pits).flatMap(List::stream).toList();
        this.monsterSpawns = List.copyOf(monsterSpawns);
        this.preferredMonster = preferredMonster;
        if (!blocks.isEmpty()) { validateDoorways(); }
        this.playerFloor = findPlayerFloor();
        double radius = MvpGameRules.HIT_RADIUS;
        for (MvpRoomGrid.Tile spawn : monsterSpawns) {
            if (blocksMovement(spawn.centerX() - radius, spawn.centerY() - radius, radius * 2)) {
                throw new IllegalArgumentException("Monster spawn inside a wall");
            }
            if (!canReachOrShoot(spawn)) { throw new IllegalArgumentException("Monster cannot be reached or shot"); }
        }
    }

    // 현재 방 종류에 적용할 수 있는 템플릿을 무작위로 고른다.
    static MvpRoomTemplate choose(DungeonLayout.Kind kind, Random random) {
        return choose(kind, random, null);
    }

    // 일반방은 몬스터가 여러 마리 배치된 방만 새로 선택한다.
    static List<MvpRoomTemplate> availableFor(DungeonLayout.Kind kind) {
        return Arrays.stream(values()).filter(template -> template.kinds.contains(kind))
                .filter(template -> kind != DungeonLayout.Kind.NORMAL || template.monsterSpawns.size() > 1).toList();
    }

    // 방의 기본 몬스터를 유지하면서 그 몬스터용 구조를 후보에 넣는다.
    static MvpRoomTemplate choose(DungeonLayout.Kind kind, Random random, String monsterKind) {
        List<MvpRoomTemplate> choices = availableFor(kind).stream()
                .filter(template -> monsterKind == null || template.preferredMonster == null || monsterKind.equals(template.preferredMonster)).toList();
        return choices.get(random.nextInt(choices.size()));
    }

    // 배치 정보의 템플릿이 해당 방 종류에 맞는지 확인한다.
    static MvpRoomTemplate forCell(DungeonLayout.Cell cell) {
        MvpRoomTemplate template = valueOf(cell.templateId());
        if (!template.kinds.contains(cell.kind())) { throw new IllegalArgumentException("Room template does not fit " + cell.kind()); }
        return template;
    }

    // 방 안의 충돌 장애물 목록을 반환한다.
    List<Block> blocks() { return blocks; }

    // 높은 석재만 발사체와 시야를 막는다. 울타리는 몸체만 막는다.
    List<Block> walls() { return walls; }
    List<Block> fences() { return fences; }
    List<Block> pits() { return pits; }
    String monsterKind(String fallback) { return preferredMonster == null ? fallback : preferredMonster; }
    boolean playerAccessible(MvpRoomGrid.Tile tile) { return playerFloor[tile.row() * MvpRoomGrid.COLUMNS + tile.column()]; }

    // 기본 방은 기존 이름을 쓰고 특징 방에는 고유한 이름을 표시한다.
    String label() {
        return switch (this) {
            case RAT_MAZE -> "쥐 미로";
            case RAT_RUNWAYS -> "쥐 돌진 회랑";
            case CHICKEN_COOPS -> "닭장";
            case CHICKEN_COURTYARD -> "닭의 뒷마당";
            case NYANG_CROSSFIRE -> "한성냥 교차 사격장";
            case NYANG_BARRICADES -> "한성냥 바리케이드";
            case PIT_BRIDGES -> "갈라진 강의실";
            case PIT_ISLANDS -> "한성냥 고립섬";
            default -> null;
        };
    }

    // 격자 기반 방 배치의 청사진을 반환한다.
    MvpRoomBlueprint blueprint() { return blueprint; }

    // 몬스터가 등장할 타일 목록을 반환한다.
    List<MvpRoomGrid.Tile> monsterSpawns() { return monsterSpawns; }

    // 벽 블록이 플레이어의 출입구를 가로막는지 검사한다.
    private void validateDoorways() {
        var size = MvpRoomGrid.DUNGEON;
        int reach = MvpDungeonMap.DOOR_ENTRY_INSET + MvpGameRules.PLAYER_SIZE;
        int halfSpan = MvpDungeonMap.DOOR_HALF_WIDTH + MvpGameRules.PLAYER_SIZE / 2;
        int x = size.centerX() - halfSpan;
        int y = size.centerY() - halfSpan;
        int span = halfSpan * 2;
        if (blocksMovement(0, y, reach, span) || blocksMovement(size.width() - reach, y, reach, span)
                || blocksMovement(x, 0, span, reach) || blocksMovement(x, size.height() - reach, span, reach)) {
            throw new IllegalArgumentException("Wall in a room doorway");
        }
    }

    // 이동하려는 정사각형 범위가 장애물에 막히는지 확인한다.
    boolean blocksMovement(double x, double y, double size) {
        return blocksMovement(x, y, size, size);
    }

    // 이동하려는 사각형 범위가 장애물과 겹치는지 확인한다.
    boolean blocksMovement(double x, double y, double width, double height) {
        for (Block block : blocks) {
            if (x + width > block.x() && x < block.right() && y + height > block.y() && y < block.bottom()) {
                return true;
            }
        }
        return false;
    }

    // 발사체 이동 구간에서 장애물에 가장 먼저 닿는 지점을 구한다.
    double shotContact(double x, double y, double dx, double dy) {
        double first = Double.POSITIVE_INFINITY;
        for (Block block : walls) { first = Math.min(first, block.shotContact(x, y, dx, dy)); }
        return first;
    }

    // 네 출입구가 연결된 바깥 영역을 구한다. 닭장 내부는 전리품 위치로 쓰지 않는다.
    private boolean[] findPlayerFloor() {
        int columns = MvpRoomGrid.COLUMNS, rows = MvpRoomGrid.ROWS;
        var visited = new boolean[columns * rows];
        var pending = new ArrayDeque<Integer>();
        int start = rows / 2 * columns;
        pending.add(start); visited[start] = true;
        while (!pending.isEmpty()) {
            int index = pending.removeFirst();
            for (int[] offset : new int[][] {{0,-1},{1,0},{0,1},{-1,0}}) {
                int col = index % columns + offset[0], row = index / columns + offset[1];
                if (col < 0 || col >= columns || row < 0 || row >= rows) { continue; }
                int next = row * columns + col;
                var tile = new MvpRoomGrid.Tile(col, row);
                int half = MvpGameRules.PLAYER_SIZE / 2;
                if (!visited[next] && !blocksMovement(tile.centerX()-half, tile.centerY()-half, half*2)) {
                    visited[next] = true; pending.addLast(next);
                }
            }
        }
        for (var door : List.of(new MvpRoomGrid.Tile(0, rows/2), new MvpRoomGrid.Tile(columns-1, rows/2),
                new MvpRoomGrid.Tile(columns/2, 0), new MvpRoomGrid.Tile(columns/2, rows-1))) {
            if (!visited[door.row()*columns+door.column()]) { throw new IllegalArgumentException("Room door is isolated"); }
        }
        return visited;
    }

    // 접근 불가능한 닭장도 바깥 통로에서 상하좌우로 쏠 수 있어야 한다.
    private boolean canReachOrShoot(MvpRoomGrid.Tile spawn) {
        if (playerAccessible(spawn)) { return true; }
        for (int index = 0; index < playerFloor.length; index++) {
            if (!playerFloor[index]) { continue; }
            var tile = new MvpRoomGrid.Tile(index % MvpRoomGrid.COLUMNS, index / MvpRoomGrid.COLUMNS);
            if ((tile.column() == spawn.column() || tile.row() == spawn.row())
                    && !Double.isFinite(shotContact(tile.centerX(), tile.centerY(), spawn.centerX()-tile.centerX(), spawn.centerY()-tile.centerY()))) {
                return true;
            }
        }
        return false;
    }

    record Block(int x, int y, int width, int height) {
        // 타일 좌표로 같은 크기의 충돌 블록을 만든다.
        private Block(MvpRoomGrid.Tile tile) { this(tile.x(), tile.y(), MvpRoomGrid.TILE_SIZE, MvpRoomGrid.TILE_SIZE); }

        // 충돌 블록의 오른쪽 끝 좌표를 구한다.
        int right() { return x + width; }
        // 충돌 블록의 아래쪽 끝 좌표를 구한다.
        int bottom() { return y + height; }

        // Clip the shot segment to the block's horizontal and vertical bounds.
        double shotContact(double shotX, double shotY, double dx, double dy) {
            double first = 0;
            double last = 1;
            if (dx != 0) {
                double a = (x - shotX) / dx;
                double b = (right() - shotX) / dx;
                first = Math.max(first, Math.min(a, b));
                last = Math.min(last, Math.max(a, b));
            } else if (shotX < x || shotX > right()) { return Double.POSITIVE_INFINITY; }
            if (dy != 0) {
                double a = (y - shotY) / dy;
                double b = (bottom() - shotY) / dy;
                first = Math.max(first, Math.min(a, b));
                last = Math.min(last, Math.max(a, b));
            } else if (shotY < y || shotY > bottom()) { return Double.POSITIVE_INFINITY; }
            return first <= last ? first : Double.POSITIVE_INFINITY;
        }
    }
}
