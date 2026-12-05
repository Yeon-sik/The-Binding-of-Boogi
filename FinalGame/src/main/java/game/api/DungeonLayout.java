import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 스테이지의 방을 배치 순서대로 담는다. 각 방의 parent는 양방향 문 하나를 나타낸다. */
public record DungeonLayout(List<Cell> cells) {
    public static final int GRID_SIZE = 5;
    public static final int MAX_ROOMS = 9;

    public enum Kind {
        START, NORMAL, SHOP, GOLD, BOSS;

        // 전투가 열리는 방 종류인지 확인한다.
        public boolean combat() { return this == NORMAL || this == BOSS; }
    }

    public record Cell(String id, Kind kind, int x, int y, int parent, String templateId) {
        // 방의 ID, 좌표, 연결 정보와 템플릿을 검사한다.
        public Cell {
            ContractIds.token(id, "dungeon room ID");
            ContractIds.token(templateId, "room template ID");
            Objects.requireNonNull(kind);
            if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) {
                throw new IllegalArgumentException("Dungeon cell is outside the grid");
            }
        }

        // 기본 배치 템플릿으로 방 정보를 만든다.
        public Cell(String id, Kind kind, int x, int y, int parent) { this(id, kind, x, y, parent, "OPEN"); }
    }

    // 방 목록을 복사하고 좌표와 연결 규칙을 검사한다.
    public DungeonLayout {
        cells = List.copyOf(cells);
        if (cells.size() < 2 || cells.size() > MAX_ROOMS) { throw new IllegalArgumentException("Invalid dungeon size"); }
        ContractIds.distinct(cells.stream().map(Cell::id).toList(), "dungeon room IDs");
        Set<Integer> positions = new HashSet<>();
        int bosses = 0;
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            if (!positions.add(cell.y() * GRID_SIZE + cell.x())) {
                throw new IllegalArgumentException("Overlapping dungeon rooms");
            }
            if (cell.kind() == Kind.BOSS) { bosses++; }
            if (i == 0) {
                if (cell.parent() != -1 || cell.kind() != Kind.START && cell.kind() != Kind.NORMAL) {
                    throw new IllegalArgumentException("Invalid dungeon entrance");
                }
            } else {
                if (cell.parent() < 0 || cell.parent() >= i || cell.kind() == Kind.START) {
                    throw new IllegalArgumentException("Invalid dungeon parent");
                }
                Cell parent = cells.get(cell.parent());
                int distance = Math.abs(parent.x() - cell.x()) + Math.abs(parent.y() - cell.y());
                if (distance != 1 || parent.kind() != Kind.START && parent.kind() != Kind.NORMAL) {
                    throw new IllegalArgumentException("Invalid dungeon door");
                }
            }
        }
        if (bosses != 1) { throw new IllegalArgumentException("Dungeon needs exactly one boss room"); }
    }

    // ID로 던전 방을 찾는다.
    public Cell cell(String id) { return cells.get(indexOf(id)); }

    // 두 방이 부모 인덱스로 직접 연결됐는지 확인한다.
    public boolean connects(String left, String right) {
        int a = indexOf(left);
        int b = indexOf(right);
        return cells.get(a).parent() == b || cells.get(b).parent() == a;
    }

    // 방 ID를 방 목록의 인덱스로 바꾼다.
    private int indexOf(String id) {
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i).id().equals(id)) { return i; }
        }
        throw new IllegalArgumentException("Unknown dungeon room: " + id);
    }
}
