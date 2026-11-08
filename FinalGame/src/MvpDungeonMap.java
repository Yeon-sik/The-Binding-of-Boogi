import java.util.List;
import java.util.Map;

/** 수동으로 정한 고정 지도. 방 생성·무작위 배치 알고리즘은 아직 사용하지 않는다. */
public final class MvpDungeonMap {
    public static final String FIRST_ROOM = "FIGHT_1";
    public static final int DOOR_HALF_WIDTH = 36;
    public enum Kind { NORMAL, BOSS }
    public enum Direction {
        UP(0, -1), RIGHT(1, 0), DOWN(0, 1), LEFT(-1, 0);
        public final int dx;
        public final int dy;
        Direction(int dx, int dy) { this.dx = dx; this.dy = dy; }
    }

    public record Room(String id, String label, Kind kind, int mapX, int mapY, Map<Direction, String> exits) {
        public Room { exits = Map.copyOf(exits); }
    }

    // 일반방 1 -- 일반방 2 -- 보스방
    //                  |
    //              일반방 3
    public static final List<Room> ROOMS = List.of(
            new Room("FIGHT_1", "일반방 1", Kind.NORMAL, 0, 0, Map.of(Direction.RIGHT, "FIGHT_2")),
            new Room("FIGHT_2", "일반방 2", Kind.NORMAL, 1, 0,
                    Map.of(Direction.LEFT, "FIGHT_1", Direction.RIGHT, "BOSS", Direction.DOWN, "FIGHT_3")),
            new Room("FIGHT_3", "일반방 3", Kind.NORMAL, 1, 1, Map.of(Direction.UP, "FIGHT_2")),
            new Room("BOSS", "보스방", Kind.BOSS, 2, 0, Map.of(Direction.LEFT, "FIGHT_2")));

    private MvpDungeonMap() { }

    public static Room room(String id) {
        return ROOMS.stream().filter(room -> room.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown fixed room: " + id));
    }
}
