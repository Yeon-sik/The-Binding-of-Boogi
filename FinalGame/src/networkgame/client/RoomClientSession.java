package networkgame.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import networkgame.game.api.ContractIds;
import networkgame.game.api.GameInput;
import networkgame.game.api.GameSnapshot;
import networkgame.protocol.LobbySnapshot;
import networkgame.protocol.MatchLedger;
import networkgame.protocol.RoomCodec;
import networkgame.protocol.RoomMatchReplica;
import networkgame.protocol.VerifiedSnapshot;

// 사용자 요청과 서버 응답을 연결하고, 화면이 그릴 현재 접속·방 상태를 한곳에서 관리한다.
/** 연결·요청·방 상태. 공개 메서드와 상태 변경은 EDT에서만 실행한다. */
final class RoomClientSession {
    enum Stage { DISCONNECTED, CONNECTING, AUTH, ROOMS, LOBBY }
    private enum Action { SIGNUP, LOGIN, LIST_ROOMS, CREATE_ROOM, JOIN_ROOM, LEAVE_ROOM, SET_READY, SYNC_REQUEST }
    private record Pending(long id, Action action, String argument, long started) { }
    record View(Stage stage, boolean busy, boolean error, String message, String username,
            List<RoomCodec.RoomInfo> rooms, String roomId, String roomName, String selfPlayerId,
            LobbySnapshot lobby, VerifiedSnapshot game) { }

    private final Consumer<View> listener;
    private final Timer maintenance = new Timer(1000, event -> maintain());
    private final Set<Long> inputRequests = new LinkedHashSet<>();
    private GameClient client;
    private int generation;
    private long requestId;
    private long lastPing;
    private boolean welcomed;
    private Stage stage = Stage.DISCONNECTED;
    private Pending pending;
    private boolean error;
    private String message = "서버 주소와 포트를 확인한 뒤 연결하세요.";
    private String username = "";
    private List<RoomCodec.RoomInfo> rooms = List.of();
    private String roomId;
    private String roomName;
    private String selfPlayerId;
    private LobbySnapshot lobby;
    private LobbySnapshot joiningLobby;
    private VerifiedSnapshot game;
    private RoomMatchReplica replica;

    private final String version;

    RoomClientSession(String version, Consumer<View> listener) {
        this.version = version;
        this.listener = listener;
    }

    View view() {
        requireEdt();
        return new View(stage, stage == Stage.CONNECTING || pending != null, error, message, username,
                rooms, roomId, roomName, selfPlayerId, lobby, game);
    }

    // 소켓 연결은 백그라운드에서 열고, 받은 프레임은 Swing 이벤트 스레드로 돌려보낸다.
    void connect(String host, int port, String fingerprint) {
        requireEdt();
        if (stage != Stage.DISCONNECTED) { return; }
        if (host.isBlank() || port < 1 || port > 65535) { fail("서버 주소와 1~65535 사이의 포트를 입력하세요."); return; }
        if (!fingerprint.matches("[0-9a-fA-F]{64}")) {
            fail("서버 지문 설정이 필요합니다. 실행 시 ServerFingerprint를 지정하세요."); return;
        }
        ConnectionEvents events = new ConnectionEvents(++generation);
        client = new GameClient(host.strip(), port, fingerprint, version, events::frame, events::closed);
        events.source = client;
        stage = Stage.CONNECTING;
        welcomed = false;
        message = "서버에 안전하게 연결하는 중입니다…";
        error = false;
        changed();
        Thread.ofVirtual().name("RoomClientConnect").start(() -> {
            try { events.source.connect(); events.post(new Notice(null, null, true)); }
            catch (IOException e) { events.closed(e.getMessage()); }
        });
    }

    void disconnect() {
        requireEdt();
        error = false;
        disconnect("연결을 종료했습니다.");
    }

    private void disconnect(String reason) {
        requireEdt();
        generation++;
        maintenance.stop();
        GameClient previous = client;
        client = null;
        if (previous != null) { previous.close(); }
        stage = Stage.DISCONNECTED;
        pending = null;
        welcomed = false;
        requestId = 0;
        inputRequests.clear();
        username = "";
        rooms = List.of();
        clearRoom();
        message = reason == null ? "서버 연결이 종료되었습니다. 다시 연결하세요." : reason;
        changed();
    }

