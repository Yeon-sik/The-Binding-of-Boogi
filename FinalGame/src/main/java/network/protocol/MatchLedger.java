import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** 경기별 원장. 진행 규칙과 별개로 순번, 해시 및 체크포인트를 검증한다. */
final class MatchLedger {
    static final int SCHEMA = 1;
    static final int MAX_ENTRIES = 192;

    record Key(String room, String match, String rules) {
        // 원장을 구분할 방, 경기, 규칙 ID를 검사한다.
        Key {
            ContractIds.room(room);
            ContractIds.uuid(match, "match ID");
            ContractIds.token(rules, "rules version");
        }
    }

    record Entry(Key key, long sequence, long tick, GameDomainEvent event, String previous, String hash) {
        // 원장 항목의 순번, 틱, 해시 형식을 확인한다.
        Entry {
            require(sequence > 0 && sequence <= MAX_ENTRIES && tick >= 0);
            ContractIds.sha256(previous, "previous hash");
            ContractIds.sha256(hash, "hash");
        }

        // 원장 항목을 전송할 EVENT 프레임으로 바꾼다.
        String frame() {
            return RoomCodec.checkedFrame("EVENT|" + SCHEMA + "|" + key.room() + "|" + key.match() + "|"
                    + key.rules() + "|" + sequence + "|" + tick + "|" + event.stageId() + "|" + type(event)
                    + "|" + RoomCodec.base64(payload(event)) + "|" + previous + "|" + hash);
        }
    }

    private final Key key;
    private final List<Entry> entries = new ArrayList<>();
    private String head;

    // 경기 식별 정보로 새 원장의 시작 해시를 만든다.
    MatchLedger(Key key) {
        this.key = key;
        head = digest(encode(out -> {
            string(out, "NetworkGame.Genesis.v1");
            header(out, key);
        }));
    }

    // 원장이 속한 경기의 식별 정보를 반환한다.
    Key key() { return key; }
    // 확정된 원장 항목의 읽기 전용 사본을 반환한다.
    List<Entry> entries() { return List.copyOf(entries); }

    // 이벤트에 순번과 연결 해시를 붙여 원장에 추가한다.
    List<Entry> append(long tick, List<GameDomainEvent> events) {
        require(events.size() <= MAX_ENTRIES - entries.size());
        List<Entry> appended = new ArrayList<>();
        for (GameDomainEvent event : events) {
            Entry entry = create(key, entries.size() + 1L, tick, event, head);
            accept(entry);
            appended.add(entry);
        }
        return appended;
    }

    // 수신 원장 항목의 순번과 해시 연결을 검증해 반영한다.
    boolean accept(Entry entry) {
        require(key.equals(entry.key()));
        if (entry.sequence() <= entries.size()) {
            require(entries.get((int) entry.sequence() - 1).equals(entry));
            return false;
        }
        require(entry.sequence() == entries.size() + 1L && head.equals(entry.previous()));
        require(entries.isEmpty() || entry.tick() >= entries.getLast().tick());
        require(entry.equals(create(key, entry.sequence(), entry.tick(), entry.event(), head)));
        entries.add(entry);
        head = entry.hash();
        return true;
    }

    // 현재 원장 순번과 해시를 포함한 게임 스냅샷을 만든다.
    VerifiedSnapshot checkpoint(GameSnapshot game) {
        return new VerifiedSnapshot(SCHEMA, key.room(), key.match(), key.rules(), entries.size(), head, game);
    }

    // 스냅샷의 틱과 원장 검증 정보가 현재 기록과 일치하는지 확인한다.
    void verify(VerifiedSnapshot snapshot) {
        require(!entries.isEmpty() && snapshot.game().tick() >= entries.getLast().tick()
                && checkpoint(snapshot.game()).equals(snapshot));
    }

    // EVENT 프레임을 원장 항목과 게임 이벤트로 복원한다.
    static Entry decode(String frame) {
        String[] f = RoomCodec.fields(frame);
        RoomCodec.requireLength(f, 12);
        require(f[0].equals("EVENT") && f[1].equals(Integer.toString(SCHEMA)));
        GameDomainEvent event = readEvent(f[8], Integer.parseInt(f[7]), RoomCodec.bytes(f[9]));
        return new Entry(new Key(f[2], f[3], f[4]), Long.parseLong(f[5]), Long.parseLong(f[6]), event, f[10], f[11]);
    }

