package networkgame.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import networkgame.game.api.ContractIds;
import networkgame.game.api.DungeonLayout;
import networkgame.game.api.GameInput;
import networkgame.game.api.GameSnapshot;
import networkgame.net.NetworkSecurity;

// 네트워크로 오가는 한 줄 문자열을 방 요청 및 로비·경기 상태 데이터로 바꾸는 변환기다.
/** 계정·방 프로토콜의 UTF-8 줄 프레임과 공통 게임 타입 사이의 경계. */
public final class RoomCodec {
    public static final String VERSION = "7";
    public static final String DUNGEON_VERSION = "8";
    public static final int MAX_MONSTERS = GameSnapshot.MAX_MONSTERS;
    public static final int MAX_BULLETS = GameSnapshot.MAX_BULLETS;
    public static final int MAX_ROOMS = 16;
    static final int MAX_PICKUPS = 16;

    public sealed interface Request permits Credentials, ListRooms, Create, Join, Leave, Sync, Ready, Input {
        long id();
    }

    public record Credentials(long id, boolean signup, String username, String password) implements Request { }
    public record ListRooms(long id) implements Request { }
    public record Create(long id, String name) implements Request { }
    public record Join(long id, String roomId) implements Request { }
    public record Leave(long id, String roomId) implements Request { }
    public record Sync(long id, String roomId) implements Request { }
    public record Ready(long id, String roomId, boolean ready) implements Request { }
    public record Input(long id, String roomId, String matchId, int stageId,
            GameSnapshot.RoomVisit visit, GameInput input) implements Request { }

    public record RoomInfo(String roomId, String name, int members, LobbySnapshot.Phase phase) {
        public RoomInfo {
            ContractIds.room(roomId);
            roomName(name);
            if (members < 0 || members > 2 || phase == null) { throw badFormat(); }
        }
    }

    private RoomCodec() { }

    public static boolean supports(String version) { return VERSION.equals(version) || DUNGEON_VERSION.equals(version); }

    // 요청 이름과 필드 형식을 읽어 서버가 처리할 타입으로 변환한다.
    public static Request request(String frame) {
        String[] f = fields(frame);
        if (f.length < 2) { throw badFormat(); }
        long id = Long.parseLong(f[1]);
        if (id < 1) { throw badFormat(); }
        return switch (f[0]) {
            case "SIGNUP", "LOGIN" -> {
                requireLength(f, 4);
                yield new Credentials(id, f[0].equals("SIGNUP"), text(f[2]), text(f[3]));
            }
            case "LIST_ROOMS" -> { requireLength(f, 2); yield new ListRooms(id); }
            case "CREATE_ROOM" -> { requireLength(f, 3); yield new Create(id, roomName(text(f[2]))); }
            case "JOIN_ROOM" -> { requireLength(f, 3); yield new Join(id, ContractIds.room(f[2])); }
            case "LEAVE_ROOM" -> { requireLength(f, 3); yield new Leave(id, ContractIds.room(f[2])); }
            case "SYNC_REQUEST" -> { requireLength(f, 3); yield new Sync(id, ContractIds.room(f[2])); }
            case "SET_READY" -> {
                requireLength(f, 4);
                yield new Ready(id, ContractIds.room(f[2]), flag(f[3]));
            }
            case "MOVE_INPUT", "ATTACK" -> {
                if (f.length != 7 && f.length != 9) { throw badFormat(); }
                int dx = integer(f[5]);
                int dy = integer(f[6]);
                GameInput input = f[0].equals("ATTACK") ? new GameInput.Attack(dx, dy) : new GameInput.Move(dx, dy);
                GameSnapshot.RoomVisit visit = f.length == 9 ? visit(f[7], f[8]) : null;
                yield new Input(id, ContractIds.room(f[2]), ContractIds.uuid(f[3], "match ID"),
                        ContractIds.stage(integer(f[4])), visit, input);
            }
            default -> throw badFormat();
        };
    }

    public static String input(long requestId, VerifiedSnapshot view, GameInput input) {
        String command;
        int dx;
        int dy;
        switch (input) {
            case GameInput.Move move -> { command = "MOVE_INPUT"; dx = move.dx(); dy = move.dy(); }
            case GameInput.Attack attack -> { command = "ATTACK"; dx = attack.dx(); dy = attack.dy(); }
        }
        GameSnapshot.RoomVisit visit = view.game().roomVisit();
        String context = visit == null ? "" : "|" + visit.roomId() + "|" + visit.number();
        return checkedFrame(command + "|" + requestId + "|" + view.roomId() + "|" + view.matchId()
                + "|" + view.game().stageId() + "|" + dx + "|" + dy + context);
    }

    public static String credentials(String command, long id, String username, String password) {
        return command + "|" + id + "|" + base64(username.getBytes(StandardCharsets.UTF_8))
                + "|" + base64(password.getBytes(StandardCharsets.UTF_8));
    }

