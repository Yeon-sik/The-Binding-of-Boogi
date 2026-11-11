import java.util.List;
import java.util.Objects;

/** B 로컬 탐험의 읽기 전용 사본. 현행 v6 전송·원장 계약의 일부는 아니다. */
public record MvpDungeonView(long tick, int stageId, String currentRoomId, long roomVisit,
        List<Room> rooms, List<Door> doors) {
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

    public record Room(String id, String label, MvpDungeonMap.Kind kind, int mapX, int mapY,
            boolean visited, boolean cleared) {
        public Room {
            ContractIds.token(id, "dungeon room ID");
            Objects.requireNonNull(label); Objects.requireNonNull(kind);
            if (cleared && !visited) { throw new IllegalArgumentException("Cleared room must have been visited"); }
        }
    }

    public record Door(MvpDungeonMap.Direction direction, String targetRoomId, boolean open) {
        public Door { Objects.requireNonNull(direction); ContractIds.token(targetRoomId, "door target"); }
    }

    public Room currentRoom() { return rooms.stream().filter(room -> room.id().equals(currentRoomId)).findFirst().orElseThrow(); }
}
