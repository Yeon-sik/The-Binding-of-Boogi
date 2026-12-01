import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;

/** 연결을 계정과 방에 연결한다. 인증 계산은 수신 Thread, 방 명령은 게임 Thread에서 실행한다. */
public final class RoomService<S> {
    private static final System.Logger LOG = System.getLogger(RoomService.class.getName());
    private final AuthService auth;
    private final GameModule<S> module;
    private final MatchPlan plan;
    private final MatchStore matchStore;
    private final String version;
    private final Map<ServerReceiver, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, HostedRoom> rooms = new LinkedHashMap<>();
    private final Map<String, Session> activeAccounts = new LinkedHashMap<>();
    private final ArrayBlockingQueue<Runnable> commands = new ArrayBlockingQueue<>(256);
    private long nextRoomNumber = 3;
    private String lastDirectory;

    public RoomService(AuthService auth, GameModule<S> module, MatchPlan plan) {
        this(auth, module, plan, MatchStore.TRANSIENT);
    }

    RoomService(AuthService auth, GameModule<S> module, MatchPlan plan, MatchStore matchStore) {
        this(auth, module, plan, matchStore, RoomCodec.VERSION);
    }

    RoomService(AuthService auth, GameModule<S> module, MatchPlan plan, MatchStore matchStore, String version) {
        if (!RoomCodec.supports(version)) { throw new IllegalArgumentException("Invalid room protocol version"); }
        this.version = version;
        this.auth = Objects.requireNonNull(auth);
        this.module = Objects.requireNonNull(module);
        this.plan = Objects.requireNonNull(plan);
        this.matchStore = Objects.requireNonNull(matchStore);
        for (String id : List.of("R1", "R2")) { rooms.put(id, new HostedRoom(id, "기본 방 " + id.substring(1), true)); }
    }

    String version() { return version; }
    String rulesVersion() { return plan.rulesVersion(); }

    boolean connect(ServerReceiver connection) {
        Session session = new Session(connection);
        sessions.put(connection, session);
        connection.send("WELCOME|" + version + "|" + session.id);
        return !connection.isClosed();
    }

    void receive(ServerReceiver connection, String frame) {
        Session session = sessions.get(connection);
        if (session == null || connection.isClosed()) { return; }
        RoomCodec.Request request;
        try {
            request = RoomCodec.request(frame);
        } catch (IllegalArgumentException e) {
            session.result(0, "BAD_FORMAT");
            return;
        }
        if (request.id() <= session.lastRequest) {
            session.result(request.id(), "BAD_FORMAT");
            return;
        }
        session.lastRequest = request.id();
        if (request instanceof RoomCodec.Chat && !session.chatAttempts.allow()) {
            session.result(request.id(), "RATE_LIMITED");
            return;
        }
        if (request instanceof RoomCodec.Credentials credentials) { authenticate(session, credentials); }
        else { enqueue(session, () -> dispatch(session, request)); }
    }

    void disconnect(ServerReceiver connection) {
        Session session = sessions.get(connection);
        if (session != null) { session.disconnected = true; }
    }

    void tick() {
        sessions.forEach((connection, session) -> {
            if ((session.disconnected || connection.isClosed()) && sessions.remove(connection, session)) {
                if (session.room != null) { session.room.runtime.disconnect(session.id); session.room.sendOutfits(); }
                if (session.account != null) { activeAccounts.remove(session.account, session); }
            }
        });
        // 새 요청이 계속 들어와도 이 틱의 처리량은 시작 시점에 대기 중이던 건수로 제한한다.
        int pending = commands.size();
        for (int i = 0; i < pending; i++) { commands.remove().run(); }
        rooms.values().forEach(HostedRoom::step);
        rooms.values().removeIf(room -> !room.permanent && room.lobby.members().isEmpty());
        String directory = directory();
        if (!directory.equals(lastDirectory)) {
            lastDirectory = directory;
            sessions.values().stream().filter(session -> session.account != null && session.room == null)
                    .forEach(session -> session.connection.send("ROOMS|" + directory));
        }
    }

