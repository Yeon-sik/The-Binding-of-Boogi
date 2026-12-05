import java.util.Arrays;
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
            """));

    private final Set<DungeonLayout.Kind> kinds;
    private final MvpRoomBlueprint blueprint;
    private final List<Block> blocks;
    private final List<MvpRoomGrid.Tile> monsterSpawns;

    // 벽과 몬스터 타일 목록으로 방 템플릿을 만든다.
    MvpRoomTemplate(Set<DungeonLayout.Kind> kinds, List<MvpRoomGrid.Tile> walls, List<MvpRoomGrid.Tile> monsterSpawns) {
        this(kinds, MvpRoomBlueprint.fromTiles(walls, monsterSpawns));
    }

    // 방 청사진에서 장애물을 만들고 지원하는 방 종류를 보관한다.
    MvpRoomTemplate(Set<DungeonLayout.Kind> kinds, MvpRoomBlueprint blueprint) {
        this.kinds = Set.copyOf(kinds);
        this.blueprint = blueprint;
        List<MvpRoomGrid.Tile> walls = blueprint.walls();
        List<MvpRoomGrid.Tile> monsterSpawns = blueprint.monsterSpawns();
        if (Set.copyOf(walls).size() != walls.size() || Set.copyOf(monsterSpawns).size() != monsterSpawns.size()) {
            throw new IllegalArgumentException("Duplicate room tile");
        }
        if (monsterSpawns.size() > GameSnapshot.MAX_MONSTERS || monsterSpawns.isEmpty() && kinds.stream().anyMatch(DungeonLayout.Kind::combat)) {
            throw new IllegalArgumentException("Invalid number of monster spawns");
        }
        this.blocks = walls.stream().map(Block::new).toList();
        this.monsterSpawns = List.copyOf(monsterSpawns);
        if (!blocks.isEmpty()) { validateDoorways(); }
        double radius = MvpGameRules.HIT_RADIUS;
        for (MvpRoomGrid.Tile spawn : monsterSpawns) {
            if (blocksMovement(spawn.centerX() - radius, spawn.centerY() - radius, radius * 2)) {
                throw new IllegalArgumentException("Monster spawn inside a wall");
            }
        }
    }

    // 현재 방 종류에 적용할 수 있는 템플릿을 무작위로 고른다.
    static MvpRoomTemplate choose(DungeonLayout.Kind kind, Random random) {
        List<MvpRoomTemplate> choices = Arrays.stream(values()).filter(template -> template.kinds.contains(kind)).toList();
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
        for (Block block : blocks) { first = Math.min(first, block.shotContact(x, y, dx, dy)); }
        return first;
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
