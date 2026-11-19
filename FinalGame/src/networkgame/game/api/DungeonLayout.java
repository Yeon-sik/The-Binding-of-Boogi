package networkgame.game.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

// 던전 지도에 필요한 방의 배치와 연결을 기록해, 게임 진행과 화면 양쪽에서 같은 지도를 읽게 한다.
/** 스테이지의 방을 배치 순서대로 담는다. 각 방의 parent는 양방향 문 하나를 나타낸다. */
public record DungeonLayout(List<Cell> cells) {
    public static final int GRID_SIZE = 5;
    public static final int MAX_ROOMS = 9;

    public enum Kind {
        START, NORMAL, SHOP, GOLD, BOSS;

        public boolean combat() { return this == NORMAL || this == BOSS; }
    }

    public record Cell(String id, Kind kind, int x, int y, int parent, String templateId) {
        public Cell {
            ContractIds.token(id, "dungeon room ID");
            ContractIds.token(templateId, "room template ID");
            Objects.requireNonNull(kind);
            if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) {
                throw new IllegalArgumentException("Dungeon cell is outside the grid");
            }
        }

        public Cell(String id, Kind kind, int x, int y, int parent) { this(id, kind, x, y, parent, "OPEN"); }
    }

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

    public Cell cell(String id) { return cells.get(indexOf(id)); }

    // 두 방 사이에 어느 방향으로든 직접 연결이 정의돼 있는지 확인한다.
    public boolean connects(String left, String right) {
        int a = indexOf(left);
        int b = indexOf(right);
        return cells.get(a).parent() == b || cells.get(b).parent() == a;
    }

    private int indexOf(String id) {
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i).id().equals(id)) { return i; }
        }
        throw new IllegalArgumentException("Unknown dungeon room: " + id);
    }
}