    public static String result(long id, String status, String value) {
        return "RESULT|" + id + "|" + status + "|" + value;
    }

    public static String roomName(String name) {
        if (name == null || name.isBlank() || !name.equals(name.strip())
                || name.codePointCount(0, name.length()) > 32
                || name.getBytes(StandardCharsets.UTF_8).length > 96
                || name.codePoints().anyMatch(Character::isISOControl)) { throw badFormat(); }
        return name;
    }

    public static String roomList(List<RoomInfo> rooms) {
        if (rooms.size() > MAX_ROOMS) { throw badFormat(); }
        String value = rooms.stream().map(room -> room.roomId() + "," + room.members() + "," + room.phase()
                + "," + base64(room.name().getBytes(StandardCharsets.UTF_8))).collect(Collectors.joining(";"));
        checkedFrame(result(Long.MAX_VALUE, "OK", value));
        return value;
    }

    public static List<RoomInfo> roomList(String value) {
        List<RoomInfo> rooms = Arrays.stream(rows(value, MAX_ROOMS)).map(row -> {
            String[] f = columns(row, 4);
            return new RoomInfo(id(f[0]), text(f[3]), integer(f[1]), LobbySnapshot.Phase.valueOf(f[2]));
        }).toList();
        ContractIds.distinct(rooms.stream().map(RoomInfo::roomId).toList(), "room IDs");
        return rooms;
    }

    public static String lobby(LobbySnapshot lobby) {
        return "LOBBY|" + lobby.roomId() + "|" + lobby.phase() + "|" + lobby.members().stream()
                .map(member -> member.playerId() + "," + (member.ready() ? "1" : "0"))
                .collect(Collectors.joining(";"));
    }

    public static LobbySnapshot lobby(String frame) {
        String[] f = fields(frame);
        requireLength(f, 4);
        if (!f[0].equals("LOBBY")) { throw badFormat(); }
        List<LobbySnapshot.Member> members = Arrays.stream(rows(f[3], 2)).map(row -> {
            String[] member = columns(row, 2);
            return new LobbySnapshot.Member(id(member[0]), flag(member[1]));
        }).toList();
        return new LobbySnapshot(f[1], LobbySnapshot.Phase.valueOf(f[2]), members);
    }

    // 검증 정보와 게임 상태를 서버가 전송하거나 저장할 스냅샷 프레임으로 변환한다.
    public static String snapshot(VerifiedSnapshot view) {
        GameSnapshot s = view.game();
        checkCounts(s);
        String players = s.players().stream().map(p -> id(p.playerId()) + "," + p.x() + "," + p.y()
                + "," + p.hp() + "," + p.maxHp()).collect(Collectors.joining(";"));
        String monsters = s.monsters().stream().map(m -> {
            String row = id(m.entityId()) + "," + m.kindId() + "," + m.x() + "," + m.y() + "," + m.hp() + "," + m.maxHp();
            GameSnapshot.MonsterAttack attack = m.attack();
            return attack == null ? row : row + "," + attack.facing() + "," + attack.frame();
        }).collect(Collectors.joining(";"));
        String bullets = s.bullets().stream().map(b -> {
            String row = id(b.entityId()) + "," + id(b.ownerId()) + "," + b.x() + "," + b.y();
            return b.hostile() ? row + "," + b.facing() : row;
        }).collect(Collectors.joining(";"));
        String pickups = s.pickups().stream().map(p -> p.entityId() + "," + p.x() + "," + p.y()
                + "," + p.gold()).collect(Collectors.joining(";"));
        String dungeon = s.dungeon() == null ? "" : "|" + dungeon(s.dungeon());
        return checkedFrame("SNAPSHOT|" + view.schemaVersion() + "|" + id(view.roomId()) + "|" + view.matchId()
                + "|" + view.rulesVersion() + "|" + view.sequence() + "|" + view.headHash() + "|" + s.tick()
                + "|" + s.phase() + "|" + s.stageId() + "|" + players + "|" + monsters + "|" + bullets
                + "|" + pickups + dungeon);
    }

