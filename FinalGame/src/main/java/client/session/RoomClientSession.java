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
    /** 서버 유예(45초)보다 조금 짧게 시도한다. 서버가 끊김을 늦게 감지해도 티켓으로 이전 연결을 정리한다. */
    private static final long RECONNECT_WINDOW_NANOS = 40_000_000_000L;
    private static final long RECONNECT_RETRY_NANOS = 2_000_000_000L;

    enum Stage { DISCONNECTED, CONNECTING, AUTH, NICKNAME, ROOMS, LOBBY }
    private enum Action { SIGNUP, LOGIN, SET_HONORS, CODEX_V3, PROFILE_V2, PROFILE, RENAME, LIST_ROOMS, CREATE_ROOM, JOIN_ROOM, LEAVE_ROOM, SET_READY, SYNC_REQUEST, SYNC_ITEMS,
        SUBSCRIBE_CHAT, SHOP_VIEW, WARDROBE, WARDROBE_V2, WARDROBE_V3, SET_COSTUME, SET_STYLE, ACHIEVEMENTS, ACHIEVEMENTS_V2,
        RESUME, RECONNECT, SPECTATE, SUBSCRIBE_TEAM }
    private record Pending(long id, Action action, String argument, long started) { }
    record View(Stage stage, boolean busy, boolean error, String message, String username,
            List<RoomCodec.RoomInfo> rooms, String roomId, String roomName, String selfPlayerId,
            LobbySnapshot lobby, VerifiedSnapshot game, boolean chatEnabled, MatchStore.Wardrobe costumes,
            boolean wardrobe, RoomCodec.WardrobeFormat wardrobeFormat, Map<String, PlayerOutfit> outfits,
            MatchStore.Achievements achievements, boolean teamStats, long matchGold, long pingMillis,
            boolean spectator, String spectatorId, boolean teamSupported, boolean teamEvents,
            int reconnectSeconds, Presence presence, AccountProfile profile, Map<String, String> names) {
        // 서버와 협상한 옷장 형식이 세부 외형을 지원하는지 확인한다.
        boolean styles() { return wardrobeFormat != RoomCodec.WardrobeFormat.LEGACY; }
        // 재접속 대기 시간이 남았는지 확인한다.
        boolean reconnecting() { return reconnectSeconds > 0; }
    }

    /** 연결이 끊겨 자리를 유예 중인 참가자와 수신 시점의 남은 초. version은 새 PRESENCE를 받을 때마다 바뀐다. */
    record Presence(long version, Map<String, Integer> seconds) {
        static final Presence NONE = new Presence(0, Map.of());
        // 재접속 남은 시간 목록을 읽기 전용으로 보관한다.
        Presence { seconds = Map.copyOf(seconds); }
    }

    private final Consumer<View> listener;
    private final BiConsumer<String, String> chatListener;
    private Consumer<List<GameScreen.Member>> membersListener = ignored -> { };
    private BiConsumer<String, String> whisperListener = (caption, text) -> { };

    private final Consumer<TeamSignal> signalListener;
    private final Set<Long> abandoned = new LinkedHashSet<>();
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
    private AccountProfile profile;
    private Map<String, String> nicknames = Map.of();
    private Map<String, String> names = Map.of();
    private Map<String, String> chatNames = Map.of();
    private boolean channels;
    private boolean taggedReady;
    private Map<String, String> seatTags = Map.of();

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
    private Honors honors = Honors.NONE;
    private Map<String,Honors> roomHonors = Map.of();
    // 현재 장착한 표식과 칭호를 반환한다.
    Honors honors() { return honors; }
    // 해금 조건이 맞으면 서버에 표식과 칭호 장착을 요청한다.
    void equipHonors(Honors value) {
        if (stage != Stage.ROOMS || pending != null || book == null || !value.unlocked(book, achievements)) { return; }
        begin(Action.SET_HONORS, "", "|" + value.encode());
    }

    private Codex book;
    // 현재 받은 계정 도감 기록을 반환한다.
    Codex book() { return book; }
    private MatchStore.Achievements achievements;
    private boolean teamStats;
    private long matchGold;
    private boolean wardrobe;
    private RoomCodec.WardrobeFormat wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
    private Map<String, PlayerOutfit> outfits = Map.of();
    private String host;
    private int port;
    private String fingerprint;
    /** 서버가 RESUME으로 발급한 재접속 티켓. 연결이 바뀔 때마다 새로 받는다. */
    private String ticket;
    private boolean teamSupported;
    private boolean teamEvents;
    private boolean spectator;
    private String spectatorId;
    private boolean resumed;
    /** 방에서 나온 이유. 다음 방 목록 응답과 함께 한 번 보여 준다. */
    private String roomsNotice;
    private boolean reconnecting;
    private long reconnectUntil;
    private long nextReconnect;
    private Presence presence = Presence.NONE;

    private final String version;

    // 표시와 채팅 콜백으로 방 클라이언트 세션을 만든다.
    RoomClientSession(String version, Consumer<View> listener, BiConsumer<String, String> chatListener) {
        this(version, listener, chatListener, signal -> { });
    }

    // 방 세션의 화면, 채팅, 팀 신호 콜백을 등록한다.
    RoomClientSession(String version, Consumer<View> listener, BiConsumer<String, String> chatListener,
            Consumer<TeamSignal> signalListener) {
        this.version = version;
        this.listener = listener;
        this.chatListener = chatListener;
        this.signalListener = signalListener;
    }

    // 방 명단을 받을 콜백을 등록한다.
    void onMembers(Consumer<List<GameScreen.Member>> listener) { membersListener = listener; }
    // 귓속말을 받을 콜백을 등록한다.
    void onWhisper(BiConsumer<String, String> listener) { whisperListener = listener; }

    // 자리 번호에 해당하는 닉네임을 반환한다.
    String nickname(String seat) { return nicknames.getOrDefault(seat, "참가자"); }
    // 자리 번호에 해당하는 고유 계정 태그를 반환한다.
    String tag(String seat) { return seatTags.getOrDefault(seat, ""); }
    // 자리 번호에 해당하는 장착 칭호 이름을 반환한다.
    String title(String seat) {
        var title = roomHonors.getOrDefault(seat, Honors.NONE).title();
        return title == Honors.Title.NONE ? "" : title.label;
    }
    // 자리 번호에 해당하는 채팅 표시 이름을 반환한다.
    String chatName(String seat) { return chatNames.getOrDefault(seat, "참가자"); }

    // 화면에 전달할 현재 접속, 계정, 방 상태를 만든다.
    View view() {
        requireEdt();
        int reconnectSeconds = reconnecting
                ? (int) Math.max(1, Math.ceil((reconnectUntil - System.nanoTime()) / 1_000_000_000.0)) : 0;
        return new View(stage, stage == Stage.CONNECTING || pending != null || reconnecting, error, message, username,
                rooms, roomId, roomName, selfPlayerId, lobby, game, chatEnabled, costumes, wardrobe, wardrobeFormat,
                outfits, achievements, teamStats, matchGold, pingMillis, spectator, spectatorId, teamSupported,
                teamEvents, reconnectSeconds, presence, profile, names);
    }

    // 서버 주소와 포트를 확인하고 새 연결을 시작한다.
    void connect(String host, int port, String fingerprint) {
        requireEdt();
        if (stage != Stage.DISCONNECTED) { return; }
        if (host.isBlank() || port < 1 || port > 65535) { fail("서버 주소와 1~65535 사이의 포트를 입력하세요."); return; }
        if (!fingerprint.matches("[0-9a-fA-F]{64}")) {
            fail("서버 지문 설정이 필요합니다. 실행 시 ServerFingerprint를 지정하세요."); return;
        }
        this.host = host.strip();
        this.port = port;
        this.fingerprint = fingerprint;
        stage = Stage.CONNECTING;
        message = "서버에 안전하게 연결하는 중입니다…";
        error = false;
        open();
        changed();
    }

    // 연결 시도에 사용할 클라이언트와 이벤트 처리를 생성한다.
    private void open() {
        ConnectionEvents events = new ConnectionEvents(++generation);
        client = new GameClient(host, port, fingerprint, version, events::frame, events::closed);
        events.source = client;
        welcomed = false;
        Thread.ofVirtual().name("RoomClientConnect").start(() -> {
            try { events.source.connect(); events.post(new Notice(null, null, true)); }
            catch (IOException e) { events.closed(e.getMessage()); }
        });
    }

    // 사용자 요청으로 서버 연결을 끊는다.
    void disconnect() {
        requireEdt();
        error = false;
        disconnect("연결을 종료했습니다.");
    }

    // 연결을 닫고 접속 상태를 초기화한다.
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
        reconnecting = false;
        abandoned.clear();
        signOut();
        message = reason == null ? "서버 연결이 종료되었습니다. 다시 연결하세요." : reason;
        changed();
    }

    /** 계정에 묶인 상태를 비운다. 연결은 유지할 수도 있다. */
    private void signOut() {
        username = "";
        honors = Honors.NONE;
        profile = null;
        channels = false;
        costumes = null;
        book = null;
        achievements = null;
        teamStats = false;
        wardrobe = false;
        wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
        rooms = List.of();
        ticket = null;
        teamSupported = false;
        clearRoom();
    }

    // 아이디와 비밀번호를 검증하고 가입 또는 로그인 요청을 보낸다.
    void authenticate(boolean signup, String account, String password) {
        requireEdt();
        if (stage != Stage.AUTH || pending != null) { return; }
        if (!account.matches("[A-Za-z0-9_]{3,24}") || password.length() < 8 || password.length() > 128) {
            fail("아이디는 영문·숫자·밑줄 3~24자, 비밀번호는 8~128자로 입력하세요."); return;
        }
        begin(signup ? Action.SIGNUP : Action.LOGIN, account,
                "|" + encode(account) + "|" + encode(password));
    }

    // 선택한 외형 아이템의 장착 상태 변경을 요청한다.
    void changeCostume(MatchStore.Item item) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null || !wardrobe || costumes == null) { return; }
        boolean owned = costumes.owns(item);
        if (!wardrobeFormat.supports(item) || !owned && !item.unlocked(achievements)) { return; }
        MatchStore.Change change = costumes.wears(item) ? MatchStore.Change.REMOVE
                : !owned && item.goal != null ? MatchStore.Change.BUY : MatchStore.Change.EQUIP;
        begin(Action.SET_COSTUME, item.name(), "|" + RoomCodec.costumeCode(item) + "|" + change);
    }

    // 선택한 후드와 등껍질을 서버에 저장하도록 요청한다.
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

    // 방 선택 화면에서 최신 방 목록을 요청한다.
    void refreshRooms() {
        requireEdt();
        if (stage == Stage.ROOMS && pending == null) { begin(Action.LIST_ROOMS, "", ""); }
    }

    // 방 이름을 검사하고 서버에 방 생성을 요청한다.
    void createRoom(String name) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null) { return; }
        try { RoomCodec.roomName(name.strip()); }
        catch (IllegalArgumentException e) { fail("방 이름은 공백만 사용할 수 없으며 32자 이내로 입력하세요."); return; }
        begin(Action.CREATE_ROOM, name.strip(), "|" + encode(name.strip()));
    }

    // 입장 가능한 방인지 확인하고 입장을 요청한다.
    void joinRoom(RoomCodec.RoomInfo room) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null) { return; }
        if (room.members() >= 2 || room.phase() == LobbySnapshot.Phase.PLAYING) {
            fail("지금 입장할 수 없는 방입니다. 목록을 새로고침하세요."); return;
        }
        roomName = room.name();
        begin(Action.JOIN_ROOM, room.roomId(), "|" + room.roomId());
    }

    /** 경기 상태만 받아 보는 관전. 참가자와 준비·입력에는 포함되지 않는다. */
    void spectateRoom(RoomCodec.RoomInfo room) {
        requireEdt();
        if (stage != Stage.ROOMS || pending != null || !teamSupported) { return; }
        if (room.members() == 0) { fail("관전할 참가자가 없는 방입니다. 다른 방을 선택하세요."); return; }
        roomName = room.name();
        begin(Action.SPECTATE, room.roomId(), "|" + room.roomId());
    }

    // 대기실에서 나가거나 진행 중 재접속을 취소한다.
    void leaveRoom() {
        requireEdt();
        if (reconnecting) {
            error = false;
            disconnect("재접속을 취소했습니다. 유예 시간 안에 다시 로그인하면 경기로 돌아갑니다.");
            return;
        }
        if (stage == Stage.LOBBY && pending == null) { begin(Action.LEAVE_ROOM, "", "|" + roomId); }
    }

    // 대기실에서 자신의 준비 상태를 반대로 바꾸도록 요청한다.
    void toggleReady() {
        requireEdt();
        if (stage != Stage.LOBBY || pending != null || spectator || lobby == null
                || lobby.phase() != LobbySnapshot.Phase.WAITING) { return; }
        boolean ready = lobby.members().stream().filter(member -> member.playerId().equals(selfPlayerId))
                .findFirst().orElseThrow().ready();
        String teammate = "";
        if (wardrobe && !ready) {
            var partner = lobby.members().stream().map(LobbySnapshot.Member::playerId)
                    .filter(id -> !id.equals(selfPlayerId) && outfits.containsKey(id)).findFirst();
            if (partner.isEmpty()) { return; }
            String target = taggedReady ? seatTags.get(partner.get()) : partner.get();
            if (target == null) { fail(reason("ROSTER_CHANGED")); return; }
            teammate = "|" + target;
        }
        begin(Action.SET_READY, "", "|" + roomId + "|" + (ready ? "0" : "1") + teammate);
    }

    // 입력 가능한 경기 상태인지 확인하고 조작을 서버에 보낸다.
    boolean sendInput(GameInput input) {
        requireEdt();
        if (client == null || reconnecting || spectator || stage != Stage.LOBBY || game == null || pending != null
                || game.game().phase() != GameSnapshot.Phase.RUNNING
                || input instanceof GameInput.BuyHeal && achievements == null) { return false; }
        long id = ++requestId;
        return sendGameRequest(id, RoomCodec.input(id, game, input));
    }

    /** 위치와 대상은 서버가 정하므로 종류만 보낸다. 쓰러진 뒤에도 팀원에게 도움을 요청할 수 있다. */
    boolean sendSignal(TeamSignal.Kind kind) {
        requireEdt();
        if (client == null || reconnecting || spectator || !teamEvents || stage != Stage.LOBBY || game == null
                || pending != null || game.game().phase() != GameSnapshot.Phase.RUNNING) { return false; }
        long id = ++requestId;
        if (!sendGameRequest(id, "SIGNAL|" + id + "|" + roomId + "|" + kind.name())) { return false; }
        if (error) { error = false; changed(); }
        return true;
    }

    // 닉네임을 검사한 뒤 서버에 변경을 요청한다.
    void rename(String value) {
        requireEdt();
        if (profile == null || pending != null || stage != Stage.NICKNAME && stage != Stage.ROOMS) { return; }
        try {
            begin(Action.RENAME, "", "|" + RoomCodec.encoded(AccountProfile.checkedName(value)));
        } catch (IllegalArgumentException e) { fail(reason("INVALID_NICKNAME")); }
    }

    // 채팅 입력을 일반 메시지, 명단 요청 또는 귓속말로 보내고 성공 여부를 반환한다.
    boolean sendChat(String text) {
        requireEdt();
        if (client == null || reconnecting || !chatEnabled || pending != null) { return false; }
        long id = ++requestId;
        String frame;
        try {
            String messageText = text.strip();
            boolean list = messageText.equalsIgnoreCase("list") || messageText.equalsIgnoreCase("/list");
            if (list || messageText.startsWith("/")) {
                if (!channels) { fail("이 서버는 명단과 귓속말을 지원하지 않습니다."); return false; }
                if (list) { frame = "MEMBERS|" + id + "|" + roomId; }
                else {
                    String[] parts = messageText.split("\\s+", 3);
                    if (parts.length != 3 || !(parts[0].equalsIgnoreCase("/w") || parts[0].equals("/귓"))) {
                        fail("명단은 /list, 귓속말은 /w #태그 내용 으로 입력하세요.");
                        return false;
                    }
                    try {
                        String target = RoomCodec.whisperTarget(parts[1]);
                        // 전송 도중 자리가 교체되어도 요청 시점의 계정에만 전달한다.
                        if (!target.startsWith("#")) { target = seatTags.get(target); }
                        if (target == null) { fail(reason("NO_RECIPIENT")); return false; }
                        frame = RoomCodec.whisper(id, roomId, target, parts[2]);
                    }
                    catch (IllegalArgumentException e) {
                        fail("명단에서 태그나 자리 번호를 확인하고 /w #태그 내용 으로 입력하세요.");
                        return false;
                    }
                }
            } else { frame = RoomCodec.chatFrame(Long.toString(id), roomId, text); }
        } catch (IllegalArgumentException e) {
            fail("채팅은 제어 문자 없이 " + GameProtocol.MAX_CHAT_CHARS + "자까지 입력하세요.");
            return false;
        }
        if (!sendGameRequest(id, frame)) { return false; }
        if (error) { error = false; changed(); }
        return true;
    }

    // 게임 요청을 보내고 응답을 식별할 요청 번호를 보관한다.
    private boolean sendGameRequest(long id, String frame) {
        if (!client.send(frame)) { return false; }
        gameRequests.add(id);
        if (gameRequests.size() > 256) { gameRequests.remove(gameRequests.iterator().next()); }
        return true;
    }

    // 한 건의 요청을 대기 상태로 기록하고 서버에 보낸다.
    private void begin(Action action, String argument, String suffix) {
        pending = new Pending(++requestId, action, argument, System.nanoTime());
        error = false;
        message = switch (action) {
            case SET_HONORS -> "장식을 저장하는 중…";
            case CODEX_V3 -> "도감을 불러오는 중…";
            case SIGNUP -> "회원가입 처리 중입니다…";
            case PROFILE_V2, PROFILE -> "닉네임 확인 중…";
            case RENAME -> "닉네임 저장 중…";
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
            case SUBSCRIBE_TEAM -> "팀 신호를 연결하는 중입니다…";
            case RESUME -> "진행 중인 경기를 확인하는 중입니다…";
            case RECONNECT -> "경기에 다시 연결하는 중입니다…";
            case SPECTATE -> "관전할 방에 들어가는 중입니다…";
        };
        if (!client.send(action + "|" + pending.id() + suffix)) {
            if (reconnecting) { dropAttempt(); return; }
            error = true;
            disconnect("요청을 보낼 수 없습니다. 서버에 다시 연결하세요.");
            return;
        }
        changed();
    }

    // 서버 프레임의 종류에 따라 세션 상태와 화면에 반영한다.
    private void receive(String frame) {
        String[] fields = RoomCodec.fields(frame);
        switch (fields[0]) {
            case "WELCOME" -> {
                RoomCodec.requireLength(fields, 3);
                if (welcomed || stage != Stage.CONNECTING && !reconnecting || !fields[1].equals(version)) { throw invalid(); }
                ContractIds.uuid(fields[2], "session ID");
                welcomed = true;
            }
            case "RESULT" -> result(fields);
            case "ROOMS" -> {
                RoomCodec.requireLength(fields, 2);
                // 첫 닉네임을 입력하는 동안 다른 방이 바뀔 수 있다. 입장 전 최신 목록을 다시 요청한다.
                if (stage == Stage.NICKNAME || pending != null && (pending.action() == Action.PROFILE || pending.action() == Action.PROFILE_V2)) { return; }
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
                roster.replaceAll((seat, outfit) -> outfit.withMark(roomHonors.getOrDefault(seat, Honors.NONE).mark()));
                outfits = Map.copyOf(roster);
                changed();
            }
            case "OUTFITS" -> {
                RoomCodec.requireLength(fields, 3);
                if (!wardrobe || roomId == null || !fields[1].equals(roomId)) { throw invalid(); }
                Map<String, PlayerOutfit> roster = new HashMap<>();
                for (String entry : fields[2].split(",", -1)) {
                    String[] pair = entry.split(":", -1);
                    RoomCodec.requireLength(pair, 2);
                      if (roster.put(ContractIds.player(pair[0]), RoomCodec.outfit(pair[1], wardrobeFormat)) != null) { throw invalid(); }
                }
                if (!spectator && !roster.containsKey(selfPlayerId) || roster.size() > 2) { throw invalid(); }
                roster.replaceAll((seat, outfit) -> outfit.withMark(roomHonors.getOrDefault(seat, Honors.NONE).mark()));
                outfits = Map.copyOf(roster);
                changed();
            }
            case "CODEX" -> {
                RoomCodec.requireLength(fields, 2);
                book = Codex.decode(fields[1]);
                changed();
            }
            case "HONORS" -> {
                RoomCodec.requireLength(fields, 3);
                if (!fields[1].equals(roomId)) { throw invalid(); }
                Map<String,Honors> styles = new HashMap<>();
                for (String row : fields[2].split(",")) {
                    String[] pair = row.split(":", -1);
                    RoomCodec.requireLength(pair, 2);
                    String seat = RoomCodec.chatSource(pair[0], true);
                    if (styles.put(seat, Honors.decode(pair[1])) != null) { throw invalid(); }
                }
                roomHonors = Map.copyOf(styles);
            }
            case "NAMES" -> {
                RoomCodec.requireLength(fields, 3);
                if (!fields[1].equals(roomId)) { throw invalid(); }
                Map<String, String> roster = new HashMap<>();
                Map<String, String> tags = new HashMap<>();
                for (String entry : fields[2].split(",", -1)) {
                    String[] pair = entry.split(":", 2);
                    RoomCodec.requireLength(pair, 2);
                    String seat = RoomCodec.chatSource(pair[0], true);
                    String name;
                    if (channels) {
                        AccountProfile member = RoomCodec.profile(pair[1]);
                        name = member.nickname();
                        tags.put(seat, member.tag());
                    } else { name = AccountProfile.checkedName(RoomCodec.text(pair[1])); }
                    if (name == null || roster.put(seat, name) != null) { throw invalid(); }
                }
                nicknames = Map.copyOf(roster);
                Map<String, String> labels = new HashMap<>(roster);
                labels.replaceAll((seat, name) -> java.util.Collections.frequency(roster.values(), name) > 1
                        ? name + tags.getOrDefault(seat, "") : name);
                labels.replaceAll((seat, label) -> roomHonors.getOrDefault(seat, Honors.NONE).display(label));
                roster.replaceAll((seat, label) -> roomHonors.getOrDefault(seat, Honors.NONE).display(label));
                seatTags = Map.copyOf(tags);
                chatNames = Map.copyOf(labels);
                names = Map.copyOf(roster);
                changed();
            }
            case "MEMBERS" -> {
                RoomCodec.requireLength(fields, 3);
                if (!chatEnabled || !fields[1].equals(roomId)) { throw invalid(); }
                var members = new java.util.ArrayList<GameScreen.Member>();
                for (String row : fields[2].split(",", -1)) {
                    String[] columns = row.split(":", -1);
                    RoomCodec.requireLength(columns, 4);
                    AccountProfile member = RoomCodec.profile(columns[1] + ":" + columns[2]);
                    long clears = Long.parseLong(columns[3]);
                    if (clears < 0 || member.nickname() == null) { throw invalid(); }
                    members.add(new GameScreen.Member(RoomCodec.chatSource(columns[0], true), member.nickname(), member.tag(), clears));
                }
                if (members.size() > 2 + RoomCodec.MAX_SPECTATORS) { throw invalid(); }
                membersListener.accept(List.copyOf(members));
            }
            case "PRIVATE" -> {
                RoomCodec.requireLength(fields, 5);
                if (!chatEnabled || !fields[1].equals(roomId)) { throw invalid(); }
                AccountProfile peer = RoomCodec.profile(fields[3]);
                String direction = switch (fields[2]) {
                    case "IN" -> "받음";
                    case "OUT" -> "보냄";
                    default -> throw invalid();
                };
                whisperListener.accept("[귓속말 " + direction + "] " + peer.nickname() + peer.tag(), RoomCodec.decodeChat(fields[4]));
            }
            case "ROOM_CHAT" -> {
                RoomCodec.requireLength(fields, 4);
                if (!chatEnabled || !fields[2].equals(roomId)) { throw invalid(); }
                chatListener.accept(RoomCodec.chatSource(fields[1], true), RoomCodec.decodeChat(fields[3]));
            }
            case "PRESENCE" -> {
                RoomCodec.requireLength(fields, 3);
                if (!teamEvents || !fields[1].equals(roomId)) { throw invalid(); }
                Map<String, Integer> away = new HashMap<>();
                for (RoomCodec.Away entry : RoomCodec.presence(frame)) { away.put(entry.playerId(), entry.seconds()); }
                presence = new Presence(presence.version() + 1, away);
                changed();
            }
            case "SIGNAL" -> {
                RoomCodec.requireLength(fields, 7);
                if (!teamEvents || !fields[1].equals(roomId)) { throw invalid(); }
                signalListener.accept(RoomCodec.signal(frame));
            }
            case "SPECTATE_END" -> {
                RoomCodec.requireLength(fields, 2);
                if (!spectator || !fields[1].equals(roomId)) { throw invalid(); }
                abandonPending();
                clearRoom();
                stage = Stage.ROOMS;
                roomsNotice = "참가자가 모두 나가 관전을 마쳤습니다.";
                refreshRooms();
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

    // 요청 번호에 해당하는 서버 응답으로 인증이나 방 상태를 진행한다.
    private void result(String[] fields) {
        RoomCodec.requireLength(fields, 4);
        long id = Long.parseLong(fields[1]);
        if (abandoned.remove(id)) { return; }
        if (pending != null && pending.action() == Action.CODEX_V3 && (id == 0 || id == pending.id()) && !fields[2].equals("OK")) {
            book = null;
            begin(Action.ACHIEVEMENTS_V2, "login", "");
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.PROFILE_V2) {
            begin(Action.PROFILE, "", "");
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.PROFILE) {
            // 프로필을 지원하지 않는 이전 서버도 기존 기능은 이용할 수 있다.
            stage = Stage.ROOMS;
            begin(Action.ACHIEVEMENTS_V2, "login", "");
            return;
        }
        // 팀 기능 이전 서버는 RESUME·RECONNECT를 모르므로 요청 ID 0의 BAD_FORMAT으로 답한다.
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.RESUME) {
            pending = null;
            teamSupported = false;
            refreshRooms();
            return;
        }
        if (id == 0 && fields[2].equals("BAD_FORMAT") && pending != null && pending.action() == Action.RECONNECT) {
            pending = null;
            reconnectRejected("INVALID_TICKET");
            return;
        }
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
            afterLogin();
            return;
        }
        if (pending == null || id != pending.id()) {
            if (gameRequests.remove(id) && !fields[2].equals("OK")) { fail(reason(fields[2])); return; }
            throw invalid();
        }
        Pending completed = pending;
        pending = null;
        if (!fields[2].equals("OK")) {
            switch (completed.action()) {
                case PROFILE_V2, PROFILE -> { disconnect("계정 정보를 읽지 못했습니다. 다시 로그인하세요."); return; }
                case RESUME -> { teamSupported = false; refreshRooms(); return; }
                case RECONNECT -> { reconnectRejected(fields[2]); return; }
                case SUBSCRIBE_TEAM -> { message = roomMessage(); changed(); return; }
                default -> { }
            }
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
                begin(Action.PROFILE_V2, "", "");
            }
            case PROFILE_V2, PROFILE, RENAME -> {
                if (completed.action() == Action.PROFILE_V2) { channels = true; }
                profile = RoomCodec.profile(fields[3]);
                if (profile.nickname() == null) {
                    stage = Stage.NICKNAME;
                    message = "";
                } else if (stage == Stage.ROOMS) {
                    message = "닉네임을 변경했습니다.";
                } else {
                    stage = Stage.ROOMS;
                    begin(channels ? Action.CODEX_V3 : Action.ACHIEVEMENTS_V2, "login", "");
                }
            }
            case SET_HONORS -> {
                honors = Honors.decode(fields[3]);
                message = "장식을 저장했습니다.";
            }
            case CODEX_V3 -> {
                String[] parts = fields[3].split(";", -1);
                RoomCodec.requireLength(parts, 2);
                honors = Honors.decode(parts[0]);
                book = Codex.decode(parts[1]);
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
                    default -> { if (completed.argument().equals("login")) { afterLogin(); } else { refreshRooms(); } }
                }
            }
            case SHOP_VIEW -> {
                String[] values = fields[3].split(",", -1);
                RoomCodec.requireLength(values, 2);
                if (!values[1].equals("0") && !values[1].equals("1")) { throw invalid(); }
                costumes = new MatchStore.Wardrobe(values[1].equals("1"));
                if (completed.argument().equals("login")) { afterLogin(); } else { refreshRooms(); }
            }
            case RESUME -> {
                teamSupported = true;
                String[] values = fields[3].split(",", -1);
                ticket = ContractIds.uuid(values[0], "reconnect ticket");
                if (values.length == 1) { refreshRooms(); }
                else {
                    RoomCodec.requireLength(values, 4);
                    roomName = RoomCodec.decodeRoomName(values[3]);
                    enterMatchRoom(ContractIds.room(values[1]), ContractIds.player(values[2]));
                }
            }
            case RECONNECT -> {
                String[] values = fields[3].split(",", -1);
                RoomCodec.requireLength(values, 5);
                ContractIds.uuid(values[0], "account ID");
                if (!values[2].equals(roomId) || !values[3].equals(selfPlayerId)) { throw invalid(); }
                ticket = ContractIds.uuid(values[1], "reconnect ticket");
                reconnecting = false;
                error = false;
                // 서버는 SYNC 응답에서 원장을 처음부터 다시 보낸다. 마지막 화면은 그때까지 유지한다.
                replica = new RoomMatchReplica(roomId);
                resumed = true;
                begin(RoomCodec.dungeonProtocol(version) ? Action.SYNC_ITEMS : Action.SYNC_REQUEST, "", "|" + roomId);
            }
            case SPECTATE -> {
                roomId = completed.argument();
                spectatorId = RoomCodec.spectator(fields[3]);
                spectator = true;
                replica = new RoomMatchReplica(roomId);
                stage = Stage.LOBBY;
                begin(RoomCodec.dungeonProtocol(version) ? Action.SYNC_ITEMS : Action.SYNC_REQUEST, "", "|" + roomId);
            }
            case LIST_ROOMS -> {
                rooms = RoomCodec.roomList(fields[3]);
                message = roomsNotice == null ? "입장할 방을 선택하거나 새 방을 만드세요." : roomsNotice;
                error = roomsNotice != null;
                roomsNotice = null;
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
                begin(RoomCodec.dungeonProtocol(version) ? Action.SYNC_ITEMS : Action.SYNC_REQUEST, "", "|" + roomId);
            }
            case LEAVE_ROOM -> {
                clearRoom();
                stage = Stage.ROOMS;
                begin(teamStats ? Action.ACHIEVEMENTS_V2 : Action.ACHIEVEMENTS, "", "");
            }
            case SYNC_REQUEST, SYNC_ITEMS -> {
                if (RoomCodec.CHAT_CAPABILITY.equals(fields[3])) { begin(Action.SUBSCRIBE_CHAT, "", "|" + roomId); }
                else { subscribeTeam(); }
            }
            case SUBSCRIBE_CHAT -> {
                chatEnabled = true;
                taggedReady = channels && RoomCodec.TAGGED_READY.equals(fields[3]);
                subscribeTeam();
            }
            case SUBSCRIBE_TEAM -> {
                if (!RoomCodec.TEAM_CAPABILITY.equals(fields[3])) { throw invalid(); }
                teamEvents = true;
                message = roomMessage();
            }
            case SET_READY -> message = "대기실 상태가 갱신되었습니다.";
        }
        changed();
    }

    /** 로그인 직후. 팀 기능을 지원하는 서버에는 유예 중인 경기 자리가 있는지 먼저 묻는다. */
    private void afterLogin() {
        if (RoomCodec.dungeonProtocol(version)) { begin(Action.RESUME, "", ""); }
        else { refreshRooms(); }
    }

    // 복귀할 경기의 방과 플레이어를 설정하고 동기화를 요청한다.
    private void enterMatchRoom(String room, String player) {
        roomId = room;
        selfPlayerId = player;
        resumed = true;
        replica = new RoomMatchReplica(roomId);
        stage = Stage.LOBBY;
        begin(RoomCodec.dungeonProtocol(version) ? Action.SYNC_ITEMS : Action.SYNC_REQUEST, "", "|" + roomId);
    }

    // 지원되는 경우 방의 팀 신호에 가입한다.
    private void subscribeTeam() {
        if (teamSupported) { begin(Action.SUBSCRIBE_TEAM, "", "|" + roomId); }
        else { message = roomMessage(); }
    }

    // 참가, 복귀, 관전 상황에 맞는 메시지를 만든다.
    private String roomMessage() {
        if (spectator) { return "관전을 시작했습니다. 참가자의 경기 화면을 함께 봅니다."; }
        return resumed ? "진행 중이던 경기로 돌아왔습니다." : "대기실 상태가 갱신되었습니다.";
    }

    // 업적 조회 직후 옷장과 방 목록을 불러오거나 화면을 갱신한다.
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

    // 현재 방에 속하는 대기실 갱신을 반영한다.
    private void acceptLobby(LobbySnapshot incoming) {
        if (roomId == null || !incoming.roomId().equals(roomId) || !spectator && incoming.members().stream()
                .noneMatch(member -> member.playerId().equals(selfPlayerId))) { throw invalid(); }
        lobby = incoming;
    }

    // 방, 명단, 채팅과 경기 상태를 초기화한다.
    private void clearRoom() {
        roomHonors = Map.of();
        nicknames = Map.of();
        names = Map.of();
        chatNames = Map.of();
        seatTags = Map.of();
        taggedReady = false;
        roomId = null; roomName = null; selfPlayerId = null;
        lobby = null; joiningLobby = null; game = null; replica = null;
        chatEnabled = false;
        teamEvents = false;
        spectator = false;
        spectatorId = null;
        resumed = false;
        presence = Presence.NONE;
        outfits = Map.of();
        matchGold = 0;
        gameRequests.clear();
    }

    /** 응답을 기다리던 요청의 결과가 늦게 와도 연결 오류로 보지 않는다. */
    private void abandonPending() {
        if (pending != null) {
            abandoned.add(pending.id());
            if (abandoned.size() > 16) { abandoned.remove(abandoned.iterator().next()); }
            pending = null;
        }
    }

    /** 진행 중 경기의 참가자만 자동으로 다시 연결한다. 서버는 그 자리를 유예 시간 동안 남겨 둔다. */
    private boolean canReconnect() {
        return stage == Stage.LOBBY && ticket != null && !spectator && roomId != null && selfPlayerId != null
                && lobby != null && lobby.phase() == LobbySnapshot.Phase.PLAYING;
    }

    // 현재 연결을 정리하고 자동 재접속 대기를 시작한다.
    private void startReconnect() {
        long now = System.nanoTime();
        closeAttempt();
        reconnecting = true;
        reconnectUntil = now + RECONNECT_WINDOW_NANOS;
        nextReconnect = now;
        requestId = 0;
        pingMillis = -1;
        abandoned.clear();
        gameRequests.clear();
        teamEvents = false;
        error = true;
        message = "서버 연결이 끊겼습니다. 경기 자리를 유지한 채 다시 연결하는 중입니다…";
        maintenance.start();
        maintainReconnect(now);
    }

    // 현재 연결 시도를 종료하고 이전 연결의 응답을 무효화한다.
    private void closeAttempt() {
        generation++;
        GameClient previous = client;
        client = null;
        pending = null;
        welcomed = false;
        if (previous != null) { previous.close(); }
    }

    /** 이번 시도를 버리고 잠시 뒤 새 연결로 다시 시도한다. */
    private void dropAttempt() {
        closeAttempt();
        changed();
    }

    // 재접속 유예와 요청 시간을 확인해 재시도하거나 종료한다.
    private void maintainReconnect(long now) {
        if (now - reconnectUntil >= 0) {
            disconnect("서버에 다시 연결하지 못했습니다. 유예 시간 안에 다시 로그인하면 경기로 돌아갑니다.");
            return;
        }
        if (pending != null && now - pending.started() > 10_000_000_000L) { closeAttempt(); }
        if (client == null && now - nextReconnect >= 0) {
            nextReconnect = now + RECONNECT_RETRY_NANOS;
            requestId = 0;
            open();
        }
        changed();
    }

    /** 유예 시간이 지났거나 다른 곳에서 로그인해 자리를 이어받을 수 없다. 연결은 유지하고 로그인부터 다시 한다. */
    private void reconnectRejected(String code) {
        reconnecting = false;
        signOut();
        stage = Stage.AUTH;
        lastPing = System.nanoTime() - PING_INTERVAL_NANOS;
        error = true;
        message = code.equals("ALREADY_LOGGED_IN") ? reason(code)
                : "재접속 유예 시간이 지나 경기가 종료되었습니다. 다시 로그인하세요.";
        changed();
    }

    // 요청 타임아웃과 자동 재접속을 주기적으로 처리한다.
    private void maintain() {
        long now = System.nanoTime();
        if (reconnecting) { maintainReconnect(now); return; }
        if (pending != null && now - pending.started() > 10_000_000_000L) {
            error = true;
            disconnect("서버 응답이 늦어 연결을 종료했습니다. 다시 연결하세요.");
            return;
        }
        if (client == null) { return; }
        if (now - lastPing >= PING_INTERVAL_NANOS) {
            lastPing = now;
            if (!client.send("PING")) {
                if (canReconnect()) { startReconnect(); }
                else { disconnect("서버 연결이 종료되었습니다. 다시 연결하세요."); }
                return;
            }
        }
        long measured = client.pingMillis();
        if (pingMillis != measured) {
            pingMillis = measured;
            changed();
        }
    }

    // 오류 메시지를 기록하고 화면에 알린다.
    private void fail(String value) { error = true; message = value; changed(); }
    // 갱신된 세션 상태를 화면 콜백에 전달한다.
    private void changed() { listener.accept(view()); }
    // 전송할 문자열을 UTF-8 기반 Base64로 바꾼다.
    private static String encode(String text) { return RoomCodec.base64(text.getBytes(StandardCharsets.UTF_8)); }
    // 예상하지 못한 방 응답을 나타내는 예외를 만든다.
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Unexpected room response"); }
    // 세션 상태가 Swing 이벤트 스레드에서만 바뀌는지 확인한다.
    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("EDT required"); }
    }

    // 서버의 결과 코드를 화면에 표시할 문구로 바꾼다.
    private static String reason(String code) {
        return switch (code) {
            case "LOCKED" -> "아직 해금되지 않은 장식입니다.";
            case "INVALID_NICKNAME" -> "한글, 영문, 숫자, 밑줄로 1~12자를 입력하세요.";
            case "ROSTER_CHANGED" -> "팀원이 바뀌었습니다. 외형을 확인한 뒤 다시 준비하세요.";
            case "ACCOUNT_EXISTS" -> "이미 사용 중인 아이디입니다. 다른 아이디를 사용하거나 로그인하세요.";
            case "INVALID_CREDENTIALS" -> "아이디 또는 비밀번호가 올바르지 않습니다.";
            case "ALREADY_LOGGED_IN" -> "이미 로그인한 계정입니다. 다른 창의 연결을 종료한 뒤 다시 시도하세요.";
            case "RATE_LIMITED" -> "요청이 너무 많습니다. 잠시 후 다시 시도하세요.";
            case "NO_RECIPIENT" -> "같은 방에서 대화 가능한 상대를 찾지 못했습니다. /list로 확인하세요.";
            case "WHISPER_SELF" -> "자기 자신에게는 귓속말을 보낼 수 없습니다.";
            case "CHAT_UNAVAILABLE" -> "채팅이 연결되지 않았습니다.";
            case "ROOM_FULL" -> "방이 가득 찼습니다. 다른 방을 선택하세요.";
            case "ROOM_PLAYING" -> "이미 경기가 진행 중인 방입니다. 다른 방을 선택하세요.";
            case "NO_SUCH_ROOM" -> "방이 없어졌습니다. 목록을 새로고침하세요.";
            case "ROOM_LIMIT" -> "사용 가능한 방이 부족합니다. 다른 방을 선택하거나 잠시 후 다시 시도하세요.";
            case "BAD_FORMAT", "BAD_ARGUMENT" -> "입력 형식이 올바르지 않습니다. 입력 내용을 확인하세요.";
            case "NOT_AUTHENTICATED" -> "로그인이 필요합니다. 서버에 다시 연결하세요.";
            case "NOT_MEMBER", "ALREADY_IN_ROOM" -> "방 상태가 변경되었습니다. 서버에 다시 연결하세요.";
            case "NO_TARGET" -> "집중 공격할 몬스터가 없습니다.";
            case "NOT_PLAYING" -> "경기 중에만 신호를 보낼 수 있습니다.";
            case "SPECTATOR" -> "관전 중에는 할 수 없습니다.";
            case "SPECTATORS_FULL" -> "관전 인원이 가득 찼습니다. 다른 방을 선택하세요.";
            case "NOTHING_TO_WATCH" -> "관전할 참가자가 없는 방입니다. 목록을 새로고침하세요.";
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

        // 이벤트를 수신하는 연결 시도의 번호를 보관한다.
        private ConnectionEvents(int version) { this.version = version; }
        // 서버 메시지를 화면 처리 대기열에 넣는다.
        private void frame(String frame) { post(new Notice(frame, null, false)); }
        // 연결 종료 안내를 화면 처리 대기열에 넣는다.
        private void closed(String reason) { post(new Notice(null, reason == null ? "서버 연결 종료" : reason, false)); }
        // 수신 알림을 예약하고 대기열이 가득 차면 연결을 종료한다.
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
        // 대기열 처리를 Swing 이벤트 스레드에 한 번만 예약한다.
        private void schedule() {
            if (scheduled.compareAndSet(false, true)) { SwingUtilities.invokeLater(this::drain); }
        }
        // 현재 연결에서 받은 이벤트를 일정 개수씩 화면에 반영한다.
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
                            lastPing = System.nanoTime() - PING_INTERVAL_NANOS;
                            maintenance.start();
                            if (reconnecting) {
                                begin(Action.RECONNECT, "", "|" + ticket);
                                continue;
                            }
                            stage = Stage.AUTH;
                            message = "로그인하거나 새 계정을 만드세요.";
                            changed();
                        } else if (reconnecting) {
                            dropAttempt();
                        } else if (canReconnect()) {
                            startReconnect();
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
