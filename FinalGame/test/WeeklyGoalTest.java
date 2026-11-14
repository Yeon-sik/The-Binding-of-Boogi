import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import javax.net.ssl.SSLSocket;

public final class WeeklyGoalTest {
    private static final String PASSWORD = "암호|test2026";
    private record Endpoint(int port, String fingerprint) { }

    public static void main(String[] args) throws Exception {
        codecAndLedger();
        System.out.println("[PASS] v7 codec, canonical hash, duplicate, gap, tamper and checkpoint checks");
        Path work = Path.of(args[0]).toAbsolutePath();
        Path logFile = work.resolve("v7-server.log");
        Endpoint endpoint;
        String account;
        Process server = startServer(work, logFile);
        try {
            endpoint = awaitStartup(server, logFile);
            rejectOldVersion(endpoint);
            account = flow(endpoint, work.resolve("accounts/accounts.db"));
            quitServer(server);
        } finally {
            if (server.isAlive()) { server.destroyForcibly(); server.waitFor(5, TimeUnit.SECONDS); }
        }
        Path restartLog = work.resolve("v7-restarted-server.log");
        Process restarted = startServer(work, restartLog);
        try {
            Endpoint afterRestart = awaitStartup(restarted, restartLog);
            check(endpoint.fingerprint().equals(afterRestart.fingerprint()), "TLS pin survives the process restart");
            try (Client client = new Client(afterRestart)) {
                check(account.equals(client.credentials("LOGIN", "first_user", "OK")),
                        "login without signing up again returns the same account ID");
                client.credentials("SIGNUP", "duplicate_user", "ACCOUNT_EXISTS");
            }
            check(sqlNumber(work.resolve("accounts/accounts.db"),
                    "SELECT gold FROM account_assets WHERE account_id='" + account + "'") == 10,
                    "earned gold survives a fresh server process without duplicate credit");
            quitServer(restarted);
        } finally {
            if (restarted.isAlive()) { restarted.destroyForcibly(); restarted.waitFor(5, TimeUnit.SECONDS); }
        }
        System.out.println("[PASS] SQLite account ID and TLS fingerprint survive a fresh server process");
        System.out.println("ALL WEEKLY GOAL TESTS PASSED (MVP game, pinned TLS, headless clients)");
    }

    private static Process startServer(Path work, Path log) throws IOException {
        return ProtocolTestSupport.launch(log, Map.of(
                "NETWORK_GAME_PROTOCOL_VERSION", RoomCodec.VERSION, "NETWORK_GAME_DATA_DIR", work.toString()),
                List.of("-Djava.awt.headless=true"), "GameServer", "--port", "0", "--max-clients", "4");
    }

    private static void quitServer(Process server) throws IOException, InterruptedException {
        server.getOutputStream().write("quit\n".getBytes(StandardCharsets.UTF_8));
        server.getOutputStream().flush();
        check(server.waitFor(5, TimeUnit.SECONDS) && server.exitValue() == 0, "v7 server process shuts down cleanly");
    }

    private static Endpoint awaitStartup(Process server, Path logFile) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        String log;
        do {
            log = Files.readString(logFile, StandardCharsets.UTF_8);
            if (log.lines().anyMatch("REQUIRE_PERSISTENT_IDENTITY=false"::equals)) {
                check(log.lines().anyMatch(("PROTOCOL_VERSION=" + RoomCodec.VERSION)::equals), "server process selects v7");
                check(log.lines().anyMatch(("RULES_VERSION=" + MvpGameModule.PLAN.rulesVersion())::equals),
                        "server process reports the integrated MVP rules");
                int port = Integer.parseInt(logValue(log, "LISTEN_PORT="));
                String fingerprint = ContractIds.sha256(logValue(log, "SERVER_FINGERPRINT="), "server fingerprint");
                System.out.println("[PASS] GameServer main starts v7 and publishes its TLS endpoint");
                return new Endpoint(port, fingerprint);
            }
            check(server.isAlive(), "v7 server exited during startup: " + log);
            Thread.sleep(30);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("v7 server startup timed out: " + log);
    }

    private static String logValue(String log, String prefix) {
        return log.lines().filter(line -> line.startsWith(prefix)).findFirst().orElseThrow().substring(prefix.length());
    }