    private String directory() {
        return RoomCodec.roomList(rooms.values().stream().map(room -> new RoomCodec.RoomInfo(
                room.id, room.name, room.lobby.members().size(), room.lobby.phase())).toList());
    }

    private void authenticate(Session session, RoomCodec.Credentials request) {
        if (!session.authAttempts.allow()) { session.result(request.id(), "RATE_LIMITED"); return; }
        try {
            if (request.signup()) {
                String status = auth.signup(request.username(), request.password()) ? "OK" : "ACCOUNT_EXISTS";
                session.result(request.id(), status);
            } else {
                String account = auth.login(request.username(), request.password()).orElse(null);
                enqueue(session, () -> login(session, request.id(), account));
            }
        } catch (IllegalArgumentException e) {
            session.result(request.id(), "BAD_ARGUMENT");
        } catch (UncheckedIOException e) {
            LOG.log(System.Logger.Level.WARNING, e.getMessage());
            session.result(request.id(), "INTERNAL_ERROR");
        }
    }

    private void login(Session session, long requestId, String account) {
        if (account == null) { session.result(requestId, "INVALID_CREDENTIALS"); return; }
        if (session.account != null || activeAccounts.containsKey(account)) {
            session.result(requestId, "ALREADY_LOGGED_IN");
            return;
        }
        PlayerOutfit outfit;
        try { outfit = matchStore.wardrobe(account).equipped(); }
        catch (UncheckedIOException e) {
            LOG.log(System.Logger.Level.ERROR, "Account inventory read failed", e);
            session.result(requestId, "INTERNAL_ERROR");
            return;
        }
        activeAccounts.put(account, session);
        session.account = account;
        session.outfit = outfit;
        session.result(requestId, "OK", account);
    }

    private void enqueue(Session session, Runnable command) {
        if (!commands.offer(() -> {
            if (!session.disconnected && !session.connection.isClosed()) { command.run(); }
        })) { session.connection.requestClose(); }
    }

