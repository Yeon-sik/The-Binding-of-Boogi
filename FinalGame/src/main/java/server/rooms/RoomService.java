import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** 연결을 계정과 방에 연결한다. 인증 계산은 수신 Thread, 방 명령은 게임 Thread에서 실행한다. */
public final class RoomService<S> {
    private static final System.Logger LOG = System.getLogger(RoomService.class.getName());
    /** 50 ms 틱 기준 45초. 서버 읽기 제한(30초)으로 끊김을 늦게 감지해도 클라이언트가 다시 연결할 시간을 남긴다. */
    static final long RECONNECT_GRACE_TICKS = 900;
    private static final long TICKS_PER_SECOND = 1000 / GameProtocol.TICK_INTERVAL_MS;
    /** 공통 계약 4절의 캐릭터 크기 28px. 스냅샷의 플레이어 좌표는 좌상단이다. */
    private static final int PLAYER_CENTER = 14;
    private final AuthService auth;
    private final GameModule<S> module;
    private final MatchPlan plan;
    private final MatchStore matchStore;
    private final String version;
    private final long graceTicks;
    private final Map<ServerReceiver, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, HostedRoom> rooms = new LinkedHashMap<>();
    private final Map<String, Session> activeAccounts = new LinkedHashMap<>();
    /** 연결이 끊긴 계정의 경기 자리. 계정마다 하나이며 유예 시간이 지나면 경기를 취소한다. */
    private final Map<String, Reservation> reservations = new LinkedHashMap<>();
    private final ArrayBlockingQueue<Runnable> commands = new ArrayBlockingQueue<>(256);
    private long nextRoomNumber = 3;
    private long serviceTick;
    private String lastDirectory;

    // 메모리에만 경기 상태를 두는 방 서비스를 만든다.
    public RoomService(AuthService auth, GameModule<S> module, MatchPlan plan) {
        this(auth, module, plan, MatchStore.TRANSIENT);
    }

    // 기본 방 프로토콜과 지정한 저장소를 연결한다.
    RoomService(AuthService auth, GameModule<S> module, MatchPlan plan, MatchStore matchStore) {
        this(auth, module, plan, matchStore, RoomCodec.VERSION);
    }

    // 기본 재접속 유예 시간으로 방 서비스를 만든다.
    RoomService(AuthService auth, GameModule<S> module, MatchPlan plan, MatchStore matchStore, String version) {
        this(auth, module, plan, matchStore, version, RECONNECT_GRACE_TICKS);
    }

    // 프로토콜과 재접속 설정을 검사하고 방 서비스를 준비한다.
    RoomService(AuthService auth, GameModule<S> module, MatchPlan plan, MatchStore matchStore, String version,
            long graceTicks) {
        if (!RoomCodec.supports(version)) { throw new IllegalArgumentException("Invalid room protocol version"); }
        if (graceTicks < 1) { throw new IllegalArgumentException("Reconnect grace must be positive"); }
        this.version = version;
        this.graceTicks = graceTicks;
        this.auth = Objects.requireNonNull(auth);
        this.module = Objects.requireNonNull(module);
        this.plan = Objects.requireNonNull(plan);
        this.matchStore = Objects.requireNonNull(matchStore);
        for (String id : List.of("R1", "R2")) { rooms.put(id, new HostedRoom(id, "기본 방 " + id.substring(1), true)); }
    }

    // 방 서비스가 사용하는 프로토콜 버전을 반환한다.
    String version() { return version; }
    // 방에 적용할 경기 규칙 버전을 반환한다.
    String rulesVersion() { return plan.rulesVersion(); }

    // 새 연결에 세션을 배정하고 WELCOME을 보낸다.
    boolean connect(ServerReceiver connection) {
        Session session = new Session(connection);
        sessions.put(connection, session);
        connection.send("WELCOME|" + version + "|" + session.id);
        return !connection.isClosed();
    }