    private static String flow(Endpoint server, Path database) throws Exception {
        try (Client one = new Client(server); Client two = new Client(server); Client other = new Client(server)) {
            check(!one.sessionId.equals(two.sessionId), "same PC receives separate sessions");
            one.request("LIST_ROOMS", "", "NOT_AUTHENTICATED");
            one.request("CREATE_ROOM", "|" + RoomCodec.base64("로그인 전 방".getBytes(StandardCharsets.UTF_8)), "NOT_AUTHENTICATED");
            one.sendCredentials("SIGNUP", "duplicate_user");
            two.sendCredentials("SIGNUP", "duplicate_user");
            String firstSignup = one.awaitResult()[2];
            String secondSignup = two.awaitResult()[2];
            check(List.of(firstSignup, secondSignup).containsAll(List.of("OK", "ACCOUNT_EXISTS")),
                    "two overlapping signups for one username create exactly one account");
            one.credentials("SIGNUP", "first_user", "OK");
            two.credentials("SIGNUP", "second_user", "OK");
            String account = one.credentials("LOGIN", "first_user", "OK");
            check(!account.equals(two.credentials("LOGIN", "second_user", "OK")), "separate account IDs");
            other.credentials("LOGIN", "first_user", "ALREADY_LOGGED_IN");
            other.credentials("SIGNUP", "third_user", "OK");
            other.credentials("LOGIN", "third_user", "OK");
            check(RoomCodec.roomList(one.request("LIST_ROOMS", "", "OK")).equals(List.of(
                    new RoomCodec.RoomInfo("R1", "기본 방 1", 0, LobbySnapshot.Phase.WAITING),
                    new RoomCodec.RoomInfo("R2", "기본 방 2", 0, LobbySnapshot.Phase.WAITING))), "room list");

            one.join("R1");
            two.join("R1");
            other.join("R2");
            other.request("SET_READY", "|R1|1", "NOT_MEMBER");
            one.request("SET_READY", "|R1|1", "OK");
            one.request("SET_READY", "|R1|0", "OK");
            two.request("SET_READY", "|R1|1", "OK");
            two.request("SYNC_REQUEST", "|R1", "OK");
            check(two.view == null, "only one ready does not start a match");
            one.request("SET_READY", "|R1|1", "OK");
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 1));
            two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 1));
            String match = one.view.matchId();
            check(match.equals(two.view.matchId()), "clients agree on match ID");
            one.request("SYNC_REQUEST", "|R1", "OK");
            check(one.count(GameDomainEvent.MatchStarted.class) == 1, "sync does not apply duplicate events");
            other.leave();
            other.request("JOIN_ROOM", "|R1", "ROOM_PLAYING");
            other.join("R2");

            one.collectGold();
            one.finishStage();
            one.await(() -> one.hasPhase(GameSnapshot.Phase.TRANSITION, 1));
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_rewards WHERE match_id='" + match + "'") == 1,
                    "stage one reward is durable before stage two");
            check(sqlNumber(database, "SELECT gold FROM account_assets WHERE account_id='" + account + "'") == 0,
                    "stage one reward waits for match settlement");
            System.out.println("[PASS] gold pickup and stage-one checkpoint committed before publication");
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 2));
            check(match.equals(one.view.matchId()), "stage transition keeps match ID");
            one.input("ATTACK", 1, 1, 0); // 이전 스테이지에 대한 요청은 처리되지 않는다.
            two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 2));
            two.collectGold();
            two.finishStage();
            one.await(() -> one.hasPhase(GameSnapshot.Phase.CLEARED, 2));
            two.await(() -> two.hasPhase(GameSnapshot.Phase.CLEARED, 2));
            check(match.equals(two.view.matchId()) && one.count(GameDomainEvent.MonsterKilled.class) == 2
                    && one.count(GameDomainEvent.MatchCleared.class) == 1, "each stage clears once on the same match");
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_rewards WHERE match_id='" + match + "'") == 2,
                    "exactly one gold grant per stage");
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_settlements WHERE match_id='" + match + "' AND gold=10") == 2,
                    "both collectors receive exactly ten gold");
            check(sqlNumber(database, "SELECT gold FROM account_assets WHERE account_id='" + account + "'") == 10,
                    "actual account gold stored");
            one.request("SYNC_REQUEST", "|R1", "ALREADY_SYNCED");
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_settlements WHERE match_id='" + match + "'") == 2,
                    "repeated sync cannot double settlement");
            System.out.println("[PASS] final clear stores two gold grants and two account settlements exactly once");
            other.request("LIST_ROOMS", "", "OK");
            check(other.view == null && other.events.isEmpty(), "other room receives no match or ledger");
            System.out.println("[PASS] signup/login, room selection, two ready players and two-stage clear over TLS");

            two.leave();
            two.join("R1");
            two.request("SYNC_REQUEST", "|R1", "OK");
            check(two.hasPhase(GameSnapshot.Phase.CLEARED, 2) && match.equals(two.view.matchId())
                    && two.count(GameDomainEvent.MonsterKilled.class) == 2, "rejoining replays the whole completed match");
            one.request("SET_READY", "|R1|1", "OK");
            two.request("SET_READY", "|R1|1", "OK");
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 1));
            check(!one.view.matchId().equals(match), "restart creates a new match");
            two.leave();
            one.await(() -> one.hasPhase(GameSnapshot.Phase.ABORTED, 1));
            check(one.count(GameDomainEvent.MatchAborted.class) == 1, "remaining player receives cancellation once");
            System.out.println("[PASS] room isolation, restart and leave cancellation over TLS");
            return account;
        }
    }

    private static long sqlNumber(Path database, String sql) throws Exception {
        try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:file:" +
                database.toAbsolutePath().toString().replace('\\', '/') + "?mode=ro");
                var query = connection.createStatement()) {
            query.execute("PRAGMA busy_timeout=3000");
            try (var row = query.executeQuery(sql)) {
                check(row.next(), "missing DB evidence");
                return row.getLong(1);
            }
        }
    }

    private static void codecAndLedger() {
        MatchLedger.Key key = new MatchLedger.Key("R1", "00000000000000000000000000000001", "stub-1");
        MatchLedger source = new MatchLedger(key);
        var entries = source.append(0, List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2),
                new GameDomainEvent.StageStarted(1, "stage-1")));
        MatchLedger.Entry first = entries.getFirst();
        check(first.previous().equals("3e18db5adef874f4f6b42390b91b200040d090c050224c17fddd77adabc3c8b6"), "genesis fixture");
        check(first.hash().equals("3cba73a16f79aa9043d7a32e09460d6715bcf430a19b9d17eec40d59338b6df8"), "event hash fixture");
        RoomMatchReplica replica = new RoomMatchReplica("R1");
        rejects(() -> replica.accept(entries.getLast()), "gap before first event");
        check(replica.accept(MatchLedger.decode(first.frame())), "wire event accepted");
        check(!replica.accept(first), "duplicate ignored");
        rejects(() -> replica.accept(new MatchLedger.Entry(key, 1, 0,
                new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 3), first.previous(), first.hash())), "changed duplicate");
        MatchLedger.Entry next = entries.getLast();
        rejects(() -> replica.accept(new MatchLedger.Entry(key, 2, 0, new GameDomainEvent.StageStarted(1, "changed"),
                next.previous(), next.hash())), "tampered payload");
        check(replica.accept(next), "correct successor still accepted");

        String longPlayer = "P1234567890123456789";
        var players = List.of(new GameSnapshot.Player(longPlayer, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE),
                new GameSnapshot.Player("P2234567890123456789", Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
        var monsters = IntStream.range(0, RoomCodec.MAX_MONSTERS)
                .mapToObj(i -> new GameSnapshot.Monster("M12345678901234567" + (10 + i), "m".repeat(32), Integer.MIN_VALUE,
                        Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE)).toList();
        var bullets = IntStream.range(0, RoomCodec.MAX_BULLETS)
                .mapToObj(i -> new GameSnapshot.Bullet("B12345678901234567" + (10 + i), longPlayer,
                        Integer.MIN_VALUE, Integer.MIN_VALUE)).toList();
        GameSnapshot game = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, players, monsters, bullets);
        VerifiedSnapshot view = source.checkpoint(game);
        String currentFrame = RoomCodec.snapshot(view);
        check(RoomCodec.snapshot(currentFrame.substring(0, currentFrame.length() - 1)).equals(view),
                "legacy v6 thirteen-field DB checkpoints remain readable");
        var pickupGame = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, players, List.of(), List.of(),
                List.of(new GameSnapshot.Pickup("G1", 240, 114, 10)));
        var pickupView = source.checkpoint(pickupGame);
        check(RoomCodec.snapshot(RoomCodec.snapshot(pickupView)).equals(pickupView), "pickup round trip");
        rejects(() -> RoomCodec.snapshot(RoomCodec.snapshot(pickupView).replace("G1,240,114,10", "G1,240,114,-10")),
                "negative pickup rejected");
        rejects(() -> replica.accept(new VerifiedSnapshot(1, "R1", key.match(), key.rules(), 2, "0".repeat(64), game)),
                "mismatched checkpoint");
        check(replica.accept(RoomCodec.snapshot(RoomCodec.snapshot(view))), "max snapshot fits one frame and verifies");
        check(!replica.accept(source.checkpoint(new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, players, monsters, bullets))),
                "old snapshot does not replace newer state");
        // 무결성 검사만 수행하는 fixture다. 게임 진행 규칙은 수신 테스트의 GameModuleChecker가 확인한다.
        while (source.entries().size() < MatchLedger.MAX_ENTRIES) {
            source.append(1, List.of(new GameDomainEvent.StageCleared(1)));
        }
        List<MatchLedger.Entry> replay = source.entries();
        check(replay.size() + 3 < ServerReceiver.OUTBOUND_CAPACITY, "ledger, lobby, snapshot and reply fit the queue");
        for (MatchLedger.Entry entry : replay) { replica.accept(MatchLedger.decode(entry.frame())); }
        check(replica.accept(source.checkpoint(game)), "full replay produces the same checkpoint");
    }

    private static void rejectOldVersion(Endpoint server) throws Exception {
        try (SSLSocket socket = socket(server); var writer = writer(socket)) {
            writer.write("HELLO|6\n");
            writer.flush();
            check("ERROR|PROTOCOL_MISMATCH".equals(new BoundedLineReader(socket).readLine(5000)), "v6 rejected by v7");
        }
    }

    private static SSLSocket socket(Endpoint server) throws Exception {
        SSLSocket socket = (SSLSocket) NetworkSecurity.clientContext(server.fingerprint()).getSocketFactory().createSocket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", server.port()), 5000);
            socket.setEnabledProtocols(new String[] {"TLSv1.3"});
            socket.setSoTimeout(5000);
            socket.startHandshake();
            return socket;
        } catch (Exception e) {
            socket.close();
            throw e;
        }
    }

    private static BufferedWriter writer(SSLSocket socket) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    private static final class Client implements AutoCloseable {
        private final SSLSocket socket;
        private final BoundedLineReader reader;
        private final BufferedWriter writer;
        private final String sessionId;
        private final List<GameDomainEvent> events = new ArrayList<>();
        private final List<GameDomainEvent> pending = new ArrayList<>();
        private RoomMatchReplica replica;
        private GameModuleChecker progress;
        private VerifiedSnapshot view;
        private String room;
        private String player;
        private String[] reply;
        private long id;

        private Client(Endpoint server) throws Exception {
            socket = socket(server);
            try {
                reader = new BoundedLineReader(socket);
                writer = writer(socket);
                send("HELLO|" + RoomCodec.VERSION);
                String[] welcome = RoomCodec.fields(reader.readLine(5000));
                check(welcome.length == 3 && welcome[0].equals("WELCOME") && welcome[1].equals(RoomCodec.VERSION), "v7 welcome");
                sessionId = ContractIds.uuid(welcome[2], "session ID");
            } catch (Exception | AssertionError e) {
                socket.close();
                throw e;
            }
        }

        private String credentials(String command, String username, String status) throws IOException {
            sendCredentials(command, username);
            return result(status);
        }

        private void sendCredentials(String command, String username) throws IOException {
            send(RoomCodec.credentials(command, ++id, username, PASSWORD));
        }

        private String request(String command, String fields, String status) throws IOException {
            send(command + "|" + ++id + fields);
            return result(status);
        }

        private String result(String status) throws IOException {
            String[] response = awaitResult();
            check(response[2].equals(status), "expected " + status + ", got " + response[2]);
            return response[3];
        }

        private String[] awaitResult() throws IOException {
            reply = null;
            await(() -> reply != null);
            check(Long.parseLong(reply[1]) == id, "result matches request ID");
            return reply;
        }

        private void join(String roomId) throws IOException {
            room = roomId;
            replica = new RoomMatchReplica(roomId);
            view = null;
            events.clear();
            pending.clear();
            progress = null;
            player = ContractIds.player(request("JOIN_ROOM", "|" + roomId, "OK"));
        }

        private void leave() throws IOException {
            request("LEAVE_ROOM", "|" + room, "OK");
            room = null;
            replica = null;
        }

        private void input(String command, int stage, int dx, int dy) throws IOException {
            send(command + "|" + ++id + "|" + room + "|" + view.matchId() + "|" + stage + "|" + dx + "|" + dy);
        }

        private void collectGold() throws IOException {
            int stage = view.game().stageId();
            check(view.game().pickups().size() == 1, "one visible gold object");
            long start = view.game().tick();
            while (!view.game().pickups().isEmpty() && view.game().tick() - start < 60) {
                GameSnapshot game = view.game();
                var self = game.players().stream().filter(p -> p.playerId().equals(player)).findFirst().orElseThrow();
                var gold = game.pickups().getFirst();
                int dx = gold.x() - self.x() - 14, dy = gold.y() - self.y() - 14;
                input("MOVE_INPUT", stage, Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                        Math.abs(dy) > 8 ? Integer.signum(dy) : 0);
                await(() -> view.game().tick() > game.tick());
            }
            input("MOVE_INPUT", stage, 0, 0);
            check(view.game().pickups().isEmpty(), "server confirms pickup disappearance");
        }

        private void finishStage() throws IOException {
            int stage = view.game().stageId();
            long start = view.game().tick();
            long nextShot = start;
            while (hasPhase(GameSnapshot.Phase.RUNNING, stage) && view.game().tick() - start < 240) {
                GameSnapshot game = view.game();
                GameSnapshot.Player self = game.players().stream().filter(p -> p.playerId().equals(player)).findFirst().orElseThrow();
                GameSnapshot.Monster monster = game.monsters().getFirst();
                int dx = monster.x() - (self.x() + MvpGameRules.PLAYER_SIZE / 2);
                int dy = monster.y() - (self.y() + MvpGameRules.PLAYER_SIZE / 2);
                boolean horizontal = Math.abs(dx) >= Math.abs(dy);
                input("MOVE_INPUT", stage, !horizontal && Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                        horizontal && Math.abs(dy) > 8 ? Integer.signum(dy) : 0);
                if (game.tick() >= nextShot) {
                    input("ATTACK", stage, horizontal ? (dx >= 0 ? 1 : -1) : 0, horizontal ? 0 : (dy >= 0 ? 1 : -1));
                    nextShot = game.tick() + MvpGameRules.SHOT_COOLDOWN;
                }
                await(() -> !hasPhase(GameSnapshot.Phase.RUNNING, stage) || view.game().tick() > game.tick());
            }
            check(hasPhase(GameSnapshot.Phase.TRANSITION, stage) || hasPhase(GameSnapshot.Phase.CLEARED, stage),
                    "real projectiles clear stage " + stage);
        }

        private void send(String message) throws IOException {
            writer.write(message);
            writer.write('\n');
            writer.flush();
        }

        private void await(BooleanSupplier done) throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (!done.getAsBoolean()) {
                check(System.nanoTime() < deadline, "timed out awaiting server message");
                String frame = reader.readLine(5000);
                check(frame != null, "connection closed before expected response");
                try {
                    String[] fields = RoomCodec.fields(frame);
                    switch (fields[0]) {
                        case "RESULT" -> reply = fields;
                        case "ROOMS" -> RoomCodec.roomList(fields[1]);
                        case "LOBBY" -> check(RoomCodec.lobby(frame).roomId().equals(room), "foreign lobby");
                        case "EVENT" -> {
                            MatchLedger.Entry event = MatchLedger.decode(frame);
                            if (replica.accept(event)) {
                                events.add(event.event());
                                pending.add(event.event());
                            }
                        }
                        case "SNAPSHOT" -> {
                            VerifiedSnapshot snapshot = RoomCodec.snapshot(frame);
                            if (replica.accept(snapshot)) { applyProgress(snapshot); }
                        }
                        default -> throw new AssertionError("Unexpected frame type: " + fields[0]);
                    }
                } catch (IllegalArgumentException | GameModuleChecker.ContractViolation e) {
                    socket.close();
                    throw e;
                }
            }
        }

        private void applyProgress(VerifiedSnapshot snapshot) {
            GameSnapshot game = snapshot.game();
            List<GameDomainEvent> changes = pending;
            if (!pending.isEmpty() && pending.getFirst() instanceof GameDomainEvent.MatchStarted started) {
                progress = new GameModuleChecker(MvpGameModule.PLAN.setup(room, snapshot.matchId(),
                        started.playerIds(), game.tick()));
                changes = pending.subList(1, pending.size());
            }
            // 초기 동기화에는 여러 틱의 이벤트와 마지막 스냅샷이 함께 올 수 있다.
            progress.afterAdvance(game.tick(), StepResult.accepted(game, changes), game);
            pending.clear();
            view = snapshot;
        }

        private boolean hasPhase(GameSnapshot.Phase phase, int stage) {
            return view != null && view.game().phase() == phase && view.game().stageId() == stage;
        }

        private long count(Class<? extends GameDomainEvent> type) {
            return events.stream().filter(type::isInstance).count();
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    private static void rejects(Runnable attempt, String scenario) {
        try { attempt.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Expected rejection: " + scenario);
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) { throw new AssertionError(scenario); }
    }
}