    private void dispatch(Session session, RoomCodec.Request request) {
        if (session.account == null) { session.result(request.id(), "NOT_AUTHENTICATED"); return; }
        switch (request) {
            case RoomCodec.Achievements requestStats -> {
                try {
                    MatchStore.Achievements stats = matchStore.achievements(session.account);
                    session.matchGoldAware = true;
                    String counts = stats.stageEntries() + "," + stats.monsterKills() + "," + stats.finalClears();
                    if (requestStats.team()) { counts += "," + stats.teamKills() + "," + stats.teamRoomMoves(); }
                    session.result(requestStats.id(), "OK", counts);
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Account achievements read failed", e);
                    session.result(requestStats.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.Shop shop -> {
                if (session.room != null) { session.result(shop.id(), "SHOP_IN_ROOM"); return; }
                if (shop.change() != null && !session.wardrobeFormat.supports(shop.item())) {
                    session.result(shop.id(), "BAD_ARGUMENT");
                    return;
                }
                try {
                    MatchStore.Wardrobe costumes = shop.change() == null ? matchStore.wardrobe(session.account)
                            : matchStore.change(session.account, shop.item(), shop.change());
                    session.shopAware = true;
                    session.wardrobeAware |= shop.wardrobe();
                    if (shop.format().ordinal() > session.wardrobeFormat.ordinal()) { session.wardrobeFormat = shop.format(); }
                    session.outfit = costumes.equipped();
                    // The first field stays reserved for older clients.
                    session.result(shop.id(), "OK", shop.wardrobe() ? RoomCodec.wardrobe(costumes, session.wardrobeFormat)
                            : (costumes.crownOwned() ? "0,1" : "0,0"));
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Account shop storage failed", e);
                    session.result(shop.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.SelectStyle style -> {
                if (session.room != null) { session.result(style.id(), "SHOP_IN_ROOM"); return; }
                if (session.wardrobeFormat == RoomCodec.WardrobeFormat.LEGACY
                        || style.body().shell() == PlayerOutfit.Shell.WOODEN && session.wardrobeFormat != RoomCodec.WardrobeFormat.SHELLS) {
                    session.result(style.id(), "BAD_ARGUMENT"); return;
                }
                try {
                    MatchStore.Wardrobe costumes = matchStore.selectStyle(session.account, style.body());
                    session.outfit = costumes.equipped();
                    session.result(style.id(), "OK", RoomCodec.wardrobe(costumes, session.wardrobeFormat));
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Account colour storage failed", e);
                    session.result(style.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.ListRooms list -> session.result(list.id(), "OK", directory());
            case RoomCodec.Create create -> create(session, create);
            case RoomCodec.Join join -> join(session, join);
            case RoomCodec.Leave leave -> {
                HostedRoom room = membership(session, leave.id(), leave.roomId());
                if (room != null) {
                    RoomRuntime.Status status = room.runtime.leave(session.id, leave.id(), leave.roomId());
                    if (status == RoomRuntime.Status.OK) { session.room = null; room.sendOutfits(); }
                    session.result(leave.id(), status.name());
                }
            }
            case RoomCodec.Sync sync -> {
                HostedRoom room = membership(session, sync.id(), sync.roomId());
                if (room != null) {
                    if (session.synced) { session.result(sync.id(), "ALREADY_SYNCED"); return; }
                    session.synced = true;
                    session.inventory = sync.inventory() && version.equals(RoomCodec.DUNGEON_VERSION);
                    room.replay(session);
                    session.result(sync.id(), "OK", RoomCodec.CHAT_CAPABILITY);
                }
            }
            case RoomCodec.SubscribeChat subscribe -> {
                HostedRoom room = membership(session, subscribe.id(), subscribe.roomId());
                if (room != null) {
                    session.chatEnabled = session.synced;
                    session.result(subscribe.id(), session.chatEnabled ? "OK" : "CHAT_UNAVAILABLE");
                }
            }
            case RoomCodec.Chat chat -> {
                HostedRoom room = membership(session, chat.id(), chat.roomId());
                if (room != null) {
                    if (!session.chatEnabled) {
                        session.result(chat.id(), "CHAT_UNAVAILABLE");
                        return;
                    }
                    String frame = RoomCodec.chatFrame(session.playerId, room.id, chat.message());
                    sessions.values().stream().filter(peer -> peer.room == room && peer.chatEnabled)
                            .forEach(peer -> peer.connection.send(frame));
                }
            }
            case RoomCodec.Ready ready -> {
                HostedRoom room = membership(session, ready.id(), ready.roomId());
                if (room == null) { return; }
                if (ready.teammate() != null && sessions.values().stream().noneMatch(peer ->
                        peer != session && peer.room == room && peer.playerId.equals(ready.teammate()))) {
                    session.result(ready.id(), "ROSTER_CHANGED");
                    return;
                }
                session.result(ready.id(), room.runtime.setReady(session.id, ready.id(), ready.roomId(), ready.ready()).name());
            }
            case RoomCodec.Input input -> {
                HostedRoom room = membership(session, input.id(), input.roomId());
                if (room != null) {
                    RoomRuntime.Status status = room.runtime.submit(session.id, input.id(), input.roomId(),
                            input.matchId(), input.stageId(), input.visit(), input.input());
                    if (status == RoomRuntime.Status.OVERLOADED) { session.connection.requestClose(); }
                    else if (status != RoomRuntime.Status.OK) { session.result(input.id(), status.name()); }
                }
            }
            case RoomCodec.Credentials ignored -> throw new IllegalStateException("Credentials handled by receiver");
        }
    }

    private void join(Session session, RoomCodec.Join request) {
        if (session.room != null) { session.result(request.id(), "ALREADY_IN_ROOM"); return; }
        HostedRoom room = rooms.get(request.roomId());
        if (room == null) { session.result(request.id(), "NO_SUCH_ROOM"); return; }
        RoomRuntime.JoinResult joined = room.runtime.join(session.id);
        if (joined.status() == RoomRuntime.Status.OK) {
            session.enterRoom(room, joined.playerId());
        }
        session.result(request.id(), joined.status().name(), Objects.toString(joined.playerId(), ""));
        if (joined.status() == RoomRuntime.Status.OK) { room.sendOutfits(); }
    }

    private void create(Session session, RoomCodec.Create request) {
        if (session.room != null) { session.result(request.id(), "ALREADY_IN_ROOM"); return; }
        if (rooms.size() >= RoomCodec.MAX_ROOMS) { session.result(request.id(), "ROOM_LIMIT"); return; }
        String id = "R" + nextRoomNumber++;
        HostedRoom room = new HostedRoom(id, request.name(), false);
        rooms.put(id, room);
        RoomRuntime.JoinResult joined = room.runtime.join(session.id);
        session.enterRoom(room, joined.playerId());
        session.synced = false;
        session.result(request.id(), "OK", id + "," + joined.playerId());
        room.sendOutfits();
    }

    private HostedRoom membership(Session session, long requestId, String roomId) {
        if (session.room != null && session.room.id.equals(roomId)) { return session.room; }
        session.result(requestId, "NOT_MEMBER");
        return null;
    }

    private final class HostedRoom {
        private final String id;
        private final String name;
        private final boolean permanent;
        private RoomRuntime<S> runtime;
        private LobbySnapshot lobby;
        private MatchLedger ledger;
        private Map<String, String> accountsByPlayer;
        private VerifiedSnapshot latestSnapshot;
        private boolean failed;

        private HostedRoom(String id, String name, boolean permanent) {
            this.id = id;
            this.name = RoomCodec.roomName(name);
            this.permanent = permanent;
            reset();
        }

        private void reset() {
            runtime = new RoomRuntime<>(id, module, plan, this::publish);
            lobby = new LobbySnapshot(id, LobbySnapshot.Phase.WAITING, List.of());
            ledger = null;
            accountsByPlayer = Map.of();
            latestSnapshot = null;
            failed = false;
        }

        private void step() {
            if (!failed) { runtime.step(); }
            if (failed) {
                if (ledger != null) { matchStore.abort(ledger.key().match(), "INVALID_PUBLICATION"); }
                // 전송 상한을 어긴 방을 격리하고 다른 방은 계속 실행한다.
                sessions.values().stream().filter(session -> session.room == this).forEach(session -> {
                    session.room = null;
                    session.connection.send("ERROR|ROOM_LIMIT");
                });
                reset();
            }
        }

        private void publish(RoomRuntime.Update update) {
            if (failed) { return; }
            try {
                boolean lobbyChanged = !lobby.equals(update.lobby());
                lobby = update.lobby();
                if (update.match().isPresent()) {
                    RoomRuntime.MatchUpdate match = update.match().orElseThrow();
                    if (ledger == null || !ledger.key().match().equals(match.matchId())) {
                        ledger = new MatchLedger(new MatchLedger.Key(id, match.matchId(), plan.rulesVersion()));
                        Map<String, String> roster = new LinkedHashMap<>();
                        sessions.values().stream().filter(session -> session.room == this)
                                .forEach(session -> roster.put(session.playerId, session.account));
                        accountsByPlayer = Map.copyOf(roster);
                        String crowns = sessions.values().stream().filter(peer -> peer.room == this && peer.outfit.crown())
                                .map(peer -> peer.playerId).sorted().collect(java.util.stream.Collectors.joining(","));
                        sessions.values().stream().filter(peer -> peer.room == this && peer.shopAware && !peer.wardrobeAware)
                                .forEach(peer -> peer.connection.send("COSTUMES|" + id + "|" + crowns));
                    }
                    List<String> events = ledger.append(match.snapshot().tick(), match.events()).stream()
                            .map(MatchLedger.Entry::frame).toList();
                    latestSnapshot = ledger.checkpoint(match.snapshot());
                    String classic = RoomCodec.snapshot(latestSnapshot);
                    boolean includeItems = sessions.values().stream().anyMatch(peer -> peer.room == this && peer.inventory);
                    String withItems = includeItems ? RoomCodec.snapshot(latestSnapshot, true) : classic;
                    // 저장 실패는 게임 루프의 종료 경로로 전파한다. 커밋된 획득만 재시작 후 복구한다.
                    matchStore.save(latestSnapshot, ledger.entries(), accountsByPlayer, match.rewards());
                    for (String event : events) { send(update, event); }
                    send(update, classic, withItems);
                    publishMatchGold(match.snapshot());
                }
                if (lobbyChanged) { send(update, RoomCodec.lobby(lobby)); }
            } catch (IllegalArgumentException e) {
                LOG.log(System.Logger.Level.ERROR, "Invalid match publication in room " + id, e);
                failed = true;
            }
        }

        private void send(RoomRuntime.Update update, String frame) {
            send(update, frame, frame);
        }

        private void send(RoomRuntime.Update update, String classic, String withItems) {
            sessions.values().stream().filter(peer -> update.sessionIds().contains(peer.id))
                    .forEach(peer -> peer.connection.send(peer.inventory ? withItems : classic));
        }

        private void publishMatchGold(GameSnapshot snapshot) {
            for (Session peer : sessions.values()) {
                if (peer.room != this || !peer.matchGoldAware) { continue; }
                long balance = snapshot.players().stream().filter(player -> player.playerId().equals(peer.playerId))
                        .findFirst().map(GameSnapshot.Player::gold).orElse(0L);
                if (balance != peer.matchGold) {
                    peer.matchGold = balance;
                    peer.connection.send("MATCH_GOLD|" + id + "|" + balance);
                }
            }
        }

        private void sendOutfits() {
            List<Session> peers = sessions.values().stream().filter(peer -> peer.room == this).toList();
            for (Session peer : peers) {
                if (!peer.wardrobeAware) { continue; }
                String roster = peers.stream()
                        .map(member -> member.playerId + ":" + RoomCodec.outfit(member.outfit, peer.wardrobeFormat))
                        .sorted().collect(java.util.stream.Collectors.joining(","));
                peer.connection.send("OUTFITS|" + id + "|" + roster);
            }
        }

        private void replay(Session peer) {
            var connection = peer.connection;
            connection.send(RoomCodec.lobby(lobby));
            if (latestSnapshot != null && !failed) {
                for (MatchLedger.Entry entry : ledger.entries()) { connection.send(entry.frame()); }
                connection.send(RoomCodec.snapshot(latestSnapshot, peer.inventory));
            }
        }
    }

    private final class Session {
        private final String id = UUID.randomUUID().toString().replace("-", "");
        private final RateLimiter authAttempts = new RateLimiter(4, 1);
        private final RateLimiter chatAttempts = new RateLimiter(5, 2);
        private final ServerReceiver connection;
        private volatile boolean disconnected;
        private long lastRequest;
        private String account;
        private String playerId;
        private HostedRoom room;
        private boolean synced;
        private boolean inventory;
        private boolean chatEnabled;
        private boolean shopAware;
        private boolean wardrobeAware;
        private RoomCodec.WardrobeFormat wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
        private boolean matchGoldAware;
        private long matchGold;
        private PlayerOutfit outfit = PlayerOutfit.DEFAULT;

        private Session(ServerReceiver connection) { this.connection = connection; }
        private void enterRoom(HostedRoom joined, String joinedPlayerId) {
            room = joined;
            playerId = joinedPlayerId;
            synced = false;
            inventory = false;
            chatEnabled = false;
            matchGold = 0;
        }
        private void result(long request, String status) { result(request, status, ""); }
        private void result(long request, String status, String value) {
            connection.send(RoomCodec.result(request, status, value));
        }
    }
}