    // 이전 해시와 이벤트 내용을 사용해 새 원장 항목을 만든다.
    private static Entry create(Key key, long seq, long tick, GameDomainEvent event, String previous) {
        byte[] payload = payload(event);
        String hash = digest(encode(out -> {
            header(out, key);
            out.writeLong(seq);
            out.writeLong(tick);
            out.writeInt(event.stageId());
            string(out, type(event));
            out.writeInt(payload.length);
            out.write(payload);
            string(out, previous);
        }));
        return new Entry(key, seq, tick, event, previous, hash);
    }

    // 스키마 버전과 경기 식별 정보를 해시 입력에 쓴다.
    private static void header(DataOutputStream out, Key key) throws IOException {
        out.writeInt(SCHEMA);
        string(out, key.room());
        string(out, key.match());
        string(out, key.rules());
    }

    // 게임 이벤트를 전송용 타입 이름으로 바꾼다.
    private static String type(GameDomainEvent event) {
        return switch (event) {
            case GameDomainEvent.MatchStarted ignored -> "MATCH_STARTED";
            case GameDomainEvent.StageStarted ignored -> "STAGE_STARTED";
            case GameDomainEvent.DungeonRoomDiscovered ignored -> "DUNGEON_ROOM_DISCOVERED";
            case GameDomainEvent.DungeonRoomCleared ignored -> "DUNGEON_ROOM_CLEARED";
            case GameDomainEvent.DungeonRoomReset ignored -> "DUNGEON_ROOM_RESET";
            case GameDomainEvent.ItemAcquired ignored -> "ITEM_ACQUIRED";
            case GameDomainEvent.MonsterSpawned ignored -> "MONSTER_SPAWNED";
            case GameDomainEvent.MonsterKilled ignored -> "MONSTER_KILLED";
            case GameDomainEvent.PlayerDown ignored -> "PLAYER_DOWN";
            case GameDomainEvent.StageCleared ignored -> "STAGE_CLEARED";
            case GameDomainEvent.MatchCleared ignored -> "MATCH_CLEARED";
            case GameDomainEvent.MatchFailed ignored -> "MATCH_FAILED";
            case GameDomainEvent.MatchAborted ignored -> "MATCH_ABORTED";
        };
    }

    // 이벤트 종류별 데이터를 바이트 배열로 직렬화한다.
    private static byte[] payload(GameDomainEvent event) {
        return encode(out -> {
            switch (event) {
                case GameDomainEvent.MatchStarted e -> {
                    out.writeInt(e.playerIds().size());
                    for (String id : e.playerIds().stream().sorted().toList()) { string(out, id); }
                    out.writeInt(e.totalStages());
                }
                case GameDomainEvent.StageStarted e -> {
                    string(out, e.definitionId());
                    if (e.layout() != null) { writeLayout(out, e.layout()); }
                }
                case GameDomainEvent.DungeonRoomDiscovered e -> visit(out, e.visit());
                case GameDomainEvent.DungeonRoomCleared e -> visit(out, e.visit());
                case GameDomainEvent.DungeonRoomReset e -> visit(out, e.visit());
                case GameDomainEvent.ItemAcquired e -> {
                    string(out, e.playerId()); string(out, e.sourceId()); string(out, e.itemId()); out.writeLong(e.paidGold());
                }
                case GameDomainEvent.MonsterSpawned e -> {
                    string(out, e.entityId());
                    string(out, e.kindId());
                    out.writeInt(e.x());
                    out.writeInt(e.y());
                    out.writeInt(e.maxHp());
                }
                case GameDomainEvent.MonsterKilled e -> { string(out, e.entityId()); string(out, e.killerPlayerId()); }
                case GameDomainEvent.PlayerDown e -> { string(out, e.playerId()); string(out, e.reason()); }
                case GameDomainEvent.MatchFailed e -> string(out, e.reason());
                case GameDomainEvent.MatchAborted e -> string(out, e.reason().name());
                case GameDomainEvent.StageCleared ignored -> { }
                case GameDomainEvent.MatchCleared ignored -> { }
            }
        });
    }

