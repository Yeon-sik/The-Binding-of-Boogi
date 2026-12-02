import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** 연결·요청·방 상태. 공개 메서드와 상태 변경은 EDT에서만 실행한다. */
final class RoomClientSession {
    private static final long PING_INTERVAL_NANOS = 5_000_000_000L;

    enum Stage { DISCONNECTED, CONNECTING, AUTH, ROOMS, LOBBY }
    private enum Action { SIGNUP, LOGIN, LIST_ROOMS, CREATE_ROOM, JOIN_ROOM, LEAVE_ROOM, SET_READY, SYNC_REQUEST, SYNC_ITEMS,
        SUBSCRIBE_CHAT, SHOP_VIEW, WARDROBE, WARDROBE_V2, WARDROBE_V3, SET_COSTUME, SET_STYLE, ACHIEVEMENTS, ACHIEVEMENTS_V2 }
    private record Pending(long id, Action action, String argument, long started) { }
    record View(Stage stage, boolean busy, boolean error, String message, String username,
            List<RoomCodec.RoomInfo> rooms, String roomId, String roomName, String selfPlayerId,
            LobbySnapshot lobby, VerifiedSnapshot game, boolean chatEnabled, MatchStore.Wardrobe costumes,
            boolean wardrobe, RoomCodec.WardrobeFormat wardrobeFormat, Map<String, PlayerOutfit> outfits,
            MatchStore.Achievements achievements, boolean teamStats, long matchGold, long pingMillis) {
        boolean styles() { return wardrobeFormat != RoomCodec.WardrobeFormat.LEGACY; }
    }

    private final Consumer<View> listener;
    private final BiConsumer<String, String> chatListener;
    private final Timer maintenance = new Timer(1000, event -> maintain());
    private final Set<Long> gameRequests = new LinkedHashSet<>();
    private GameClient client;
    private int generation;
    private long requestId;
    private long lastPing;
    private long pingMillis = -1;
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
    private boolean chatEnabled;
    private MatchStore.Wardrobe costumes;
    private MatchStore.Achievements achievements;
    private boolean teamStats;
    private long matchGold;
    private boolean wardrobe;
    private RoomCodec.WardrobeFormat wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
    private Map<String, PlayerOutfit> outfits = Map.of();

    private final String version;

    RoomClientSession(String version, Consumer<View> listener, BiConsumer<String, String> chatListener) {
        this.version = version;
        this.listener = listener;
        this.chatListener = chatListener;
    }

    View view() {
        requireEdt();
        return new View(stage, stage == Stage.CONNECTING || pending != null, error, message, username,
                rooms, roomId, roomName, selfPlayerId, lobby, game, chatEnabled, costumes, wardrobe, wardrobeFormat,
                outfits, achievements, teamStats, matchGold, pingMillis);
    }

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
        pingMillis = -1;
        username = "";
        costumes = null;
        achievements = null;
        teamStats = false;
        wardrobe = false;
        wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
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

