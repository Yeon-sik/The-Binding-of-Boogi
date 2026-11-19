package networkgame.game.coop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import networkgame.game.api.ContractIds;
import networkgame.game.api.DungeonLayout;
import networkgame.game.api.GameSnapshot;

// 서버와 Swing 화면이 같은 GameSnapshot에서 방과 문의 표시 정보를 다시 계산할 수 있게 한다.
/** 확정된 방 진행 상태와 지도의 위치, 문 방향을 함께 표시한다. */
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

    public record Room(String id, String label, DungeonLayout.Kind kind, int mapX, int mapY,
            boolean visited, boolean cleared, Map<MvpDungeonMap.Direction, String> exits, MvpRoomTemplate template) {
        public Room {
            ContractIds.token(id, "dungeon room ID");
            Objects.requireNonNull(label); Objects.requireNonNull(kind);
            Objects.requireNonNull(template);
            exits = Map.copyOf(exits);
            if (cleared && !visited) { throw new IllegalArgumentException("Cleared room must have been visited"); }
        }
    }

    public record Door(MvpDungeonMap.Direction direction, String targetRoomId, boolean open) {
        public Door { Objects.requireNonNull(direction); ContractIds.token(targetRoomId, "door target"); }
    }

    // 스냅샷의 던전 진행 상태를 방 목록에 적용하고, 현재 방에서 열린 문을 계산한다.
    public static MvpDungeonView from(GameSnapshot snapshot) {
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

    public Room currentRoom() { return room(currentRoomId); }

    public Room room(String id) { return rooms.stream().filter(room -> room.id().equals(id)).findFirst().orElseThrow(); }
}