    // 이벤트 종류에 맞는 바이트 데이터를 읽어 도메인 이벤트로 바꾼다.
    private static GameDomainEvent readEvent(String type, int stage, byte[] payload) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            GameDomainEvent event = switch (type) {
                case "MATCH_STARTED" -> {
                    int count = in.readInt();
                    require(count == 2);
                    yield new GameDomainEvent.MatchStarted(List.of(string(in), string(in)), in.readInt());
                }
                case "STAGE_STARTED" -> {
                    String definitionId = string(in);
                    yield new GameDomainEvent.StageStarted(stage, definitionId, in.available() == 0 ? null : readLayout(in));
                }
                case "DUNGEON_ROOM_DISCOVERED" -> new GameDomainEvent.DungeonRoomDiscovered(stage, visit(in));
                case "DUNGEON_ROOM_CLEARED" -> new GameDomainEvent.DungeonRoomCleared(stage, visit(in));
                case "DUNGEON_ROOM_RESET" -> new GameDomainEvent.DungeonRoomReset(stage, visit(in));
                case "ITEM_ACQUIRED" -> new GameDomainEvent.ItemAcquired(stage, string(in), string(in), string(in), in.readLong());
                case "MONSTER_SPAWNED" -> new GameDomainEvent.MonsterSpawned(stage, string(in), string(in),
                        in.readInt(), in.readInt(), in.readInt());
                case "MONSTER_KILLED" -> new GameDomainEvent.MonsterKilled(stage, string(in), string(in));
                case "PLAYER_DOWN" -> new GameDomainEvent.PlayerDown(stage, string(in), string(in));
                case "STAGE_CLEARED" -> new GameDomainEvent.StageCleared(stage);
                case "MATCH_CLEARED" -> new GameDomainEvent.MatchCleared(stage);
                case "MATCH_FAILED" -> new GameDomainEvent.MatchFailed(stage, string(in));
                case "MATCH_ABORTED" -> new GameDomainEvent.MatchAborted(stage, GameModule.AbortReason.valueOf(string(in)));
                default -> throw new IllegalArgumentException("Unknown event type");
            };
            require(event.stageId() == stage && Arrays.equals(payload(event), payload));
            return event;
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid event payload", e);
        }
    }

    // 던전 배치의 각 방과 연결 정보를 바이너리로 쓴다.
    private static void writeLayout(DataOutputStream out, DungeonLayout layout) throws IOException {
        out.writeInt(layout.cells().size());
        for (DungeonLayout.Cell cell : layout.cells()) {
            string(out, cell.id());
            string(out, cell.kind().name());
            out.writeInt(cell.x());
            out.writeInt(cell.y());
            out.writeInt(cell.parent());
            string(out, cell.templateId());
        }
    }

    // 바이너리에서 방 목록과 던전 연결 정보를 읽는다.
    private static DungeonLayout readLayout(DataInputStream in) throws IOException {
        int count = in.readInt();
        require(count >= 2 && count <= DungeonLayout.MAX_ROOMS);
        List<DungeonLayout.Cell> cells = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            cells.add(new DungeonLayout.Cell(string(in), DungeonLayout.Kind.valueOf(string(in)),
                    in.readInt(), in.readInt(), in.readInt(), string(in)));
        }
        return new DungeonLayout(cells);
    }

    // 방 ID와 방문 번호를 바이너리로 쓴다.
    private static void visit(DataOutputStream out, GameSnapshot.RoomVisit visit) throws IOException {
        string(out, visit.roomId());
        out.writeLong(visit.number());
    }

    // 바이너리에서 방 ID와 방문 번호를 읽는다.
    private static GameSnapshot.RoomVisit visit(DataInputStream in) throws IOException {
        return new GameSnapshot.RoomVisit(string(in), in.readLong());
    }

    // 원장 데이터를 바이너리 스트림에 쓰는 작업을 정의한다.
    private interface Writer { void write(DataOutputStream out) throws IOException; }

    // 기록 콜백이 쓴 데이터를 바이트 배열로 모은다.
    private static byte[] encode(Writer writer) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writer.write(out);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to encode ledger", e);
        }
    }

    // 문자열의 바이트 길이와 UTF-8 데이터를 쓴다.
    private static void string(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    // 길이를 검증한 뒤 UTF-8 문자열을 읽는다.
    private static String string(DataInputStream in) throws IOException {
        int size = in.readInt();
        require(size > 0 && size <= 32 && size <= in.available());
        return new String(in.readNBytes(size), StandardCharsets.UTF_8);
    }

    // 입력 바이트의 SHA-256 해시를 16진수 문자열로 계산한다.
    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // 원장 무결성 조건이 깨지면 예외를 던진다.
    private static void require(boolean valid) {
        if (!valid) { throw new IllegalArgumentException("Ledger integrity check failed"); }
    }
}