    void authenticate(boolean signup, String account, String password) {
        requireEdt();
        if (stage != Stage.AUTH || pending != null) { return; }
        if (!account.matches("[A-Za-z0-9_]{3,24}") || password.length() < 8 || password.length() > 128) {
            fail("아이디는 영문·숫자·밑줄 3~24자, 비밀번호는 8~128자로 입력하세요."); return;
        }
        begin(signup ? Action.SIGNUP : Action.LOGIN, account,
                "|" + encode(account) + "|" + encode(password));
    }

    void refreshRooms() {
        requireEdt();
        if (stage == Stage.ROOMS && pending == null) { begin(Action.LIST_ROOMS, "", ""); }
    }

    void createRoom(String name) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null) { return; }
        try { RoomCodec.roomName(name.strip()); }
        catch (IllegalArgumentException e) { fail("방 이름은 공백만 사용할 수 없으며 32자 이내로 입력하세요."); return; }
        begin(Action.CREATE_ROOM, name.strip(), "|" + encode(name.strip()));
    }

    void joinRoom(RoomCodec.RoomInfo room) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null) { return; }
        if (room.members() >= 2 || room.phase() == LobbySnapshot.Phase.PLAYING) {
            fail("지금 입장할 수 없는 방입니다. 목록을 새로고침하세요."); return;
        }
        roomName = room.name();
        begin(Action.JOIN_ROOM, room.roomId(), "|" + room.roomId());
    }

    void leaveRoom() {
        requireEdt();
        if (stage == Stage.LOBBY && pending == null) { begin(Action.LEAVE_ROOM, "", "|" + roomId); }
    }

    void toggleReady() {
        requireEdt();
        if (stage != Stage.LOBBY || pending != null || lobby == null || lobby.phase() != LobbySnapshot.Phase.WAITING) { return; }
        boolean ready = lobby.members().stream().filter(member -> member.playerId().equals(selfPlayerId))
                .findFirst().orElseThrow().ready();
        begin(Action.SET_READY, "", "|" + roomId + "|" + (ready ? "0" : "1"));
    }

    boolean sendInput(GameInput input) {
        requireEdt();
        if (client == null || stage != Stage.LOBBY || game == null || pending != null
                || game.game().phase() != GameSnapshot.Phase.RUNNING) { return false; }
        long id = ++requestId;
        if (!client.send(RoomCodec.input(id, game, input))) { return false; }
        inputRequests.add(id);
        if (inputRequests.size() > 256) { inputRequests.remove(inputRequests.iterator().next()); }
        return true;
    }

    private void begin(Action action, String argument, String suffix) {
        pending = new Pending(++requestId, action, argument, System.nanoTime());
        error = false;
        message = switch (action) {
            case SIGNUP -> "회원가입 처리 중입니다…";
            case LOGIN -> "로그인 중입니다…";
            case LIST_ROOMS -> "방 목록을 불러오는 중입니다…";
            case CREATE_ROOM -> "방을 만드는 중입니다…";
            case JOIN_ROOM -> "방에 입장하는 중입니다…";
            case LEAVE_ROOM -> "방에서 나가는 중입니다…";
            case SET_READY -> "준비 상태를 변경하는 중입니다…";
            case SYNC_REQUEST -> "대기실 상태를 확인하는 중입니다…";
        };
        if (!client.send(action + "|" + pending.id() + suffix)) {
            error = true;
            disconnect("요청을 보낼 수 없습니다. 서버에 다시 연결하세요.");
            return;
        }
        changed();
    }

    // 메시지 종류별로 처리하고, 원장과 대조한 경기 스냅샷을 화면에 전달한다.
    private void receive(String frame) {
        String[] fields = RoomCodec.fields(frame);
        switch (fields[0]) {
            case "WELCOME" -> {
                RoomCodec.requireLength(fields, 3);
                if (welcomed || stage != Stage.CONNECTING || !fields[1].equals(version)) { throw invalid(); }
                ContractIds.uuid(fields[2], "session ID");
                welcomed = true;
            }
            case "RESULT" -> result(fields);
            case "ROOMS" -> {
                RoomCodec.requireLength(fields, 2);
                if (stage != Stage.ROOMS) { throw invalid(); }
                rooms = RoomCodec.roomList(fields[1]);
                changed();
            }
            case "LOBBY" -> {
                LobbySnapshot incoming = RoomCodec.lobby(frame);
                if (incoming.members().size() > 2) { throw invalid(); }
                if (roomId == null && pending != null
                        && (pending.action() == Action.CREATE_ROOM || pending.action() == Action.JOIN_ROOM)) {
                    joiningLobby = incoming;
                } else { acceptLobby(incoming); changed(); }
            }
            case "EVENT" -> {
                if (replica == null) { throw invalid(); }
                replica.accept(MatchLedger.decode(frame));
            }
            case "SNAPSHOT" -> {
                if (replica == null) { throw invalid(); }
                VerifiedSnapshot incoming = RoomCodec.snapshot(frame);
                if (replica.accept(incoming)) { game = replica.latest(); changed(); }
            }
            case "ERROR" -> {
                RoomCodec.requireLength(fields, 2);
                if (fields[1].equals("ROOM_LIMIT") && roomId != null) {
                    pending = null;
                    clearRoom();
                    stage = Stage.ROOMS;
                    refreshRooms();
                }
                fail(reason(fields[1]));
            }
            case "BYE" -> disconnect("서버가 연결을 종료했습니다.");
            default -> throw invalid();
        }
    }

    private void result(String[] fields) {
        RoomCodec.requireLength(fields, 4);
        long id = Long.parseLong(fields[1]);
        if (pending == null || id != pending.id()) {
            if (inputRequests.remove(id) && !fields[2].equals("OK")) { fail(reason(fields[2])); return; }
            throw invalid();
        }
        Pending completed = pending;
        pending = null;
        if (!fields[2].equals("OK")) {
            joiningLobby = null;
            fail(reason(fields[2]));
            return;
        }
        error = false;
        switch (completed.action()) {
            case SIGNUP -> message = "가입했습니다. 같은 아이디와 비밀번호로 로그인하세요.";
            case LOGIN -> {
                ContractIds.uuid(fields[3], "account ID");
                username = completed.argument();
                stage = Stage.ROOMS;
                refreshRooms();
            }
            case LIST_ROOMS -> {
                rooms = RoomCodec.roomList(fields[3]);
                message = "입장할 방을 선택하거나 새 방을 만드세요.";
            }
            case CREATE_ROOM, JOIN_ROOM -> {
                if (completed.action() == Action.CREATE_ROOM) {
                    String[] joined = fields[3].split(",", -1);
                    RoomCodec.requireLength(joined, 2);
                    roomId = ContractIds.room(joined[0]);
                    selfPlayerId = ContractIds.player(joined[1]);
                    roomName = completed.argument();
                } else {
                    roomId = completed.argument();
                    selfPlayerId = ContractIds.player(fields[3]);
                }
                replica = new RoomMatchReplica(roomId);
                stage = Stage.LOBBY;
                if (joiningLobby != null) { acceptLobby(joiningLobby); joiningLobby = null; }
                begin(Action.SYNC_REQUEST, "", "|" + roomId);
            }
            case LEAVE_ROOM -> {
                clearRoom();
                stage = Stage.ROOMS;
                refreshRooms();
            }
            case SET_READY, SYNC_REQUEST -> message = "대기실 상태가 갱신되었습니다.";
        }
        changed();
    }

    private void acceptLobby(LobbySnapshot incoming) {
        if (!incoming.roomId().equals(roomId) || incoming.members().stream()
                .noneMatch(member -> member.playerId().equals(selfPlayerId))) { throw invalid(); }
        lobby = incoming;
    }

    private void clearRoom() {
        roomId = null; roomName = null; selfPlayerId = null;
        lobby = null; joiningLobby = null; game = null; replica = null;
        inputRequests.clear();
    }

    private void maintain() {
        long now = System.nanoTime();
        if (pending != null && now - pending.started() > 10_000_000_000L) {
            error = true;
            disconnect("서버 응답이 늦어 연결을 종료했습니다. 다시 연결하세요.");
        } else if (client != null) {
            if (now - lastPing >= 5_000_000_000L) {
                lastPing = now;
                if (!client.send("PING")) { disconnect("서버 연결이 종료되었습니다. 다시 연결하세요."); return; }
            }
        }
    }

    private void fail(String value) { error = true; message = value; changed(); }
    private void changed() { listener.accept(view()); }
    private static String encode(String text) { return RoomCodec.base64(text.getBytes(StandardCharsets.UTF_8)); }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Unexpected room response"); }
    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("EDT required"); }
    }

    private static String reason(String code) {
        return switch (code) {
            case "ACCOUNT_EXISTS" -> "이미 사용 중인 아이디입니다. 다른 아이디를 사용하거나 로그인하세요.";
            case "INVALID_CREDENTIALS" -> "아이디 또는 비밀번호가 올바르지 않습니다.";
            case "ALREADY_LOGGED_IN" -> "이미 로그인한 계정입니다. 다른 창의 연결을 종료한 뒤 다시 시도하세요.";
            case "RATE_LIMITED" -> "요청이 너무 많습니다. 잠시 후 다시 시도하세요.";
            case "ROOM_FULL" -> "방이 가득 찼습니다. 다른 방을 선택하세요.";
            case "ROOM_PLAYING" -> "이미 경기가 진행 중인 방입니다. 다른 방을 선택하세요.";
            case "NO_SUCH_ROOM" -> "방이 없어졌습니다. 목록을 새로고침하세요.";
            case "ROOM_LIMIT" -> "사용 가능한 방이 부족합니다. 다른 방을 선택하거나 잠시 후 다시 시도하세요.";
            case "BAD_FORMAT", "BAD_ARGUMENT" -> "입력 형식이 올바르지 않습니다. 입력 내용을 확인하세요.";
            case "NOT_AUTHENTICATED" -> "로그인이 필요합니다. 서버에 다시 연결하세요.";
            case "NOT_MEMBER", "ALREADY_IN_ROOM" -> "방 상태가 변경되었습니다. 서버에 다시 연결하세요.";
            default -> "요청을 처리하지 못했습니다. 다시 시도하거나 서버에 재연결하세요. (" + code + ")";
        };
    }

    private record Notice(String frame, String closed, boolean connected) { }

    /** 네트워크 폭주와 재접속 전의 늦은 콜백이 Swing 상태를 덮어쓰지 못하게 한다. */
    private final class ConnectionEvents {
        private final int version;
        private final ArrayBlockingQueue<Notice> queue = new ArrayBlockingQueue<>(256);
        private final AtomicBoolean scheduled = new AtomicBoolean();
        private final AtomicBoolean overflow = new AtomicBoolean();
        private GameClient source;

        private ConnectionEvents(int version) { this.version = version; }
        private void frame(String frame) { post(new Notice(frame, null, false)); }
        private void closed(String reason) { post(new Notice(null, reason == null ? "서버 연결 종료" : reason, false)); }
        private void post(Notice notice) {
            if (!queue.offer(notice)) {
                if (overflow.compareAndSet(false, true)) {
                    source.stopRunning("수신 대기열 초과");
                    SwingUtilities.invokeLater(() -> {
                        if (version == generation && client == source) {
                            error = true;
                            disconnect("수신량이 많아 연결을 종료했습니다. 다시 연결하세요.");
                        }
                    });
                }
            } else { schedule(); }
        }
        private void schedule() {
            if (scheduled.compareAndSet(false, true)) { SwingUtilities.invokeLater(this::drain); }
        }
        private void drain() {
            try {
                for (int i = 0; i < 64; i++) {
                    Notice notice = queue.poll();
                    if (notice == null) { break; }
                    if (version != generation || client != source) { continue; }
                    try {
                        if (notice.frame() != null) { receive(notice.frame()); }
                        else if (notice.connected()) {
                            if (!welcomed) { throw invalid(); }
                            stage = Stage.AUTH;
                            message = "로그인하거나 새 계정을 만드세요.";
                            lastPing = System.nanoTime();
                            maintenance.start();
                            changed();
                        } else {
                            error = true;
                            String reason = stage == Stage.CONNECTING
                                    ? "서버 연결에 실패했습니다. 주소·포트·서버 지문과 서버 실행 상태를 확인하세요."
                                    : "서버 연결이 종료되었습니다. 다시 연결하세요.";
                            disconnect(reason);
                        }
                    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                        error = true;
                        disconnect("서버 응답 또는 경기 기록 검증에 실패했습니다. 다시 연결하세요.");
                    }
                }
            } finally {
                scheduled.set(false);
                if (!queue.isEmpty()) { schedule(); }
            }
        }
    }
}