    void changeCostume(MatchStore.Item item) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null || !wardrobe || costumes == null) { return; }
        boolean owned = costumes.owns(item);
        if (!wardrobeFormat.supports(item) || !owned && !item.unlocked(achievements)) { return; }
        MatchStore.Change change = costumes.wears(item) ? MatchStore.Change.REMOVE
                : !owned && item.goal != null ? MatchStore.Change.BUY : MatchStore.Change.EQUIP;
        begin(Action.SET_COSTUME, item.name(), "|" + RoomCodec.costumeCode(item) + "|" + change);
    }

    void selectStyle(PlayerOutfit.Body body) {
        requireEdt();
        if (body == null || stage != Stage.ROOMS || pending != null || costumes == null
                || body.equals(costumes.equipped().body())
                || body.shell() == PlayerOutfit.Shell.BLACK && wardrobeFormat != RoomCodec.WardrobeFormat.SHELLS) { return; }
        if (wardrobeFormat != RoomCodec.WardrobeFormat.LEGACY) {
            begin(Action.SET_STYLE, "", "|" + body.hoodie().name() + "|" + RoomCodec.shellCode(body.shell()));
        }
        else if (body.hoodie() != PlayerOutfit.Hoodie.YELLOW) { changeCostume(MatchStore.Item.HOODIE); }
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
        String teammate = "";
        if (wardrobe && !ready) {
            var partner = lobby.members().stream().map(LobbySnapshot.Member::playerId)
                    .filter(id -> !id.equals(selfPlayerId) && outfits.containsKey(id)).findFirst();
            if (partner.isEmpty()) { return; }
            teammate = "|" + partner.get();
        }
        begin(Action.SET_READY, "", "|" + roomId + "|" + (ready ? "0" : "1") + teammate);
    }

    boolean sendInput(GameInput input) {
        requireEdt();
        if (client == null || stage != Stage.LOBBY || game == null || pending != null
                || game.game().phase() != GameSnapshot.Phase.RUNNING
                || input instanceof GameInput.BuyHeal && achievements == null) { return false; }
        long id = ++requestId;
        return sendGameRequest(id, RoomCodec.input(id, game, input));
    }

    boolean sendChat(String text) {
        requireEdt();
        if (client == null || !chatEnabled || pending != null) { return false; }
        long id = ++requestId;
        String frame;
        try {
            frame = RoomCodec.chatFrame(Long.toString(id), roomId, text);
        } catch (IllegalArgumentException e) {
            fail("채팅은 제어 문자 없이 " + GameProtocol.MAX_CHAT_CHARS + "자까지 입력하세요.");
            return false;
        }
        if (!sendGameRequest(id, frame)) { return false; }
        if (error) { error = false; changed(); }
        return true;
    }

    private boolean sendGameRequest(long id, String frame) {
        if (!client.send(frame)) { return false; }
        gameRequests.add(id);
        if (gameRequests.size() > 256) { gameRequests.remove(gameRequests.iterator().next()); }
        return true;
    }

    private void begin(Action action, String argument, String suffix) {
        pending = new Pending(++requestId, action, argument, System.nanoTime());
        error = false;
        message = switch (action) {
            case SIGNUP -> "회원가입 처리 중입니다…";
            case LOGIN -> "로그인 중입니다…";
            case ACHIEVEMENTS, ACHIEVEMENTS_V2 -> "계정 업적을 불러오는 중입니다…";
            case WARDROBE_V3, WARDROBE_V2, WARDROBE, SHOP_VIEW -> "코스튬 착용 정보를 확인하는 중입니다…";
            case SET_COSTUME, SET_STYLE -> "착용 정보를 갱신하는 중입니다…";
            case LIST_ROOMS -> "방 목록을 불러오는 중입니다…";
            case CREATE_ROOM -> "방을 만드는 중입니다…";
            case JOIN_ROOM -> "방에 입장하는 중입니다…";
            case LEAVE_ROOM -> "방에서 나가는 중입니다…";
            case SET_READY -> "준비 상태를 변경하는 중입니다…";
            case SYNC_REQUEST, SYNC_ITEMS -> "대기실 상태를 확인하는 중입니다…";
            case SUBSCRIBE_CHAT -> "채팅을 연결하는 중입니다…";
        };
        if (!client.send(action + "|" + pending.id() + suffix)) {
            error = true;
            disconnect("요청을 보낼 수 없습니다. 서버에 다시 연결하세요.");
            return;
        }
        changed();
    }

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
            case "MATCH_GOLD" -> {
                RoomCodec.requireLength(fields, 3);
                if (!fields[1].equals(roomId) || achievements == null) { throw invalid(); }
                long balance = Long.parseLong(fields[2]);
                if (balance < 0) { throw invalid(); }
                if (matchGold != balance) { matchGold = balance; changed(); }
            }
            case "COSTUMES" -> {
                RoomCodec.requireLength(fields, 3);
                if (!fields[1].equals(roomId)) { throw invalid(); }
                Map<String, PlayerOutfit> roster = new HashMap<>();
                if (!fields[2].isEmpty()) {
                    for (String player : fields[2].split(",", -1)) {
                        roster.put(ContractIds.player(player), new PlayerOutfit(true, false));
                    }
                }
                outfits = Map.copyOf(roster);
                changed();
            }
            case "OUTFITS" -> {
                RoomCodec.requireLength(fields, 3);
                if (!wardrobe || !fields[1].equals(roomId)) { throw invalid(); }
                Map<String, PlayerOutfit> roster = new HashMap<>();
                for (String entry : fields[2].split(",", -1)) {
                    String[] pair = entry.split(":", -1);
                    RoomCodec.requireLength(pair, 2);
                      if (roster.put(ContractIds.player(pair[0]), RoomCodec.outfit(pair[1], wardrobeFormat)) != null) { throw invalid(); }
                }
                if (!roster.containsKey(selfPlayerId) || roster.size() > 2) { throw invalid(); }
                outfits = Map.copyOf(roster);
                changed();
            }
            case "ROOM_CHAT" -> {
                RoomCodec.requireLength(fields, 4);
                if (!chatEnabled || !fields[2].equals(roomId)) { throw invalid(); }
                chatListener.accept(ContractIds.player(fields[1]), RoomCodec.decodeChat(fields[3]));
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
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.SYNC_ITEMS) {
            begin(Action.SYNC_REQUEST, "", "|" + roomId);
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.ACHIEVEMENTS_V2) {
            begin(Action.ACHIEVEMENTS, pending.argument(), "");
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.ACHIEVEMENTS) {
            finishAchievements(pending.argument());
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.WARDROBE_V3
                && pending.argument().equals("login")) {
            begin(Action.WARDROBE_V2, "login", "");
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.WARDROBE_V2
                && pending.argument().equals("login")) {
            begin(Action.WARDROBE, "login", "");
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.WARDROBE
                && pending.argument().equals("login")) {
            begin(Action.SHOP_VIEW, "login", "");
            return;
        }
        // Earlier room servers return BAD_FORMAT with request ID zero for the optional shop probe.
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.SHOP_VIEW
                && pending.argument().equals("login")) {
            pending = null;
            refreshRooms();
            return;
        }
        if (pending == null || id != pending.id()) {
            if (gameRequests.remove(id) && !fields[2].equals("OK")) { fail(reason(fields[2])); return; }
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
                begin(Action.ACHIEVEMENTS_V2, "login", "");
            }
            case ACHIEVEMENTS, ACHIEVEMENTS_V2 -> {
                teamStats = completed.action() == Action.ACHIEVEMENTS_V2;
                String[] values = fields[3].split(",", -1);
                RoomCodec.requireLength(values, teamStats ? 5 : 3);
                achievements = new MatchStore.Achievements(Long.parseLong(values[0]), Long.parseLong(values[1]),
                        Long.parseLong(values[2]), teamStats ? Long.parseLong(values[3]) : 0,
                        teamStats ? Long.parseLong(values[4]) : 0);
                finishAchievements(completed.argument());
            }
            case WARDROBE_V3, WARDROBE_V2, WARDROBE, SET_COSTUME, SET_STYLE -> {
                if (completed.action() == Action.WARDROBE_V3) { wardrobeFormat = RoomCodec.WardrobeFormat.SHELLS; }
                if (completed.action() == Action.WARDROBE_V2) { wardrobeFormat = RoomCodec.WardrobeFormat.STYLES; }
                costumes = RoomCodec.wardrobe(fields[3], wardrobeFormat);
                wardrobe = true;
                switch (completed.action()) {
                    case SET_COSTUME -> {
                        if (!costumes.owns(MatchStore.Item.valueOf(completed.argument()))) {
                            fail("코스튬 해금 조건을 달성해야 합니다.");
                        } else { message = ""; }
                    }
                    case SET_STYLE -> message = "";
                    default -> refreshRooms();
                }
            }
            case SHOP_VIEW -> {
                String[] values = fields[3].split(",", -1);
                RoomCodec.requireLength(values, 2);
                if (!values[1].equals("0") && !values[1].equals("1")) { throw invalid(); }
                costumes = new MatchStore.Wardrobe(values[1].equals("1"));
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
                begin(RoomCodec.DUNGEON_VERSION.equals(version) ? Action.SYNC_ITEMS : Action.SYNC_REQUEST, "", "|" + roomId);
            }
            case LEAVE_ROOM -> {
                clearRoom();
                stage = Stage.ROOMS;
                begin(teamStats ? Action.ACHIEVEMENTS_V2 : Action.ACHIEVEMENTS, "", "");
            }
            case SYNC_REQUEST, SYNC_ITEMS -> {
                if (RoomCodec.CHAT_CAPABILITY.equals(fields[3])) { begin(Action.SUBSCRIBE_CHAT, "", "|" + roomId); }
                else { message = "대기실 상태가 갱신되었습니다."; }
            }
            case SUBSCRIBE_CHAT -> { chatEnabled = true; message = "대기실 상태가 갱신되었습니다."; }
            case SET_READY -> message = "대기실 상태가 갱신되었습니다.";
        }
        changed();
    }

    private void finishAchievements(String source) {
        pending = null;
        if (source.equals("login")) { begin(Action.WARDROBE_V3, "login", ""); }
        else if (costumes == null) { refreshRooms(); }
        else {
            var readWardrobe = switch (wardrobeFormat) {
                case SHELLS -> Action.WARDROBE_V3;
                case STYLES -> Action.WARDROBE_V2;
                case LEGACY -> wardrobe ? Action.WARDROBE : Action.SHOP_VIEW;
            };
            begin(readWardrobe, "", "");
        }
    }

    private void acceptLobby(LobbySnapshot incoming) {
        if (!incoming.roomId().equals(roomId) || incoming.members().stream()
                .noneMatch(member -> member.playerId().equals(selfPlayerId))) { throw invalid(); }
        lobby = incoming;
    }

    private void clearRoom() {
        roomId = null; roomName = null; selfPlayerId = null;
        lobby = null; joiningLobby = null; game = null; replica = null;
        chatEnabled = false;
        outfits = Map.of();
        matchGold = 0;
        gameRequests.clear();
    }

    private void maintain() {
        long now = System.nanoTime();
        if (pending != null && now - pending.started() > 10_000_000_000L) {
            error = true;
            disconnect("서버 응답이 늦어 연결을 종료했습니다. 다시 연결하세요.");
            return;
        }
        if (client == null) { return; }
        if (now - lastPing >= PING_INTERVAL_NANOS) {
            lastPing = now;
            if (!client.send("PING")) { disconnect("서버 연결이 종료되었습니다. 다시 연결하세요."); return; }
        }
        long measured = client.pingMillis();
        if (pingMillis != measured) {
            pingMillis = measured;
            changed();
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
            case "ROSTER_CHANGED" -> "팀원이 바뀌었습니다. 외형을 확인한 뒤 다시 준비하세요.";
            case "ACCOUNT_EXISTS" -> "이미 사용 중인 아이디입니다. 다른 아이디를 사용하거나 로그인하세요.";
            case "INVALID_CREDENTIALS" -> "아이디 또는 비밀번호가 올바르지 않습니다.";
            case "ALREADY_LOGGED_IN" -> "이미 로그인한 계정입니다. 다른 창의 연결을 종료한 뒤 다시 시도하세요.";
            case "RATE_LIMITED" -> "요청이 너무 많습니다. 잠시 후 다시 시도하세요.";
            case "CHAT_UNAVAILABLE" -> "채팅이 연결되지 않았습니다.";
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
                            lastPing = System.nanoTime() - PING_INTERVAL_NANOS;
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