    // 받은 스냅샷 프레임을 게임 상태와 원장 검증 정보로 분리해서 읽는다.
    public static VerifiedSnapshot snapshot(String frame) {
        String[] f = fields(frame);
        if (f.length < 13 || f.length > 15) { throw badFormat(); }
        if (!f[0].equals("SNAPSHOT")) { throw badFormat(); }
        List<GameSnapshot.Player> players = Arrays.stream(rows(f[10], 2)).map(row -> {
            String[] p = columns(row, 5);
            return new GameSnapshot.Player(id(p[0]), integer(p[1]), integer(p[2]), integer(p[3]), integer(p[4]));
        }).toList();
        List<GameSnapshot.Monster> monsters = Arrays.stream(rows(f[11], MAX_MONSTERS)).map(row -> {
            String[] m = row.split(",", -1);
            if (m.length != 6 && m.length != 8) { throw badFormat(); }
            GameSnapshot.MonsterAttack attack = m.length == 8
                    ? new GameSnapshot.MonsterAttack(GameSnapshot.Facing.valueOf(m[6]), integer(m[7])) : null;
            return new GameSnapshot.Monster(id(m[0]), m[1], integer(m[2]), integer(m[3]), integer(m[4]), integer(m[5]), attack);
        }).toList();
        List<GameSnapshot.Bullet> bullets = Arrays.stream(rows(f[12], MAX_BULLETS)).map(row -> {
            String[] b = row.split(",", -1);
            if (b.length != 4 && b.length != 5) { throw badFormat(); }
            GameSnapshot.Facing facing = b.length == 5 ? GameSnapshot.Facing.valueOf(b[4]) : null;
            return new GameSnapshot.Bullet(id(b[0]), id(b[1]), integer(b[2]), integer(b[3]), facing);
        }).toList();
        List<GameSnapshot.Pickup> pickups = f.length == 13 ? List.of()
                : Arrays.stream(rows(f[13], MAX_PICKUPS)).map(row -> {
                    String[] p = columns(row, 4);
                    return new GameSnapshot.Pickup(p[0], integer(p[1]), integer(p[2]), Long.parseLong(p[3]));
                }).toList();
        GameSnapshot game = new GameSnapshot(Long.parseLong(f[7]), GameSnapshot.Phase.valueOf(f[8]), integer(f[9]),
                players, monsters, bullets, pickups, f.length == 15 ? dungeon(f[14]) : null);
        return new VerifiedSnapshot(integer(f[1]), id(f[2]), f[3], f[4], Long.parseLong(f[5]), f[6], game);
    }

    private static GameSnapshot.RoomVisit visit(String roomId, String number) {
        return new GameSnapshot.RoomVisit(roomId, Long.parseLong(number));
    }

    private static String dungeon(GameSnapshot.Dungeon dungeon) {
        // The immutable layout is sent in STAGE_STARTED. Only progress is repeated in snapshots.
        if (dungeon.visitedRooms().size() > DungeonLayout.MAX_ROOMS) { throw badFormat(); }
        return dungeon.current().roomId() + "," + dungeon.current().number()
                + "," + dungeon.visitedRooms().stream().sorted().collect(Collectors.joining(";"))
                + "," + dungeon.clearedRooms().stream().sorted().collect(Collectors.joining(";"));
    }

    private static GameSnapshot.Dungeon dungeon(String field) {
        String[] fields = columns(field, 4);
        return new GameSnapshot.Dungeon(visit(fields[0], fields[1]), roomIds(fields[2]), roomIds(fields[3]));
    }

    private static Set<String> roomIds(String field) {
        List<String> rooms = List.of(rows(field, DungeonLayout.MAX_ROOMS));
        ContractIds.distinct(rooms, "dungeon room IDs");
        return Set.copyOf(rooms);
    }

    private static void checkCounts(GameSnapshot snapshot) {
        if (snapshot.players().size() > 2 || snapshot.monsters().size() > MAX_MONSTERS
                || snapshot.bullets().size() > MAX_BULLETS || snapshot.pickups().size() > MAX_PICKUPS) { throw badFormat(); }
    }

    public static String checkedFrame(String frame) {
        if (!NetworkSecurity.validFrame(frame)) { throw badFormat(); }
        return frame;
    }

    public static String[] fields(String frame) { return checkedFrame(frame).split("\\|", -1); }
    public static String base64(byte[] bytes) { return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    static byte[] bytes(String text) { return Base64.getUrlDecoder().decode(text); }

    private static String text(String field) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes(field))).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 field", e);
        }
    }

    public static void requireLength(String[] fields, int length) {
        if (fields.length != length) { throw badFormat(); }
    }

    private static String[] rows(String rows, int max) {
        String[] values = rows.isEmpty() ? new String[0] : rows.split(";", -1);
        if (values.length > max) { throw badFormat(); }
        return values;
    }

    private static String[] columns(String row, int size) {
        String[] columns = row.split(",", -1);
        requireLength(columns, size);
        return columns;
    }

    private static boolean flag(String value) {
        return switch (value) {
            case "1" -> true;
            case "0" -> false;
            default -> throw badFormat();
        };
    }

    private static String id(String value) {
        if (value.length() > 20) { throw badFormat(); }
        return value;
    }

    private static int integer(String value) { return Integer.parseInt(value); }
    private static IllegalArgumentException badFormat() { return new IllegalArgumentException("Invalid room protocol frame"); }
}
