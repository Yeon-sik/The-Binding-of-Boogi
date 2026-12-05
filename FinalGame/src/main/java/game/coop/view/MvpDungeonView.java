import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 확정된 방 진행 상태와 지도의 위치, 문 방향을 함께 표시한다. */
public record MvpDungeonView(long tick, int stageId, String currentRoomId, long roomVisit,
        List<Room> rooms, List<Door> doors) {
    // 화면에 표시할 던전의 현재 방과 문 목록을 검사한다.
    public MvpDungeonView {
        ContractIds.stage(stageId);
        ContractIds.token(currentRoomId, "dungeon room ID");
        if (tick < 0 || roomVisit < 1) { throw new IllegalArgumentException("Invalid dungeon context"); }
        rooms = List.copyOf(rooms);
        doors = List.copyOf(doors);
        ContractIds.distinct(rooms.stream().map(Room::id).toList(), "dungeon room IDs");
        if (rooms.stream().noneMatch(room -> room.id().equals(currentRoomId) && room.visited())) {
            throw new IllegalArgumentException("Current room must be visited and present on the map");
        }
        List<String> roomIds = rooms.stream().map(Room::id).toList();
        if (doors.stream().map(Door::direction).distinct().count() != doors.size()
                || doors.stream().anyMatch(door -> !roomIds.contains(door.targetRoomId()))) {
            throw new IllegalArgumentException("Invalid dungeon exits");
        }
    }

    public record Room(String id, String label, DungeonLayout.Kind kind, int mapX, int mapY,
            boolean visited, boolean cleared, Map<MvpDungeonMap.Direction, String> exits, MvpRoomTemplate template) {
        // 지도에 표시할 방의 이름, 종류, 연결과 방문 상태를 검증한다.
        public Room {
            ContractIds.token(id, "dungeon room ID");
            Objects.requireNonNull(label); Objects.requireNonNull(kind);
            Objects.requireNonNull(template);
            exits = Map.copyOf(exits);
            if (cleared && !visited) { throw new IllegalArgumentException("Cleared room must have been visited"); }
        }
    }

    public record Door(MvpDungeonMap.Direction direction, String targetRoomId, boolean open) {
        // 문이 연결하는 방향과 대상 방 ID를 검사한다.
        public Door { Objects.requireNonNull(direction); ContractIds.token(targetRoomId, "door target"); }
    }

    // 공개 스냅샷에서 지도에 그릴 방과 문 상태를 만든다.
    static MvpDungeonView from(GameSnapshot snapshot) {
        GameSnapshot.Dungeon dungeon = snapshot.dungeon();
        if (dungeon == null) { return null; }
        GameSnapshot.RoomVisit visit = dungeon.current();
        List<MvpDungeonMap.Room> layout = MvpDungeonMap.rooms(dungeon.layout());
        List<Room> rooms = layout.stream().map(room -> new Room(
                room.id(), room.label(), room.kind(), room.mapX(), room.mapY(),
                dungeon.visitedRooms().contains(room.id()), dungeon.clearedRooms().contains(room.id()),
                room.exits(), room.template())).toList();
        MvpDungeonMap.Room current = MvpDungeonMap.room(layout, visit.roomId());
        boolean open = snapshot.phase() == GameSnapshot.Phase.RUNNING && dungeon.clearedRooms().contains(current.id());
        List<Door> doors = new ArrayList<>();
        for (MvpDungeonMap.Direction direction : MvpDungeonMap.Direction.values()) {
            String target = current.exits().get(direction);
            if (target != null) { doors.add(new Door(direction, target, open)); }
        }
        return new MvpDungeonView(snapshot.tick(), snapshot.stageId(), current.id(), visit.number(), rooms, doors);
    }

    // 현재 방문 중인 방의 화면 정보를 반환한다.
    public Room currentRoom() { return room(currentRoomId); }

    // 현재 층에서 보스방 계단을 사용할 수 있는지 확인한다.
    boolean stageExitOpen(GameSnapshot.Phase phase) {
        Room current = currentRoom();
        return MvpStageExit.available(phase, current.kind(), current.cleared());
    }

    // 화면용 방 목록에서 ID로 방을 찾는다.
    Room room(String id) { return rooms.stream().filter(room -> room.id().equals(id)).findFirst().orElseThrow(); }
}
