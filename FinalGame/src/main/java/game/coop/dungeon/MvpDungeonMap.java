import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 시드로 스테이지 지도를 만들고 격자 연결을 실제 문 방향으로 변환한다. */
public final class MvpDungeonMap {
    public static final String FIRST_ROOM = "FIGHT_1";
    public static final int DOOR_HALF_WIDTH = 36;
    static final int DOOR_ENTRY_INSET = 48;
    private static final String START = "START";
    private static final String BOSS = "BOSS";

    public enum Direction {
        UP(0, -1), RIGHT(1, 0), DOWN(0, 1), LEFT(-1, 0);
        public final int dx;
        public final int dy;
        // 던전 방향의 가로와 세로 차이를 보관한다.
        Direction(int dx, int dy) { this.dx = dx; this.dy = dy; }
    }

    public record Room(String id, String label, DungeonLayout.Kind kind, int mapX, int mapY,
            Map<Direction, String> exits, MvpRoomTemplate template) {
        // 방의 방향별 출구를 수정할 수 없는 맵으로 보관한다.
        public Room { exits = Map.copyOf(exits); }
    }

    // 일반방 1 -- 일반방 2 -- 보스방
    //                  |
    //              일반방 3
    static final DungeonLayout FIXED_LAYOUT = new DungeonLayout(List.of(
            new DungeonLayout.Cell(FIRST_ROOM, DungeonLayout.Kind.NORMAL, 0, 0, -1),
            new DungeonLayout.Cell("FIGHT_2", DungeonLayout.Kind.NORMAL, 1, 0, 0),
            new DungeonLayout.Cell("FIGHT_3", DungeonLayout.Kind.NORMAL, 1, 1, 1),
            new DungeonLayout.Cell(BOSS, DungeonLayout.Kind.BOSS, 2, 0, 1)));
    public static final List<Room> ROOMS = rooms(FIXED_LAYOUT);
    static final DungeonLayout BOSS_PRACTICE_LAYOUT = new DungeonLayout(List.of(
            new DungeonLayout.Cell(START, DungeonLayout.Kind.START, 0, 0, -1),
            new DungeonLayout.Cell(BOSS, DungeonLayout.Kind.BOSS, 1, 0, 0)));
    static final DungeonLayout ITEM_PRACTICE_LAYOUT = new DungeonLayout(List.of(
            new DungeonLayout.Cell(START, DungeonLayout.Kind.START, 1, 1, -1),
            new DungeonLayout.Cell("GOLD", DungeonLayout.Kind.GOLD, 2, 1, 0),
            new DungeonLayout.Cell("SHOP", DungeonLayout.Kind.SHOP, 1, 2, 0),
            new DungeonLayout.Cell("FIGHT_1", DungeonLayout.Kind.NORMAL, 0, 1, 0),
            new DungeonLayout.Cell(BOSS, DungeonLayout.Kind.BOSS, 0, 2, 3)));

    private MvpDungeonMap() { }

    // 스테이지와 시드에 맞춰 던전 방 배치를 생성한다.
    public static DungeonLayout generate(int stageId, long seed) {
        if (stageId != 1 && stageId != 2) { throw new IllegalArgumentException("Unknown dungeon stage: " + stageId); }
        Random random = new Random(seed ^ (0x9E3779B97F4A7C15L * stageId));
        int count = (stageId == 1 ? 6 : 8) + random.nextInt(2);
        int mainFights = stageId + 1;
        List<DungeonLayout.Cell> cells = new ArrayList<>(count);
        cells.add(new DungeonLayout.Cell(START, DungeonLayout.Kind.START, 0, 0, -1));

        // 두 방향으로만 길을 뻗으면 5×5 안에서 주 경로가 겹치지 않는다.
        for (int step = 1; step <= mainFights + 1; step++) {
            DungeonLayout.Cell parent = cells.getLast();
            Direction move = random.nextBoolean() ? Direction.RIGHT : Direction.DOWN;
            boolean boss = step == mainFights + 1;
            cells.add(new DungeonLayout.Cell(boss ? BOSS : "FIGHT_" + step,
                    boss ? DungeonLayout.Kind.BOSS : DungeonLayout.Kind.NORMAL,
                    parent.x() + move.dx, parent.y() + move.dy, step - 1));
        }
        for (int fight = mainFights + 1; fight <= count - 4; fight++) {
            attach(cells, "FIGHT_" + fight, DungeonLayout.Kind.NORMAL, random);
        }
        if (random.nextBoolean()) {
            attach(cells, "SHOP", DungeonLayout.Kind.SHOP, random);
            attach(cells, "GOLD", DungeonLayout.Kind.GOLD, random);
        } else {
            attach(cells, "GOLD", DungeonLayout.Kind.GOLD, random);
            attach(cells, "SHOP", DungeonLayout.Kind.SHOP, random);
        }

        int turns = random.nextInt(4);
        boolean mirror = random.nextBoolean();
        int edge = DungeonLayout.GRID_SIZE - 1;
        List<DungeonLayout.Cell> rotated = new ArrayList<>(count);
        for (DungeonLayout.Cell cell : cells) {
            int x = mirror ? edge - cell.x() : cell.x();
            int y = cell.y();
            for (int turn = 0; turn < turns; turn++) {
                int nextX = edge - y;
                y = x;
                x = nextX;
            }
            // 지도의 위치와 문을 모두 정한 뒤 방마다 내부 구조를 한 번 뽑는다.
            String templateId = MvpRoomTemplate.choose(cell.kind(), random, normalMonsterKind(cell.id())).name();
            rotated.add(new DungeonLayout.Cell(cell.id(), cell.kind(), x, y, cell.parent(), templateId));
        }
        return new DungeonLayout(rotated);
    }

