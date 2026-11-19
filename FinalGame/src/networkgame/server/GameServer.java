package networkgame.server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import networkgame.ConsoleIO;
import networkgame.game.api.MatchPlan;
import networkgame.game.coop.MvpGameModule;
import networkgame.game.legacy.GameWorld;
import networkgame.game.legacy.MovementInput;
import networkgame.game.legacy.PlayerState;
import networkgame.net.ConnectionSettings;
import networkgame.net.NetworkSecurity;
import networkgame.protocol.GameProtocol;
import networkgame.protocol.RoomCodec;
import networkgame.server.persistence.ServerDatabaseLock;
import networkgame.server.persistence.SqliteMatchStore;
import networkgame.server.persistence.SqliteUserStore;

// 서버 실행 진입점이다. 설정과 TLS 연결을 준비하고 버전에 따라 v5 월드 또는 방 서비스를 실행한다.
public final class GameServer implements AutoCloseable { // 접속자 상태를 관리하고 요청을 검증·배포하는 TLS 서버
    private record Options(InetAddress address, int port, int maxClients) {
        private Options {
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("포트는 0~65535 범위여야 합니다.");
            }
            if (maxClients < 1 || maxClients > GameProtocol.MAX_CLIENTS) {
                throw new IllegalArgumentException("최대 접속 인원은 1~" + GameProtocol.MAX_CLIENTS + "명입니다.");
            }
        }
    }

    private final Map<ServerReceiver, PlayerState> players = new LinkedHashMap<>(); // 연결별 서버 확정 플레이어 상태
    private final Map<ServerReceiver, PlayerState> moveTargets = new LinkedHashMap<>(); // 연결마다 마지막으로 승인한 이동 목표
    private final Map<ServerReceiver, MovementInput> directions = new LinkedHashMap<>(); // 연속 입력과 미처리 짧은 입력
    private final GameWorld world; // v5 전투·원장 모델
    private final RoomService<?> roomService; // 방·계정 실행 경로
    private final GameLoop gameLoop;
    private final Set<ServerReceiver> connections = ConcurrentHashMap.newKeySet(); // 인증 대기자를 포함한 모든 연결
    private final AtomicBoolean closed = new AtomicBoolean(); // 서버 중복 종료를 막는 상태
    private final Semaphore permits; // 인증 대기자를 포함한 동시 연결 허용량
    private final ServerSocket listener; // 지정한 로컬 주소에서 TLS로 감쌀 연결을 받는 소켓
    private final SSLSocketFactory tlsSockets; // 영속 서버 인증서를 사용하는 TLS 소켓 생성기
    private final String fingerprint; // 공개 서버 인증서 SHA-256
    private final java.nio.file.Path identityDirectory; // 실제 로드한 identity 경로
    private final RateLimiter acceptRate = new RateLimiter(32, 8); // TLS 연산에 진입할 새 연결의 전체 속도 제한
    private final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1, task -> { // 인증 대기 연결을 제한 시간에 닫는 감시자
        Thread thread = new Thread(task, "ConnectionDeadline"); // 인증 기한 감시를 수행할 Thread
        thread.setDaemon(true);
        return thread;
    });

    public GameServer(String bindAddress, int port, int maxClients) throws IOException, GeneralSecurityException { // 로컬 주소와 인원 제한을 검증하고 TLS 서버 준비
        this(bindAddress, port, maxClients, ConnectionSettings.identityDirectory());
    }

    public GameServer(String bindAddress, int port, int maxClients, java.nio.file.Path identityDirectory) throws IOException, GeneralSecurityException { // 지정한 TLS identity로 독립적인 서버 실행
        this(bindAddress, port, maxClients, identityDirectory, null);
    }

    public GameServer(String bindAddress, int port, int maxClients, java.nio.file.Path identityDirectory,
            RoomService<?> roomService) throws IOException, GeneralSecurityException {
        this(new Options(localAddress(bindAddress), port, maxClients), identityDirectory, roomService);
    }

    private GameServer(Options options, Path identityDirectory, RoomService<?> roomService)
            throws IOException, GeneralSecurityException {
        this.identityDirectory = ConnectionSettings.validateIdentityDirectory(identityDirectory);
        this.roomService = roomService;
        world = roomService == null ? new GameWorld(this::broadcast) : null;
        gameLoop = new GameLoop(roomService == null ? this::updateGameState : roomService::tick, this::close);
        ServerSocket binding = null; // 생성 도중 실패하면 닫을 소켓
        try {
            NetworkSecurity.Identity identity = NetworkSecurity.createIdentity(this.identityDirectory); // 재시작해도 동일한 서버 identity
            fingerprint = identity.fingerprint();
            permits = new Semaphore(options.maxClients());
            tlsSockets = identity.context().getSocketFactory();
            binding = new ServerSocket();
            listener = binding;
            listener.bind(new InetSocketAddress(options.address(), options.port()), options.maxClients());
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            if (binding != null) { try { binding.close(); } catch (IOException failure) { e.addSuppressed(failure); } }
            throw e;
        }
        deadlines.setRemoveOnCancelPolicy(true);
    }

    // 실행 옵션을 해석해 필요한 저장소와 게임 서버를 열고 서버 주소와 공개 지문을 출력한다.
    public static void main(String[] args) throws IOException, GeneralSecurityException { // 실행 옵션을 읽고 서버 및 공개 인증서 지문을 안내
        ConsoleIO.configure();
        Options options = parseOptions(args); // 명령행에서 선택한 서버 실행 설정
        String version = ConnectionSettings.serverProtocolVersion();
        boolean accountRooms = RoomCodec.supports(version);
        Path identity = ConnectionSettings.identityDirectory();
        Path accountDatabase = accountRooms ? ConnectionSettings.accountDatabase() : null;
        try (ServerDatabaseLock databaseLock = accountRooms ? new ServerDatabaseLock(accountDatabase) : null;
                SqliteUserStore accounts = accountRooms ? new SqliteUserStore(accountDatabase) : null;
                SqliteMatchStore matches = accountRooms ? new SqliteMatchStore(accountDatabase) : null;
                GameServer game = new GameServer(options, identity, accountRooms
                        ? persistentRooms(accounts, matches, databaseLock, version) : null)) {
            Thread shutdown = new Thread(game::close, "ServerShutdown"); // 창 종료와 Ctrl+C에서 연결을 정리할 Thread
            Runtime.getRuntime().addShutdownHook(shutdown);
            try {
                System.out.println("연결 대기 중: " + game.port());
                System.out.println("LISTENING=" + options.address().getHostAddress() + ":" + game.port());
                System.out.println("LISTEN_PORT=" + game.port());
                System.out.println("PROTOCOL_VERSION=" + game.version());
                if (accountRooms) {
                    System.out.println("RULES_VERSION=" + game.roomService.rulesVersion());
                    System.out.println("ACCOUNT_DB=" + accountDatabase);
                }
                System.out.println("SERVER_FINGERPRINT=" + game.fingerprint());
                System.out.println("IDENTITY_DIR=" + game.identityDirectory);
                System.out.println("REQUIRE_PERSISTENT_IDENTITY=" + ConnectionSettings.requirePersistentIdentity());
                System.out.println("최대 " + options.maxClients() + "명 접속 가능. 종료: Ctrl+C");
                ConsoleIO.startShutdownConsole(game::close);
                game.serve();
            } finally {
                try {
                    Runtime.getRuntime().removeShutdownHook(shutdown);
                } catch (IllegalStateException e) {
                }
            }
        }
    }

    private static RoomService<MvpGameModule.State> persistentRooms(SqliteUserStore accounts, SqliteMatchStore matches,
            ServerDatabaseLock databaseLock, String version) {
        databaseLock.requireHeld();
        System.out.println("RECOVERED_MATCHES=" + matches.recover());
        boolean dungeon = RoomCodec.DUNGEON_VERSION.equals(version);
        MvpGameModule module = dungeon ? MvpGameModule.randomRooms() : new MvpGameModule();
        MatchPlan plan = dungeon ? MvpGameModule.RANDOM_PLAN : MvpGameModule.PLAN;
        return new RoomService<>(new AuthService(accounts), module, plan, matches, version);
    }

    public int port() { // 자동 할당을 포함해 실제로 열린 서버 포트 반환
        return listener.getLocalPort();
    }

    public String fingerprint() { return fingerprint; }

    public String version() { return roomService == null ? GameProtocol.VERSION : roomService.version(); }

    // 게임 루프를 먼저 시작하고 들어오는 TCP 연결을 접속별 작업으로 넘긴다.
    public void serve() throws IOException { // 접속 속도와 인원을 제한하며 연결별 수신 Thread 시작
        gameLoop.start();
        long clientId = 1; // 다음 플레이어 ID에 붙일 일련번호
        while (!closed.get()) {
            Socket transport; // TLS 대기까지 강제로 해제할 수 있는 원본 TCP 소켓
            try {
                transport = listener.accept();
            } catch (SocketException e) {
                if (closed.get()) {
                    break;
                }
                throw e;
            }
            if (closed.get() || !acceptRate.allow()) {
                transport.close();
                continue;
            }
            if (!permits.tryAcquire()) {
                transport.close();
                continue;
            }
            long authenticationDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos( // TLS와 프로토콜 handshake을 모두 마쳐야 할 절대 기한
                    GameProtocol.HANDSHAKE_TIMEOUT_MS);
            ServerReceiver service = null; // TLS 구성이 성공하면 생성할 연결별 송수신 담당
            try {
                transport.setTcpNoDelay(true);
                transport.setSoLinger(false, 0);
                SSLSocket socket = (SSLSocket) tlsSockets.createSocket(transport, // 원본 TCP 연결을 암호화 통신으로만 감싸는 소켓
                        transport.getInetAddress().getHostAddress(), transport.getPort(), true);
                service = new ServerReceiver(transport, socket, "P" + clientId++, this, authenticationDeadline);
                connections.add(service);
                socket.setUseClientMode(false);
                socket.setEnabledProtocols(new String[] { "TLSv1.3" });
                service.setDeadline(deadlines.schedule(service::closeConnection,
                        Math.max(0, authenticationDeadline - System.nanoTime()), TimeUnit.NANOSECONDS));
                if (closed.get()) {
                    service.closeConnection();
                }
                new Thread(service, "ClientService-" + service.playerId()).start();
            } catch (IOException | RuntimeException e) {
                if (service != null) {
                    service.closeConnection();
                    connectionFinished(service);
                } else {
                    try {
                        transport.close();
                    } finally {
                        permits.release();
                    }
                }
                if (!closed.get()) {
                    System.out.println("새 연결을 시작하지 못했습니다.");
                }
            }
        }
    }

    void connectionFinished(ServerReceiver client) { // 연결 종료 시 동시 접속 허용량을 정확히 한 번 반환
        if (connections.remove(client)) {
            permits.release();
        }
    }

    synchronized boolean register(ServerReceiver client) { // 서버 종료와 참가 사이 경쟁을 같은 잠금으로 차단
        if (closed.get() || client.isClosed()) {
            return false;
        }
        if (roomService != null) { return roomService.connect(client); }
        int slot = players.size(); // 시작 위치를 계산할 접속 인원 기준 슬롯
        PlayerState player = new PlayerState(client.playerId(), 80 + (slot % 8) * 72, // 새 플레이어의 시작 좌표
                80 + ((slot / 8) % 3) * 100);
        client.send("WELCOME|" + GameProtocol.VERSION + "|" + player.playerId());
        for (PlayerState existing : players.values()) { // 새 접속자에게 알려줄 기존 플레이어 상태
            client.send(existing.message());
        }
        players.put(client, player);
        world.join(player);
        broadcast(player.message());
        world.ledger().replay(client::send);
        broadcast(world.snapshot().message());
        client.send("READY");
        System.out.println("접속됨 " + player.playerId());
        return true;
    }

    synchronized void unregister(ServerReceiver client) { // 접속자를 제거하고 나머지 연결에 퇴장 알림
        if (roomService != null) {
            roomService.disconnect(client);
            return;
        }
        moveTargets.remove(client);
        directions.remove(client);
        if (players.remove(client) != null) {
            String before = world.ledger().state().epoch(); // 퇴장으로 다음 라운드가 시작되는지 확인
            world.leave(client.playerId());
            if (!before.equals(world.ledger().state().epoch())) { moveTargets.clear(); directions.clear(); }
            broadcast("LEFT|" + client.playerId());
            synchronizePositions();
            broadcast(world.snapshot().message());
            System.out.println("통신 종료 " + client.playerId());
        }
    }

    // 프로토콜 버전에 따라 수신한 프레임을 방 서비스 또는 v5 명령 처리에 넘긴다.
    void receive(ServerReceiver client, String message) {
        if (roomService != null) { roomService.receive(client, message); }
        else { receiveLegacy(client, message); }
    }

    private synchronized void receiveLegacy(ServerReceiver client, String message) { // 이동 목표를 검증·보관하고 채팅을 중계
        if (closed.get() || client.isClosed() || !players.containsKey(client)) {
            return;
        }
        if (receiveGameCommand(client, message)) {
            return;
        }
        if (message.startsWith("MOVE|")) {
            String[] fields = message.split("\\|", -1); // 명령·플레이어 ID·좌표로 나눈 요청 필드
            if (fields.length != 4) {
                client.send("ERROR|BAD_FORMAT");
                return;
            }
            if (!client.playerId().equals(fields[1])) {
                client.send("ERROR|PLAYER_MISMATCH");
                return;
            }
            try {
                int x = Integer.parseInt(fields[2]); // 요청한 가로 좌표
                int y = Integer.parseInt(fields[3]); // 요청한 세로 좌표
                if (!GameProtocol.inBounds(x, y)) {
                    client.send("ERROR|OUT_OF_BOUNDS");
                    return;
                }
                if (!world.canMove(client.playerId())) {
                    client.send("ERROR|NOT_PLAYING");
                    return;
                }
                directions.remove(client);
                moveTargets.put(client, new PlayerState(client.playerId(), x, y));
            } catch (NumberFormatException e) {
                client.send("ERROR|BAD_COORDINATE");
            }
        } else if (message.startsWith("CHAT|")) {
            relayChat(client, message.substring(5));
        } else if (!message.contains("|")) {
            relayChat(client, message);
        } else {
            client.send("ERROR|UNKNOWN_COMMAND");
        }
    }

    private boolean receiveGameCommand(ServerReceiver client, String message) { // 전투 명령의 신원·필드 검증 후 원자적으로 반영
        String[] f = message.split("\\|", -1); // 명령과 요청 값
        if (!Set.of("PLAY", "INPUT", "ATTACK", "PICKUP").contains(f[0])) { return false; }
        int length = f[0].equals("PLAY") || f[0].equals("PICKUP") ? 3 : 4; // 명령별 필드 수
        if (f.length != length) { client.send("ERROR|BAD_FORMAT"); return true; }
        if (!client.playerId().equals(f[1])) { client.send("ERROR|PLAYER_MISMATCH"); return true; }
        String error = null; // 승인되지 않은 요청의 오류 코드
        try {
            switch (f[0]) {
                case "PLAY" -> {
                    if (!f[2].equals("0") && !f[2].equals("1")) { throw new IllegalArgumentException(); }
                    String before = world.ledger().state().epoch(); // 시작 여부를 확인할 라운드 ID
                    error = world.ready(f[1], f[2].equals("1"));
                    if (!before.equals(world.ledger().state().epoch())) {
                        moveTargets.clear(); directions.clear();
                        synchronizePositions();
                    }
                    if (error == null) { broadcast(world.snapshot().message()); }
                }
                case "INPUT" -> {
                    int x = Integer.parseInt(f[2]); // 요청한 가로 방향
                    int y = Integer.parseInt(f[3]); // 요청한 세로 방향
                    if (x < -1 || x > 1 || y < -1 || y > 1) { throw new IllegalArgumentException(); }
                    if (!world.canMove(f[1])) { error = "NOT_PLAYING"; }
                    else {
                        moveTargets.remove(client);
                        MovementInput input = directions.computeIfAbsent(client, ignored -> new MovementInput());
                        input.update(x, y, world.tickNumber());
                        if (input.idle()) { directions.remove(client); }
                    }
                }
                case "ATTACK" -> error = world.attack(f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]));
                case "PICKUP" -> {
                    if (!f[2].matches("I[1-9][0-9]{0,2}")) { throw new IllegalArgumentException(); }
                    error = world.pickup(f[1], f[2]);
                    if (error == null) { broadcast(world.snapshot().message()); }
                }
                default -> throw new IllegalStateException();
            }
        } catch (IllegalArgumentException e) { error = "BAD_ARGUMENT"; }
        if (error != null) { client.send("ERROR|" + error); }
        return true;
    }

    private void synchronizePositions() { // 라운드 시작으로 재배치된 좌표를 기존 STATE 경로에도 반영
        for (Map.Entry<ServerReceiver, PlayerState> entry : players.entrySet()) {
            PlayerState position = world.position(entry.getKey().playerId()); // 모델이 확정한 위치
            if (!entry.getValue().equals(position)) {
                moveTargets.remove(entry.getKey());
                directions.remove(entry.getKey());
                entry.setValue(position);
                broadcast(position.message());
            }
        }
    }

    private synchronized void updateGameState() { // 게임 루프에서 이동·전투 상태를 확정하고 순서대로 배포
        if (closed.get()) {
            return;
        }
        for (Map.Entry<ServerReceiver, PlayerState> entry : players.entrySet()) { // 현재 접속자의 서버 확정 상태
            ServerReceiver client = entry.getKey(); // 상태를 갱신할 연결
            if (!world.canMove(client.playerId())) {
                moveTargets.remove(client); directions.remove(client); continue;
            }
            PlayerState target = moveTargets.get(client); // 다음 틱에 반영할 마지막 이동 목표
            MovementInput input = directions.get(client);
            if (input != null) {
                MovementInput.Direction direction = input.nextTick(world.tickNumber());
                if (input.idle()) { directions.remove(client); }
                if (direction != null) {
                    PlayerState current = entry.getValue(); // 방향 입력 기준 위치
                    target = new PlayerState(client.playerId(),
                            Math.clamp(current.x() + direction.x() * GameProtocol.STEP, 0, GameProtocol.WIDTH - GameProtocol.PLAYER_SIZE),
                            Math.clamp(current.y() + direction.y() * GameProtocol.STEP, 0, GameProtocol.HEIGHT - GameProtocol.PLAYER_SIZE));
                }
            }
            if (client.isClosed() || target == null) {
                continue;
            }
            PlayerState before = entry.getValue(); // 이동 전 서버 확정 좌표
            PlayerState after = moveTowards(before, target); // 이번 틱의 거리 제한을 적용한 좌표
            if (after.equals(target)) {
                moveTargets.remove(client);
            }
            if (!after.equals(before)) {
                entry.setValue(after);
                world.position(after);
                broadcast(after.message());
            }
        }
        world.update();
        if (!players.isEmpty()) { broadcast(world.snapshot().message()); } // 매 틱 전송: 정상 주기 20Hz
    }

    private static PlayerState moveTowards(PlayerState current, PlayerState target) { // 대각선을 포함한 이동 거리를 틱당 상한 이내로 제한
        int dx = target.x() - current.x(); // 목표까지 남은 가로 거리
        int dy = target.y() - current.y(); // 목표까지 남은 세로 거리
        double distance = Math.hypot(dx, dy); // 목표까지의 직선 거리
        if (distance <= GameProtocol.MAX_MOVE_PER_TICK) {
            return target;
        }
        double scale = GameProtocol.MAX_MOVE_PER_TICK / distance; // 최대 거리에 맞춘 이동 비율
        int stepX = (int) (dx * scale); // 상한을 넘지 않게 소수 부분을 버린 가로 이동량
        int stepY = (int) (dy * scale); // 상한을 넘지 않게 소수 부분을 버린 세로 이동량
        return new PlayerState(current.playerId(), current.x() + stepX, current.y() + stepY);
    }

    private void relayChat(ServerReceiver client, String text) { // 길이와 제어문자를 검증한 채팅만 중계
        if (text.codePointCount(0, text.length()) > GameProtocol.MAX_CHAT_CHARS
                || text.codePoints().anyMatch(Character::isISOControl)) {
            client.send("ERROR|BAD_CHAT");
            return;
        }
        broadcast("CHAT|" + client.playerId() + "|" + text);
    }

    private void broadcast(String message) { // 모든 접속자의 송신 큐에 같은 메시지 등록
        for (ServerReceiver client : players.keySet()) { // 메시지를 받을 클라이언트 연결
            client.send(message);
        }
    }

    @Override
    public void close() { // 게임 루프와 수신 대기·모든 연결·인증 기한 감시 종료
        if (closed.compareAndSet(false, true)) {
            gameLoop.close();
            try {
                listener.close();
            } catch (IOException e) {
                System.out.println("서버 수신 소켓 정리를 완료하지 못했습니다.");
            }
            for (ServerReceiver client : connections) { // 종료할 인증 대기 및 게임 참여 연결
                client.closeConnection();
            }
            deadlines.shutdownNow();
        }
    }

    private static InetAddress localAddress(String value) throws IOException { // 클라우드용 와일드카드와 실제 로컬 IPv4 허용
        if (value == null || !value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            throw new IllegalArgumentException("바인딩 주소는 이 PC의 숫자 IPv4 주소여야 합니다.");
        }
        String[] fields = value.split("\\."); // 점으로 나눈 IPv4 주소 네 부분
        byte[] bytes = new byte[4]; // DNS 조회 없이 검증할 주소 바이트
        for (int index = 0; index < fields.length; index++) { // IPv4 각 부분의 검사 위치
            int part = Integer.parseInt(fields[index]); // 0~255 범위여야 하는 주소 숫자
            if (part > 255) {
                throw new IllegalArgumentException("올바른 IPv4 주소를 입력하세요.");
            }
            bytes[index] = (byte) part;
        }
        if (value.equals("0.0.0.0")) { return InetAddress.getByAddress(bytes); } // 클라우드 컨테이너의 전체 인터페이스 바인딩
        InetAddress address = InetAddress.getByAddress(bytes); // 검증한 숫자 주소
        boolean virtualLan = Byte.toUnsignedInt(bytes[0]) == 100 // 가상 LAN에서 쓰는 공유 주소 대역 여부
                && Byte.toUnsignedInt(bytes[1]) >= 64 && Byte.toUnsignedInt(bytes[1]) <= 127;
        if (address.isAnyLocalAddress() || address.isMulticastAddress()
                || !(address.isLoopbackAddress() || address.isSiteLocalAddress()
                || address.isLinkLocalAddress() || virtualLan)) {
            throw new IllegalArgumentException("로컬·내부망·가상 LAN 주소만 사용할 수 있습니다.");
        }
        NetworkInterface network = NetworkInterface.getByInetAddress(address); // 이 주소가 실제로 할당된 네트워크 인터페이스
        if (network == null || !network.isUp()) {
            throw new IllegalArgumentException("이 PC에 활성화된 네트워크 주소를 입력하세요.");
        }
        return address;
    }

    private static Options parseOptions(String[] args) throws IOException { // 기존 포트 인자와 명시적인 바인딩·인원 옵션 해석
        boolean persistent = ConnectionSettings.requirePersistentIdentity();
        String bind = persistent ? "0.0.0.0" : "127.0.0.1";
        int port = ConnectionSettings.serverPort(); // 기본 게임 접속 포트
        int maxClients = 8; // 기본 동시 접속 인원
        int index = 0; // 다음에 읽을 명령행 인자 위치
        if (args.length > 0 && !args[0].startsWith("--")) {
            port = Integer.parseInt(args[index++]);
        }
        while (index < args.length) {
            String option = args[index++]; // 처리할 명령행 옵션 이름
            if (index == args.length) {
                throw new IllegalArgumentException("옵션 값이 필요합니다: " + option);
            }
            String value = args[index++]; // 해당 옵션에 지정한 값
            switch (option) {
                case "--bind" -> bind = value;
                case "--port" -> port = Integer.parseInt(value);
                case "--max-clients" -> maxClients = Integer.parseInt(value);
                default -> throw new IllegalArgumentException("지원하지 않는 옵션: " + option);
            }
        }
        // Railway PORT must win even over a stale JVM property or --port argument.
        if (System.getenv("PORT") != null) { port = ConnectionSettings.serverPort(); }
        if (persistent && (!bind.equals("0.0.0.0") || port < 1 || port > 65535)) {
            throw new IllegalArgumentException("Persistent identity mode requires 0.0.0.0 and a listen port from 1 to 65535");
        }
        return new Options(localAddress(bind), port, maxClients);
    }
}