    // 수신한 프레임을 해석해 인증이나 방 요청 처리로 넘긴다.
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
        if ((request instanceof RoomCodec.Chat || request instanceof RoomCodec.Whisper || request instanceof RoomCodec.Members)
                && !session.chatAttempts.allow()) {
            session.result(request.id(), "RATE_LIMITED");
            return;
        }
        if (request instanceof RoomCodec.Signal && !session.signalAttempts.allow()) {
            session.result(request.id(), "RATE_LIMITED");
            return;
        }
        if (request instanceof RoomCodec.Credentials credentials) { authenticate(session, credentials); }
        else if (request instanceof RoomCodec.Reconnect reconnect) {
            if (!session.authAttempts.allow()) { session.result(reconnect.id(), "RATE_LIMITED"); return; }
            enqueue(session, () -> reconnect(session, reconnect));
        }
        else { enqueue(session, () -> dispatch(session, request)); }
    }

    // 끊어진 연결에 정리 표시를 남긴다.
    void disconnect(ServerReceiver connection) {
        Session session = sessions.get(connection);
        if (session != null) { session.disconnected = true; }
    }

    // 끊어진 세션과 대기 명령을 처리하고 각 방의 틱을 진행한다.
    void tick() {
        serviceTick++;
        sessions.forEach((connection, session) -> {
            if ((session.disconnected || connection.isClosed()) && sessions.remove(connection, session)) {
                depart(session);
            }
        });
        expireReservations();
        // 새 요청이 계속 들어와도 이 틱의 처리량은 시작 시점에 대기 중이던 건수로 제한한다.
        int pending = commands.size();
        for (int i = 0; i < pending; i++) { commands.remove().run(); }
        rooms.values().forEach(HostedRoom::step);
        for (Iterator<HostedRoom> iterator = rooms.values().iterator(); iterator.hasNext();) {
            HostedRoom room = iterator.next();
            if (!room.lobby.members().isEmpty()) { continue; }
            room.closeSpectators();
            if (!room.permanent) { iterator.remove(); }
        }
        String directory = directory();
        if (!directory.equals(lastDirectory)) {
            lastDirectory = directory;
            sessions.values().stream().filter(session -> session.account != null && session.room == null)
                    .forEach(session -> session.connection.send("ROOMS|" + directory));
        }
    }

    /** 끊긴 연결을 정리한다. 재접속을 지원하는 클라이언트의 진행 중 경기 자리는 유예 시간 동안 남긴다. */
    private void depart(Session session) {
        HostedRoom room = session.room;
        if (room != null) {
            if (session.spectator) {
                session.leaveRoom();
                room.sendNames();
            } else if (session.ticket != null && room.runtime.suspend(session.id)) {
                reservations.put(session.account, new Reservation(session, room, serviceTick + graceTicks));
                session.room = null;
                room.sendPresence();
                LOG.log(System.Logger.Level.INFO, "Holding {0} in room {1} for reconnection", session.playerId, room.id);
            } else {
                // 재접속 티켓이 없는 이전 클라이언트는 기존과 같이 즉시 제거하고 진행 중 경기는 취소한다.
                room.runtime.disconnect(session.id);
                session.room = null;
                room.sendOutfits();
            }
        }
        if (session.account != null) { activeAccounts.remove(session.account, session); }
    }

    // 재접속 유예 시간이 끝난 경기 자리를 정리한다.
    private void expireReservations() {
        List<Reservation> expired = reservations.values().stream()
                .filter(reservation -> serviceTick >= reservation.deadline).toList();
        for (Reservation reservation : expired) {
            reservations.remove(reservation.account);
            HostedRoom room = reservation.room;
            LOG.log(System.Logger.Level.INFO, "Reconnect grace expired for {0} in room {1}", reservation.playerId, room.id);
            room.runtime.disconnect(reservation.runtimeSession);
            room.sendOutfits();
            room.sendPresence();
        }
    }

    // 현재 방들의 이름, 인원, 상태를 목록 응답으로 만든다.
    private String directory() {
        return RoomCodec.roomList(rooms.values().stream().map(room -> new RoomCodec.RoomInfo(
                room.id, room.name, room.lobby.members().size(), room.lobby.phase())).toList());
    }

    // 시도 횟수를 확인한 뒤 가입이나 로그인 요청을 처리한다.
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

    // 인증된 계정과 현재 연결을 연결하고 프로필을 보낸다.
    private void login(Session session, long requestId, String account) {
        if (account == null) { session.result(requestId, "INVALID_CREDENTIALS"); return; }
        if (session.account != null || activeAccounts.containsKey(account)) {
            session.result(requestId, "ALREADY_LOGGED_IN");
            return;
        }
        PlayerOutfit outfit;
        try {
            session.profile = auth.profile(account);
            session.honors = matchStore.honors(account);
            outfit = matchStore.wardrobe(account).equipped();
        }
        catch (UncheckedIOException e) {
            LOG.log(System.Logger.Level.ERROR, "Account profile or inventory read failed", e);
            session.result(requestId, "INTERNAL_ERROR");
            return;
        }
        activeAccounts.put(account, session);
        session.account = account;
        session.outfit = outfit;
        session.result(requestId, "OK", account);
    }

    /** 비밀번호 대신 재접속 티켓으로 인증하고 유예 중인 경기 자리로 돌아간다. */
    private void reconnect(Session session, RoomCodec.Reconnect request) {
        if (session.account != null) { session.result(request.id(), "ALREADY_LOGGED_IN"); return; }
        // 서버가 아직 끊김을 감지하지 못한 이전 연결이면, 티켓을 가진 같은 클라이언트이므로 먼저 정리한다.
        for (Map.Entry<ServerReceiver, Session> entry : sessions.entrySet()) {
            Session holder = entry.getValue();
            if (holder != session && request.ticket().equals(holder.ticket)) {
                holder.disconnected = true;
                holder.connection.requestClose();
                if (sessions.remove(entry.getKey(), holder)) { depart(holder); }
                break;
            }
        }
        Reservation reservation = reservations.values().stream()
                .filter(candidate -> candidate.ticket.equals(request.ticket())).findFirst().orElse(null);
        if (reservation == null) { session.result(request.id(), "INVALID_TICKET"); return; }
        if (activeAccounts.containsKey(reservation.account)) { session.result(request.id(), "ALREADY_LOGGED_IN"); return; }
        activeAccounts.put(reservation.account, session);
        session.account = reservation.account;
        session.outfit = reservation.outfit;
        reservation.restoreCapabilities(session);
        session.ticket = newTicket();
        HostedRoom room = resume(session, reservation);
        session.result(request.id(), "OK", reservation.account + "," + session.ticket + "," + room.id + ","
                + reservation.playerId + "," + RoomCodec.base64(room.name.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        refreshBook(session);
        room.sendPresence();
        room.sendOutfits();
    }

    // 새 세션에 재접속 대기 중인 경기 자리를 넘긴다.
    private HostedRoom resume(Session session, Reservation reservation) {
        reservations.remove(reservation.account);
        HostedRoom room = reservation.room;
        if (!room.runtime.resume(reservation.runtimeSession, session.id)) {
            throw new IllegalStateException("Reserved seat is no longer held");
        }
        session.enterRoom(room, reservation.playerId);
        session.awaitingReplay = true;
        LOG.log(System.Logger.Level.INFO, "{0} reconnected to room {1}", reservation.playerId, room.id);
        // 호출자는 결과를 먼저 보낸 뒤 방 프레임을 보낸다. 클라이언트는 결과로 방 ID를 알게 된다.
        return room;
    }

    // 재접속에 사용할 무작위 티켓을 발급한다.
    private static String newTicket() { return UUID.randomUUID().toString().replace("-", ""); }

    // 살아 있는 세션의 명령을 게임 스레드 대기열에 넣는다.
    private void enqueue(Session session, Runnable command) {
        if (!commands.offer(() -> {
            if (!session.disconnected && !session.connection.isClosed()) { command.run(); }
        })) { session.connection.requestClose(); }
    }

    // 계정 도감이 바뀌면 새 기록을 클라이언트에 보낸다.
    private void refreshBook(Session peer) {
        if (peer.book == null) { return; }
        try {
            Codex latest = matchStore.codex(peer.account);
            if (!latest.equals(peer.book)) {
                peer.book = latest;
                peer.connection.send("CODEX|" + latest.encode());
            }
        } catch (UncheckedIOException e) {
            LOG.log(System.Logger.Level.ERROR, "Codex refresh failed", e);
        }
    }

    // 인증과 닉네임 상태를 확인해 요청별 처리로 전달한다.
    private void dispatch(Session session, RoomCodec.Request request) {
        if (session.account == null) { session.result(request.id(), "NOT_AUTHENTICATED"); return; }
        if (session.profile.nickname() == null && !(request instanceof RoomCodec.Profile || request instanceof RoomCodec.Rename)) {
            session.result(request.id(), "NICKNAME_REQUIRED");
            return;
        }
        switch (request) {
            case RoomCodec.Profile profile -> {
                session.profileAware = true;
                session.profileTags |= profile.tags();
                session.result(profile.id(), "OK", RoomCodec.profile(session.profile));
            }
            case RoomCodec.Rename rename -> {
                if (session.room != null || reservations.containsKey(session.account)) {
                    session.result(rename.id(), "ALREADY_IN_ROOM");
                    return;
                }
                try {
                    session.profile = auth.rename(session.account, rename.nickname());
                    session.result(rename.id(), "OK", RoomCodec.profile(session.profile));
                } catch (IllegalArgumentException e) {
                    session.result(rename.id(), "INVALID_NICKNAME");
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Cannot save nickname", e);
                    session.result(rename.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.EquipHonors equip -> {
                if (session.room != null || reservations.containsKey(session.account)) {
                    session.result(equip.id(), "ALREADY_IN_ROOM");
                    return;
                }
                try {
                    if (!matchStore.equipHonors(session.account, equip.value())) {
                        session.result(equip.id(), "LOCKED");
                        return;
                    }
                    session.honors = equip.value();
                    session.result(equip.id(), "OK", session.honors.encode());
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Cannot save honors", e);
                    session.result(equip.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.Book book -> {
                try {
                    session.honorsAware = book.honors();
                    session.drops = book.drops();
                    session.book = matchStore.codex(session.account);
                    session.result(book.id(), "OK", (book.honors() ? session.honors.encode() + ";" : "") + session.book.encode());
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Codex read failed", e);
                    session.result(book.id(), "INTERNAL_ERROR");
                }
            }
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
                        || style.body().shell() == PlayerOutfit.Shell.BLACK && session.wardrobeFormat != RoomCodec.WardrobeFormat.SHELLS) {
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
            case RoomCodec.Spectate spectate -> spectate(session, spectate);
            case RoomCodec.Resume resume -> {
                if (session.room != null) { session.result(resume.id(), "ALREADY_IN_ROOM"); return; }
                session.ticket = newTicket();
                Reservation reservation = reservations.get(session.account);
                if (reservation == null) { session.result(resume.id(), "OK", session.ticket); return; }
                HostedRoom room = resume(session, reservation);
                session.result(resume.id(), "OK", session.ticket + "," + room.id + "," + reservation.playerId + ","
                        + RoomCodec.base64(room.name.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                room.sendPresence();
                room.sendOutfits();
            }
            case RoomCodec.Reconnect reconnect -> session.result(reconnect.id(), "ALREADY_LOGGED_IN");
            case RoomCodec.Leave leave -> {
                HostedRoom room = membership(session, leave.id(), leave.roomId());
                if (room == null) { return; }
                if (session.spectator) {
                    session.leaveRoom();
                    room.sendNames();
                    session.result(leave.id(), "OK");
                    return;
                }
                RoomRuntime.Status status = room.runtime.leave(session.id, leave.id(), leave.roomId());
                if (status == RoomRuntime.Status.OK) { session.room = null; refreshBook(session); room.sendOutfits(); }
                session.result(leave.id(), status.name());
            }
            case RoomCodec.Sync sync -> {
                HostedRoom room = membership(session, sync.id(), sync.roomId());
                if (room != null) {
                    if (session.synced) { session.result(sync.id(), "ALREADY_SYNCED"); return; }
                    session.synced = true;
                    session.awaitingReplay = false;
                    session.inventory = sync.inventory() && RoomCodec.dungeonProtocol(version);
                    room.replay(session);
                    session.result(sync.id(), "OK", RoomCodec.CHAT_CAPABILITY);
                }
            }
            case RoomCodec.SubscribeChat subscribe -> {
                HostedRoom room = membership(session, subscribe.id(), subscribe.roomId());
                if (room != null) {
                    session.chatEnabled = session.synced;
                    if (session.chatEnabled) { session.result(subscribe.id(), "OK", RoomCodec.TAGGED_READY); }
                    else { session.result(subscribe.id(), "CHAT_UNAVAILABLE"); }
                }
            }
            case RoomCodec.SubscribeTeam subscribe -> {
                HostedRoom room = membership(session, subscribe.id(), subscribe.roomId());
                if (room == null) { return; }
                if (!session.synced) { session.result(subscribe.id(), "TEAM_UNAVAILABLE"); return; }
                session.teamAware = true;
                session.result(subscribe.id(), "OK", RoomCodec.TEAM_CAPABILITY);
                session.connection.send(room.presenceFrame());
            }
            case RoomCodec.Members members -> {
                HostedRoom room = membership(session, members.id(), members.roomId());
                if (room == null) { return; }
                if (!session.chatEnabled) { session.result(members.id(), "CHAT_UNAVAILABLE"); return; }
                try {
                    String rows = sessions.values().stream().filter(peer -> peer.room == room)
                            .sorted(java.util.Comparator.comparing((Session peer) -> peer.spectator)
                                    .thenComparingInt(peer -> peer.participantId().length()).thenComparing(Session::participantId))
                            .map(peer -> peer.participantId() + ":" + RoomCodec.profile(peer.profile) + ":"
                                    + matchStore.stageClears(peer.account)).collect(Collectors.joining(","));
                    session.connection.send("MEMBERS|" + room.id + "|" + rows);
                } catch (UncheckedIOException e) {
                    LOG.log(System.Logger.Level.ERROR, "Cannot read stage totals", e);
                    session.result(members.id(), "INTERNAL_ERROR");
                }
            }
            case RoomCodec.Whisper whisper -> whisper(session, whisper);
            case RoomCodec.Chat chat -> {
                HostedRoom room = membership(session, chat.id(), chat.roomId());
                if (room != null) {
                    if (!session.chatEnabled) {
                        session.result(chat.id(), "CHAT_UNAVAILABLE");
                        return;
                    }
                    String frame = RoomCodec.chatFrame(session.participantId(), room.id, chat.message());
                    sessions.values().stream().filter(peer -> peer.room == room && peer.chatEnabled
                                    && session.spectator == peer.spectator)
                            .forEach(peer -> peer.connection.send(frame));
                }
            }
            case RoomCodec.Signal signal -> signal(session, signal);
            case RoomCodec.Ready ready -> {
                HostedRoom room = membership(session, ready.id(), ready.roomId());
                if (room == null) { return; }
                if (session.spectator) { session.result(ready.id(), "SPECTATOR"); return; }
                if (ready.teammate() != null && sessions.values().stream().noneMatch(peer ->
                        peer != session && peer.room == room && !peer.spectator
                                && (ready.teammate().equals(peer.playerId) || ready.teammate().equals(peer.profile.tag())))) {
                    session.result(ready.id(), "ROSTER_CHANGED");
                    return;
                }
                session.result(ready.id(), room.runtime.setReady(session.id, ready.id(), ready.roomId(), ready.ready()).name());
            }
            case RoomCodec.Input input -> {
                HostedRoom room = membership(session, input.id(), input.roomId());
                if (room == null) { return; }
                if (session.spectator) { session.result(input.id(), "SPECTATOR"); return; }
                RoomRuntime.Status status = room.runtime.submit(session.id, input.id(), input.roomId(),
                        input.matchId(), input.stageId(), input.visit(), input.input());
                if (status == RoomRuntime.Status.OVERLOADED) { session.connection.requestClose(); }
                else if (status != RoomRuntime.Status.OK) { session.result(input.id(), status.name()); }
            }
            case RoomCodec.Credentials ignored -> throw new IllegalStateException("Credentials handled by receiver");
        }
    }

    /** 위치와 대상은 클라이언트 값이 아니라 서버의 최신 공개 스냅샷에서 정한다. */
    private void whisper(Session sender, RoomCodec.Whisper request) {
        HostedRoom room = membership(sender, request.id(), request.roomId());
        if (room == null) { return; }
        if (!sender.chatEnabled) { sender.result(request.id(), "CHAT_UNAVAILABLE"); return; }
        Session recipient = sessions.values().stream().filter(peer -> peer.room == room && peer.chatEnabled
                && !peer.disconnected && (peer.participantId().equals(request.target())
                || peer.profile.tag().equals(request.target()))).findFirst().orElse(null);
        if (recipient == null || !recipient.profileTags) { sender.result(request.id(), "NO_RECIPIENT"); return; }
        if (recipient == sender) { sender.result(request.id(), "WHISPER_SELF"); return; }
        String text = "|" + RoomCodec.encoded(request.message());
        recipient.connection.send("PRIVATE|" + room.id + "|IN|" + RoomCodec.profile(sender.profile) + text);
        sender.connection.send("PRIVATE|" + room.id + "|OUT|" + RoomCodec.profile(recipient.profile) + text);
    }

    // 플레이어 위치와 대상을 기준으로 팀 신호를 방에 전달한다.
    private void signal(Session session, RoomCodec.Signal request) {
        HostedRoom room = membership(session, request.id(), request.roomId());
        if (room == null) { return; }
        if (session.spectator) { session.result(request.id(), "SPECTATOR"); return; }
        if (!session.teamAware) { session.result(request.id(), "TEAM_UNAVAILABLE"); return; }
        VerifiedSnapshot view = room.latestSnapshot;
        if (view == null || room.lobby.phase() != LobbySnapshot.Phase.PLAYING
                || view.game().phase() != GameSnapshot.Phase.RUNNING) {
            session.result(request.id(), "NOT_PLAYING");
            return;
        }
        GameSnapshot.Player player = view.game().players().stream()
                .filter(candidate -> candidate.playerId().equals(session.playerId)).findFirst().orElse(null);
        if (player == null) { session.result(request.id(), "NOT_MEMBER"); return; }
        int x = player.x() + PLAYER_CENTER;
        int y = player.y() + PLAYER_CENTER;
        String target = null;
        if (request.kind() == TeamSignal.Kind.FOCUS) {
            int fromX = x;
            int fromY = y;
            GameSnapshot.Monster nearest = view.game().monsters().stream().filter(monster -> monster.hp() > 0)
                    .min(java.util.Comparator.comparingDouble(monster -> Math.hypot(monster.x() - fromX, monster.y() - fromY)))
                    .orElse(null);
            if (nearest == null) { session.result(request.id(), "NO_TARGET"); return; }
            target = nearest.entityId();
            x = nearest.x();
            y = nearest.y();
        }
        String frame = RoomCodec.signalFrame(room.id, new TeamSignal(session.playerId, request.kind(), x, y, target));
        sessions.values().stream().filter(peer -> peer.room == room && peer.teamAware)
                .forEach(peer -> peer.connection.send(frame));
    }

    // 입장 가능한 방인지 확인하고 세션을 참가자로 등록한다.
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

    /** 관전자는 방의 참가자·준비·경기 입력에 포함되지 않고, 동기화 뒤의 공개 상태만 받는다. */
    private void spectate(Session session, RoomCodec.Spectate request) {
        if (session.room != null) { session.result(request.id(), "ALREADY_IN_ROOM"); return; }
        HostedRoom room = rooms.get(request.roomId());
        if (room == null) { session.result(request.id(), "NO_SUCH_ROOM"); return; }
        if (room.lobby.members().isEmpty()) { session.result(request.id(), "NOTHING_TO_WATCH"); return; }
        String spectatorId = RoomRuntime.firstVacant("S", RoomCodec.MAX_SPECTATORS,
                room.spectators().stream().map(Session::participantId).toList());
        if (spectatorId == null) { session.result(request.id(), "SPECTATORS_FULL"); return; }
        session.enterSpectator(room, spectatorId);
        session.result(request.id(), "OK", spectatorId);
        room.sendOutfits();
    }

    // 방 이름과 개수 제한을 확인해 새 방을 만들고 입장시킨다.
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

    // 세션이 요청한 방의 소속인지 확인한다.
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

        // 방 식별 정보와 초기 대기실 상태를 준비한다.
        private HostedRoom(String id, String name, boolean permanent) {
            this.id = id;
            this.name = RoomCodec.roomName(name);
            this.permanent = permanent;
            reset();
        }

        // 방 실행 상태와 원장을 초기 상태로 되돌린다.
        private void reset() {
            runtime = new RoomRuntime<>(id, module, plan, this::publish);
            lobby = new LobbySnapshot(id, LobbySnapshot.Phase.WAITING, List.of());
            ledger = null;
            accountsByPlayer = Map.of();
            latestSnapshot = null;
            failed = false;
        }

        // 방에 참가 중인 플레이어 세션을 모은다.
        private List<Session> players() {
            return sessions.values().stream().filter(peer -> peer.room == this && !peer.spectator).toList();
        }

        // 방을 관전 중인 세션을 모은다.
        private List<Session> spectators() {
            return sessions.values().stream().filter(peer -> peer.room == this && peer.spectator).toList();
        }

        // 방을 한 틱 진행하고 오류가 난 방의 경기를 정리한다.
        private void step() {
            if (!failed) { runtime.step(); }
            if (failed) {
                if (ledger != null) { matchStore.abort(ledger.key().match(), "INVALID_PUBLICATION"); }
                reservations.values().removeIf(reservation -> reservation.room == this);
                // 전송 상한을 어긴 방을 격리하고 다른 방은 계속 실행한다.
                sessions.values().stream().filter(session -> session.room == this).forEach(session -> {
                    session.leaveRoom();
                    session.connection.send("ERROR|ROOM_LIMIT");
                });
                reset();
            }
        }

        // 경기 갱신을 저장하고 원장과 스냅샷을 클라이언트에 보낸다.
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
                        players().forEach(session -> roster.put(session.playerId, session.account));
                        accountsByPlayer = Map.copyOf(roster);
                        String crowns = players().stream().filter(peer -> peer.outfit.crown())
                                .map(peer -> peer.playerId).sorted().collect(Collectors.joining(","));
                        players().stream().filter(peer -> peer.shopAware && !peer.wardrobeAware)
                                .forEach(peer -> peer.connection.send("COSTUMES|" + id + "|" + crowns));
                    }
                    List<String> events = ledger.append(match.snapshot().tick(), match.events()).stream()
                            .map(MatchLedger.Entry::frame).toList();
                    latestSnapshot = ledger.checkpoint(match.snapshot());
                    String classic = RoomCodec.snapshot(latestSnapshot, false, false);
                    boolean includeItems = sessions.values().stream().anyMatch(peer -> peer.room == this && peer.inventory);
                    String withItems = includeItems ? RoomCodec.snapshot(latestSnapshot, true, false) : classic;
                    String drops = RoomCodec.hasDrops(latestSnapshot) ? RoomCodec.snapshot(latestSnapshot) : null;
                    // 저장 실패는 게임 루프의 종료 경로로 전파한다. 커밋된 획득만 재시작 후 복구한다.
                    matchStore.save(latestSnapshot, ledger.entries(), accountsByPlayer, match.rewards());
                    for (String event : events) { send(update, event, event, null, true); }
                    send(update, classic, withItems, drops, true);
                    publishMatchGold(match.snapshot());
                    if (match.snapshot().phase().terminal() || match.events().stream().anyMatch(e ->
                            e instanceof GameDomainEvent.MonsterKilled || e instanceof GameDomainEvent.ItemAcquired)) {
                        players().forEach(RoomService.this::refreshBook);
                    }
                }
                if (lobbyChanged) {
                    String frame = RoomCodec.lobby(lobby);
                    send(update, frame, frame, null, false);
                }
            } catch (IllegalArgumentException e) {
                LOG.log(System.Logger.Level.ERROR, "Invalid match publication in room " + id, e);
                failed = true;
            }
        }

        /**
         * 재접속한 세션과 관전자는 SYNC 응답의 원장 전체 재전송부터 받아야 하므로, 그 전에는 경기 프레임을
         * 보내지 않는다. 중간 순번만 먼저 받으면 클라이언트 원장 검증이 실패한다.
         */
        private void send(RoomRuntime.Update update, String classic, String withItems, String drops, boolean match) {
            sessions.values().stream().filter(peer -> update.sessionIds().contains(peer.id)
                            ? !(match && peer.awaitingReplay)
                            : peer.room == this && peer.spectator && peer.synced)
                    .forEach(peer -> peer.connection.send(peer.drops && drops != null ? drops : peer.inventory ? withItems : classic));
        }

        // 참가자에게 각자 현재 경기에서 보유한 골드를 보낸다.
        private void publishMatchGold(GameSnapshot snapshot) {
            for (Session peer : players()) {
                if (!peer.matchGoldAware) { continue; }
                long balance = snapshot.players().stream().filter(player -> player.playerId().equals(peer.playerId))
                        .findFirst().map(GameSnapshot.Player::gold).orElse(0L);
                if (balance != peer.matchGold) {
                    peer.matchGold = balance;
                    peer.connection.send("MATCH_GOLD|" + id + "|" + balance);
                }
            }
        }

        // 방 참가자와 관전자의 닉네임 및 표시 정보를 보낸다.
        private void sendNames() {
            Map<String, AccountProfile> names = new LinkedHashMap<>();
            sessions.values().stream().filter(peer -> peer.room == this)
                    .forEach(peer -> names.put(peer.participantId(), peer.profile));
            reservations.values().stream().filter(away -> away.room == this)
                    .forEach(away -> names.put(away.playerId, away.profile));
            if (names.isEmpty()) { return; }
            String prefix = "NAMES|" + id + "|";
            String plain = prefix + names.entrySet().stream().map(entry -> entry.getKey() + ":"
                    + RoomCodec.encoded(entry.getValue().nickname())).collect(Collectors.joining(","));
            String tagged = prefix + names.entrySet().stream().map(entry -> entry.getKey() + ":"
                    + RoomCodec.profile(entry.getValue())).collect(Collectors.joining(","));
            List<String> styles = new ArrayList<>();
            sessions.values().stream().filter(peer -> peer.room == this)
                    .forEach(peer -> styles.add(peer.participantId() + ":" + peer.honors.encode()));
            reservations.values().stream().filter(away -> away.room == this)
                    .forEach(away -> styles.add(away.playerId + ":" + away.honors.encode()));
            String honors = "HONORS|" + id + "|" + String.join(",", styles);
            sessions.values().stream().filter(peer -> peer.room == this && peer.profileAware).forEach(peer -> {
                if (peer.honorsAware) { peer.connection.send(honors); }
                peer.connection.send(peer.profileTags ? tagged : plain);
            });
        }

        // 방 사용자에게 이름과 장착 외형을 보낸다.
        private void sendOutfits() {
            sendNames();
            List<Session> peers = sessions.values().stream().filter(peer -> peer.room == this).toList();
            List<Reservation> away = reservations.values().stream().filter(reservation -> reservation.room == this).toList();
            for (Session peer : peers) {
                if (!peer.wardrobeAware) { continue; }
                // 재접속을 기다리는 참가자의 외형도 유지해야 남은 화면에서 기본 외형으로 바뀌지 않는다.
                List<String> roster = new ArrayList<>();
                peers.stream().filter(member -> !member.spectator).forEach(member ->
                        roster.add(member.playerId + ":" + RoomCodec.outfit(member.outfit, peer.wardrobeFormat)));
                away.forEach(reservation ->
                        roster.add(reservation.playerId + ":" + RoomCodec.outfit(reservation.outfit, peer.wardrobeFormat)));
                // 참가자가 모두 나간 방의 관전자에게 빈 명단을 보내지 않는다. 관전은 이번 틱에 종료된다.
                if (roster.isEmpty()) { continue; }
                peer.connection.send("OUTFITS|" + id + "|" + roster.stream().sorted().collect(Collectors.joining(",")));
            }
        }

        // 재접속을 기다리는 참가자와 남은 유예 시간으로 프레임을 만든다.
        private String presenceFrame() {
            List<RoomCodec.Away> away = reservations.values().stream().filter(reservation -> reservation.room == this)
                    .map(reservation -> new RoomCodec.Away(reservation.playerId,
                            (int) Math.ceil(Math.max(0, reservation.deadline - serviceTick) / (double) TICKS_PER_SECOND)))
                    .sorted(java.util.Comparator.comparing(RoomCodec.Away::playerId)).toList();
            return RoomCodec.presenceFrame(id, away);
        }

        // 재접속 상태 알림을 지원하는 방 세션에 보낸다.
        private void sendPresence() {
            String frame = presenceFrame();
            sessions.values().stream().filter(peer -> peer.room == this && peer.teamAware)
                    .forEach(peer -> peer.connection.send(frame));
        }

        // 모든 관전자를 퇴장시키고 관전 종료를 알린다.
        private void closeSpectators() {
            for (Session spectator : spectators()) {
                spectator.leaveRoom();
                spectator.connection.send("SPECTATE_END|" + id);
            }
        }

        // 현재 방과 경기의 상태를 동기화할 세션에 다시 보낸다.
        private void replay(Session peer) {
            var connection = peer.connection;
            connection.send(RoomCodec.lobby(lobby));
            // 같은 번호를 새 계정이 이어받았으면 이전 경기의 캐릭터와 결과를 새 사람으로 표시하지 않는다.
            if (latestSnapshot != null && !failed && players().stream().allMatch(player ->
                    player.account.equals(accountsByPlayer.get(player.playerId)))) {
                for (MatchLedger.Entry entry : ledger.entries()) { connection.send(entry.frame()); }
                connection.send(RoomCodec.snapshot(latestSnapshot, peer.inventory, peer.drops));
            }
        }
    }

    /** 끊긴 세션이 남긴 경기 자리와, 같은 클라이언트가 이어받을 때 필요한 기능 협상 결과. */
    private final class Reservation {
        private final AccountProfile profile;
        private final Honors honors;
        private final boolean honorsAware;
        private final boolean drops;
        private final Codex book;
        private final boolean profileAware;
        private final boolean profileTags;
        private final String account;
        private final HostedRoom room;
        private final String playerId;
        private final String runtimeSession;
        private final String ticket;
        private final long deadline;
        private final PlayerOutfit outfit;
        private final boolean shopAware;
        private final boolean wardrobeAware;
        private final RoomCodec.WardrobeFormat wardrobeFormat;
        private final boolean matchGoldAware;

        // 끊어진 세션의 경기 자리와 협상한 기능을 보관한다.
        private Reservation(Session session, HostedRoom room, long deadline) {
            profile = session.profile;
            honors = session.honors;
            honorsAware = session.honorsAware;
            drops = session.drops;
            book = session.book;
            profileAware = session.profileAware;
            profileTags = session.profileTags;
            account = session.account;
            this.room = room;
            playerId = session.playerId;
            runtimeSession = session.id;
            ticket = session.ticket;
            this.deadline = deadline;
            outfit = session.outfit;
            shopAware = session.shopAware;
            wardrobeAware = session.wardrobeAware;
            wardrobeFormat = session.wardrobeFormat;
            matchGoldAware = session.matchGoldAware;
        }

        // 재접속한 세션에 기존 프로필과 기능 설정을 복원한다.
        private void restoreCapabilities(Session session) {
            session.profile = profile;
            session.honors = honors;
            session.honorsAware = honorsAware;
            session.drops = drops;
            session.book = book;
            session.profileAware = profileAware;
            session.profileTags = profileTags;
            session.shopAware = shopAware;
            session.wardrobeAware = wardrobeAware;
            session.wardrobeFormat = wardrobeFormat;
            session.matchGoldAware = matchGoldAware;
        }
    }

    private final class Session {
        private final String id = UUID.randomUUID().toString().replace("-", "");
        private final RateLimiter authAttempts = new RateLimiter(4, 1);
        private final RateLimiter chatAttempts = new RateLimiter(5, 2);
        private final RateLimiter signalAttempts = new RateLimiter(4, 2);
        private final ServerReceiver connection;
        private volatile boolean disconnected;
        private long lastRequest;
        private AccountProfile profile;
        private Honors honors = Honors.NONE;
        private boolean honorsAware;
        private boolean drops;
        private Codex book;
        private boolean profileAware;
        private boolean profileTags;
        private String account;
        private String playerId;
        private String spectatorId;
        private boolean spectator;
        private HostedRoom room;
        private boolean synced;
        /** 재접속 직후. SYNC로 원장 전체를 다시 받기 전에는 이후 경기 프레임을 보내지 않는다. */
        private boolean awaitingReplay;
        private boolean inventory;
        private boolean chatEnabled;
        private boolean teamAware;
        private boolean shopAware;
        private boolean wardrobeAware;
        private RoomCodec.WardrobeFormat wardrobeFormat = RoomCodec.WardrobeFormat.LEGACY;
        private boolean matchGoldAware;
        private long matchGold;
        /** RESUME에서 발급한 재접속 티켓. 이 값이 있는 클라이언트만 진행 중 경기 자리를 유예받는다. */
        private String ticket;
        private PlayerOutfit outfit = PlayerOutfit.DEFAULT;

        // 세션에 사용할 서버 연결을 보관한다.
        private Session(ServerReceiver connection) { this.connection = connection; }
        // 세션을 방 참가자로 등록하고 방별 기능 상태를 초기화한다.
        private void enterRoom(HostedRoom joined, String joinedPlayerId) {
            room = joined;
            playerId = joinedPlayerId;
            spectator = false;
            spectatorId = null;
            resetRoomState();
        }
        // 세션을 관전자로 등록하고 방별 기능 상태를 초기화한다.
        private void enterSpectator(HostedRoom watched, String id) {
            room = watched;
            playerId = null;
            spectator = true;
            spectatorId = RoomCodec.spectator(id);
            resetRoomState();
        }
        // 세션의 방과 관전 연결을 해제한다.
        private void leaveRoom() {
            room = null;
            spectator = false;
            spectatorId = null;
        }
        // 동기화, 채팅, 팀 기능 등 방별 상태를 초기화한다.
        private void resetRoomState() {
            synced = false;
            awaitingReplay = false;
            inventory = false;
            chatEnabled = false;
            teamAware = false;
            matchGold = 0;
        }
        // 세션 역할에 맞는 참가자 또는 관전자 ID를 반환한다.
        private String participantId() { return spectator ? spectatorId : playerId; }
        // 추가 값 없이 요청 결과를 보낸다.
        private void result(long request, String status) { result(request, status, ""); }
        // 요청 번호, 결과 상태, 추가 값을 연결에 보낸다.
        private void result(long request, String status, String value) {
            connection.send(RoomCodec.result(request, status, value));
        }
    }
}