    // 기존 방과 인접한 빈 칸에 종류별 새 방을 연결한다.
    private static void attach(List<DungeonLayout.Cell> cells, String id, DungeonLayout.Kind kind, Random random) {
        List<DungeonLayout.Cell> choices = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            DungeonLayout.Cell parent = cells.get(i);
            if (parent.kind() != DungeonLayout.Kind.NORMAL) { continue; }
            for (Direction direction : Direction.values()) {
                int x = parent.x() + direction.dx;
                int y = parent.y() + direction.dy;
                if (x >= 0 && x < DungeonLayout.GRID_SIZE && y >= 0 && y < DungeonLayout.GRID_SIZE
                        && cells.stream().noneMatch(cell -> cell.x() == x && cell.y() == y)) {
                    choices.add(new DungeonLayout.Cell(id, kind, x, y, i));
                }
            }
        }
        if (choices.isEmpty()) { throw new IllegalStateException("No space for " + id); }
        cells.add(choices.get(random.nextInt(choices.size())));
    }

    // 던전 배치를 방과 출구 목록으로 바꾸고 기본 배치도 지원한다.
    static List<Room> rooms(DungeonLayout layout) {
        if (layout == null) { return ROOMS; }
        List<DungeonLayout.Cell> cells = layout.cells();
        List<Map<Direction, String>> exits = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) { exits.add(new EnumMap<>(Direction.class)); }
        for (int i = 1; i < cells.size(); i++) {
            DungeonLayout.Cell cell = cells.get(i);
            DungeonLayout.Cell parent = cells.get(cell.parent());
            int dx = cell.x() - parent.x();
            int dy = cell.y() - parent.y();
            exits.get(cell.parent()).put(direction(dx, dy), cell.id());
            exits.get(i).put(direction(-dx, -dy), parent.id());
        }
        List<Room> rooms = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            DungeonLayout.Cell cell = cells.get(i);
            String label = switch (cell.kind()) {
                case START -> "시작방";
                case NORMAL -> "일반방 " + (cell.id().startsWith("FIGHT_") ? cell.id().substring(6) : cell.id());
                case SHOP -> "상점방";
                case GOLD -> "황금방";
                case BOSS -> "보스방";
            };
            var template = MvpRoomTemplate.forCell(cell);
            if (template.label() != null) { label = template.label(); }
            rooms.add(new Room(cell.id(), label, cell.kind(), cell.x(), cell.y(), exits.get(i), template));
        }
        return List.copyOf(rooms);
    }

    // 격자 좌표의 차이를 해당하는 상하좌우 방향으로 바꾼다.
    private static Direction direction(int dx, int dy) {
        for (Direction direction : Direction.values()) {
            if (direction.dx == dx && direction.dy == dy) { return direction; }
        }
        throw new IllegalArgumentException("Dungeon rooms are not adjacent");
    }

    // 기본 던전에서 방 ID로 방을 조회한다.
    public static Room room(String id) { return room(ROOMS, id); }

    // 고정 던전의 일반 방에 배정할 몬스터 종류를 정한다.
    static String normalMonsterKind(String roomId) {
        return switch (roomId) {
            case "FIGHT_2" -> MvpGameRules.CHICKEN;
            case "FIGHT_3" -> MvpSangchiMovement.KIND_ID;
            default -> MvpNyangAttack.KIND_ID;
        };
    }

    // 지정한 방 목록에서 ID가 같은 방을 찾는다.
    static Room room(List<Room> rooms, String id) {
        return rooms.stream().filter(room -> room.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown dungeon room: " + id));
    }
}
