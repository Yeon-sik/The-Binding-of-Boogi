import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import javax.net.ssl.SSLSocket;

public final class WeeklyGoalTest {
    private static final String PASSWORD = "암호|test2026";
    private record Endpoint(int port, String fingerprint) { }

    public static void main(String[] args) throws Exception {
        if (args.length > 1 && args[1].equals("--gold-rooms")) { defaultGoldenRooms(Path.of(args[0]).toAbsolutePath()); return; }
        if (args.length > 1 && args[1].equals("--items")) { itemMain(Path.of(args[0]).toAbsolutePath()); return; }
        codecAndLedger();
        dungeonCodecAndLedger();
        bossRevisitCheckpoint();
        randomLayoutLedger("mvp-random-rooms-2");
        randomLayoutLedger("mvp-random-rooms-3");
        var blocked = new GameSnapshot.Player("P2", 524, 386, 88, 100);
        check(Client.towardDoor(MvpRoomTemplate.TWO_PILLARS, blocked, MvpDungeonMap.Direction.LEFT)
                .equals(new GameInput.Move(-1,0)), "test player routes around the lower pillar before aligning with the left door");
        randomLayoutLedger("mvp-random-rooms-4");
        randomLayoutLedger("mvp-random-rooms-gold-2");
        randomLayoutLedger(MvpGameModule.RANDOM_PLAN.rulesVersion());
        System.out.println("[PASS] room codec, canonical hash, gap, tamper and dungeon checkpoint checks");
        Path work = Path.of(args[0]).toAbsolutePath();
        Path database = work.resolve("accounts/accounts.db");
        Path logFile = work.resolve("dungeon-server.log");
        Endpoint endpoint;
        String account;
        Process server = startServer(work, logFile);
        try {
            endpoint = awaitStartup(server, logFile);
            rejectOldVersion(endpoint);
            account = flow(endpoint, database);
            quitServer(server);
        } finally {
            if (server.isAlive()) { server.destroyForcibly(); server.waitFor(5, TimeUnit.SECONDS); }
        }
        Path restartLog = work.resolve("dungeon-restarted-server.log");
        Process restarted = startServer(work, restartLog);
        try {
            Endpoint afterRestart = awaitStartup(restarted, restartLog);
            check(endpoint.fingerprint().equals(afterRestart.fingerprint()), "TLS pin survives the process restart");
            try (Client client = new Client(afterRestart)) {
                check(account.equals(client.credentials("LOGIN", "first_user", "OK")),
                        "login without signing up again returns the same account ID");
                client.credentials("SIGNUP", "duplicate_user", "ACCOUNT_EXISTS");
            }
            check(sqlNumber(database, "SELECT COUNT(*) FROM pragma_table_info('account_assets') WHERE name='gold'") == 0,
                    "fresh account DB has no gold balance column");
            check(sqlNumber(database, "SELECT final_clears FROM account_achievements WHERE account_id='" + account + "'") == 1,
                    "clear achievement survives server restart");
            quitServer(restarted);
        } finally {
            if (restarted.isAlive()) { restarted.destroyForcibly(); restarted.waitFor(5, TimeUnit.SECONDS); }
        }
        System.out.println("[PASS] SQLite account ID, achievements and TLS fingerprint survive a fresh server process");
        System.out.println("ALL WEEKLY GOAL TESTS PASSED (random rooms, pinned TLS, SQLite settlement, headless clients)");
    }

    private static void defaultGoldenRooms(Path work) throws Exception {
        Files.createDirectories(work);
        randomLayoutLedger("mvp-random-rooms-gold-2");
        randomLayoutLedger(MvpGameModule.RANDOM_PLAN.rulesVersion());
        Path log = work.resolve("golden-room-server.log");
        Process server = startServer(work, log);
        try {
            var endpoint = awaitStartup(server, log);
            try (Client one = new Client(endpoint); Client two = new Client(endpoint)) {
                for (String command : List.of("SIGNUP", "LOGIN")) {
                    one.credentials(command, "gold_one", "OK"); two.credentials(command, "gold_two", "OK");
                }
                // 실제 클라이언트처럼 도감을 조회해야 서버가 v8 아이템 스냅샷을 보낸다.
                one.request("CODEX_V2", "", "OK"); two.request("CODEX_V2", "", "OK");
                one.join("R1"); two.join("R1");
                one.request("SET_READY", "|R1|1", "OK"); two.request("SET_READY", "|R1|1", "OK");
                one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 1));
                two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 1));
                itemWalk(one, two, "GOLD");
                var choices = one.view.game().itemOffers();
                check(choices.size() == 6 && choices.equals(two.view.game().itemOffers()),
                        "Both default v8 clients see all six golden-room choices");
                Files.writeString(work.resolve("golden-room.frame"), RoomCodec.snapshot(one.view));
                String parent = MvpDungeonView.from(one.view.game()).doors().getFirst().targetRoomId();
                for (Client actor : List.of(one, two)) {
                    Client partner = actor == one ? two : one;
                    var choice = actor.view.game().itemOffers().stream().filter(o -> o.availableTo(actor.player)).findFirst().orElseThrow();
                    check(actor.self(actor.view.game()).hp() > 0 && choice.price() == 0, "A living player can choose a free personal reward");
                    itemMove(actor, partner, choice.x(), choice.y());
                    actor.inputFrom(actor.view, new GameInput.Interact());
                    actor.inputFrom(actor.view, new GameInput.Interact());
                    actor.await(() -> actor.self(actor.view.game()).items().contains(choice.itemId()));
                    itemSync(actor, partner);
                    check(actor.view.game().itemOffers().stream().noneMatch(o -> actor.player.equals(o.ownerPlayerId())),
                            "Duplicate E removes only the actor's remaining choices");
                    var remaining = one.view.game().itemOffers();
                    itemWalk(one, two, parent); itemWalk(one, two, "GOLD");
                    check(one.view.game().itemOffers().equals(remaining), "Revisiting does not respawn claimed v8 rewards");
                }
                check(one.view.game().itemOffers().isEmpty() && two.view.game().itemOffers().isEmpty(),
                        "Both clients agree after each player chooses one reward");
                System.out.println("[PASS] default v8 golden-room TLS: six offers, personal E selection, duplicate input and persistent claims");
            }
            quitServer(server);
        } finally { server.destroyForcibly().waitFor(); }
    }

    private static Process startServer(Path work, Path logFile) throws IOException {
        return startServer(work, logFile, RoomCodec.DUNGEON_VERSION);
    }

    private static Process startServer(Path work, Path logFile, String version) throws IOException {
        return ProtocolTestSupport.launch(logFile, Map.of(
                "NETWORK_GAME_PROTOCOL_VERSION", version, "NETWORK_GAME_DATA_DIR", work.toString()),
                List.of("-Djava.awt.headless=true"), "GameServer", "--port", "0", "--max-clients", "4");
    }

    private static void quitServer(Process server) throws IOException, InterruptedException {
        server.getOutputStream().write("quit\n".getBytes(StandardCharsets.UTF_8));
        server.getOutputStream().flush();
        check(server.waitFor(5, TimeUnit.SECONDS) && server.exitValue() == 0, "server process shuts down cleanly");
    }

    private static Endpoint awaitStartup(Process server, Path logFile) throws Exception {
        return awaitStartup(server, logFile, RoomCodec.DUNGEON_VERSION, MvpGameModule.RANDOM_PLAN);
    }

    private static Endpoint awaitStartup(Process server, Path logFile, String version, MatchPlan plan) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        String log;
        do {
            log = Files.readString(logFile, StandardCharsets.UTF_8);
            if (log.lines().anyMatch("REQUIRE_PERSISTENT_IDENTITY=false"::equals)) {
                check(log.lines().anyMatch(("PROTOCOL_VERSION=" + version)::equals),
                        "server process selects the requested version");
                check(log.lines().anyMatch(("RULES_VERSION=" + plan.rulesVersion())::equals),
                        "server process reports the random-room rules");
                int port = Integer.parseInt(logValue(log, "LISTEN_PORT="));
                String fingerprint = ContractIds.sha256(logValue(log, "SERVER_FINGERPRINT="), "server fingerprint");
                System.out.println("[PASS] GameServer main starts random rooms and publishes its TLS endpoint");
                return new Endpoint(port, fingerprint);
            }
            check(server.isAlive(), "server exited during startup: " + log);
            Thread.sleep(30);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("server startup timed out: " + log);
    }

    private static String logValue(String log, String prefix) {
        return log.lines().filter(line -> line.startsWith(prefix)).findFirst().orElseThrow().substring(prefix.length());
    }

    private static void itemMain(Path work) throws Exception {
        itemCodecChecks();
        Path database = work.resolve("accounts/accounts.db");
        Path log = work.resolve("items-server.log");
        Process server = startServer(work, log, RoomCodec.ITEM_VERSION);
        Endpoint endpoint;
        String account;
        try {
            endpoint = awaitStartup(server, log, RoomCodec.ITEM_VERSION, MvpGameModule.ITEM_PLAN);
            try (var old = socket(endpoint); var output = writer(old)) {
                output.write("HELLO|8\n"); output.flush();
                check("ERROR|PROTOCOL_MISMATCH".equals(new BoundedLineReader(old).readLine(5000)),
                        "Old clients are rejected before receiving an incompatible item snapshot");
            }
            account = itemFlow(endpoint);
            quitServer(server);
        } finally { if (server.isAlive()) { server.destroyForcibly(); server.waitFor(5, TimeUnit.SECONDS); } }
        Process restarted = startServer(work, work.resolve("items-restarted.log"), RoomCodec.ITEM_VERSION);
        try {
            var fresh = awaitStartup(restarted, work.resolve("items-restarted.log"), RoomCodec.ITEM_VERSION, MvpGameModule.ITEM_PLAN);
            check(endpoint.fingerprint().equals(fresh.fingerprint()), "The item server keeps its TLS identity");
            try (Client client = new Client(fresh, RoomCodec.ITEM_VERSION)) {
                check(account.equals(client.credentials("LOGIN", "items_one", "OK")), "Item play does not replace the account");
            }
            check(sqlNumber(database, "SELECT final_clears FROM account_achievements WHERE account_id='" + account + "'") == 1,
                    "The item match settles its clear once");
            try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + database);
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT snapshot FROM matches WHERE rules_version='"
                            + MvpGameModule.ITEM_PLAN.rulesVersion() + "' AND outcome='CLEARED'")) {
                check(rows.next(), "A completed item checkpoint is persisted");
                var stored = RoomCodec.snapshot(rows.getString(1));
                check(stored.game().players().stream().anyMatch(player -> !player.items().isEmpty()),
                        "The durable checkpoint preserves the run inventory without adding account assets");
            }
            quitServer(restarted);
        } finally { if (restarted.isAlive()) { restarted.destroyForcibly(); restarted.waitFor(5, TimeUnit.SECONDS); } }
        System.out.println("ALL ITEM NETWORK TESTS PASSED: pinned TLS, two personal choices, stock and gold, both stages, replay and durable item checkpoints");
    }

    private static void itemCodecChecks() {
        var key = new MatchLedger.Key("R1", "9".repeat(32), MvpGameModule.ITEM_PLAN.rulesVersion());
        var ledger = new MatchLedger(key);
        ledger.append(0, List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2),
                new GameDomainEvent.StageStarted(1, "stage-1", MvpDungeonMap.ITEM_PRACTICE_LAYOUT)));
        var ids = MvpItemCatalog.all().stream().filter(item -> item != MvpItemCatalog.Item.STALE_LUNCH).map(item -> item.id).toList();
        var player = new GameSnapshot.Player("P1", 100, 100, 123, 140, 35, 2, ids, 1);
        var dungeon = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("START", 1), Set.of("START"), Set.of("START"));
        var game = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, List.of(player,
                new GameSnapshot.Player("P2", 140, 100, 100, 100, 10, 0)), List.of(), List.of(), List.of(), dungeon,
                List.of(new GameSnapshot.ItemOffer("I1", "red-pen", 239, 231, 20, "P1")));
        var snapshot = ledger.checkpoint(game);
        String frame = RoomCodec.snapshot(snapshot);
        check(RoomCodec.snapshot(frame).equals(snapshot), "Item inventory, shield, gold and offers round-trip together");
        for (String rules : List.of("mvp-random-rooms-gold-2", MvpGameModule.RANDOM_PLAN.rulesVersion())) {
            var dungeonItems = new VerifiedSnapshot(snapshot.schemaVersion(), snapshot.roomId(), snapshot.matchId(),
                    rules, snapshot.sequence(), snapshot.headHash(), snapshot.game());
            check(RoomCodec.snapshot(RoomCodec.snapshot(dungeonItems)).equals(dungeonItems),
                    "Both previous and current default rules retain item ownership and offers in checkpoints");
        }
        rejects(() -> RoomCodec.snapshot(frame.replace("~red-pen~", "~red-pen~red-pen~")), "duplicate owned item");
        rejects(() -> RoomCodec.snapshot(frame.replace("~red-pen~", "~missing-item~")), "unknown item");
        rejects(() -> RoomCodec.snapshot(frame.replace(",20,P1", ",-1,P1")), "negative offer price");
        var input = RoomCodec.request(RoomCodec.input(1, snapshot, new GameInput.Interact()));
        check(input instanceof RoomCodec.Input request && request.input() instanceof GameInput.Interact,
                "Interaction retains its match, stage and room-visit context");
        for (var entry : ledger.append(1, List.of(new GameDomainEvent.ItemAcquired(1, "P1", "I1", "red-pen", 20),
                new GameDomainEvent.DungeonRoomReset(1, new GameSnapshot.RoomVisit("FIGHT_1", 2))))) {
            check(MatchLedger.decode(entry.frame()).equals(entry), "New item events keep canonical hashes and payloads");
        }
        System.out.println("[PASS] item codec bounds, interaction context and canonical ledger events");
    }

    private static String itemFlow(Endpoint endpoint) throws Exception {
        try (Client one = new Client(endpoint, RoomCodec.ITEM_VERSION); Client two = new Client(endpoint, RoomCodec.ITEM_VERSION)) {
            one.credentials("SIGNUP", "items_one", "OK"); two.credentials("SIGNUP", "items_two", "OK");
            String account = one.credentials("LOGIN", "items_one", "OK"); two.credentials("LOGIN", "items_two", "OK");
            one.join("R1"); two.join("R1");
            one.request("SET_READY", "|R1|1", "OK"); two.request("SET_READY", "|R1|1", "OK");
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 1)); two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 1));
            String match = one.view.matchId();
            for (int stage = 1; stage <= 2; stage++) {
                one.collectGold(); itemSync(one, two);
                itemWalk(one, two, "GOLD");
                var offers = one.view.game().itemOffers();
                check(offers.size() == 6, "The network golden room sends three choices for each participant");
                for (Client actor : List.of(one, two)) {
                    if (actor.self(actor.view.game()).hp() == 0) { continue; }
                    var choice = actor.view.game().itemOffers().stream().filter(o -> o.availableTo(actor.player))
                            .min(java.util.Comparator.comparingInt(o -> itemPreference(o.itemId()))).orElseThrow();
                    itemMove(actor, actor == one ? two : one, choice.x(), choice.y());
                    long count = actor.count(GameDomainEvent.ItemAcquired.class);
                    actor.inputFrom(actor.view, new GameInput.Interact()); actor.inputFrom(actor.view, new GameInput.Interact());
                    actor.await(() -> actor.self(actor.view.game()).items().contains(choice.itemId()));
                    itemSync(actor, actor == one ? two : one);
                    check(actor.count(GameDomainEvent.ItemAcquired.class) == count + 1
                            && actor.view.game().itemOffers().stream().noneMatch(o -> actor.player.equals(o.ownerPlayerId())),
                            "A duplicated network interaction grants exactly one personal choice");
                }
                long acquisitions = one.count(GameDomainEvent.ItemAcquired.class);
                itemWalk(one, two, "START"); itemWalk(one, two, "GOLD");
                check(one.count(GameDomainEvent.ItemAcquired.class) == acquisitions && one.view.game().itemOffers().isEmpty(),
                        "Network revisits do not reroll or respawn claimed choices");
                itemWalk(one, two, "BOSS");
                check(one.view.game().monsters().isEmpty(), "Both network bosses can be defeated with item effects");
                itemWalk(one, two, "SHOP");
                Client buyer = null; GameSnapshot.ItemOffer product = null;
                for (var offer : one.view.game().itemOffers()) {
                    if (offer.itemId().equals("stale-lunch")) { continue; }
                    for (Client candidate : List.of(one, two)) {
                        var player = candidate.self(candidate.view.game());
                        if (player.hp() > 0 && !player.items().contains(offer.itemId()) && player.gold() >= offer.price()) {
                            buyer = candidate; product = offer; break;
                        }
                    }
                    if (buyer != null) { break; }
                }
                check(buyer != null && product != null, "Clear rewards make a real shop purchase affordable");
                final Client shopper = buyer; final GameSnapshot.ItemOffer purchased = product;
                Client partner = shopper == one ? two : one;
                long beforeGold = shopper.self(shopper.view.game()).gold();
                itemMove(shopper, partner, purchased.x(), purchased.y());
                shopper.inputFrom(shopper.view, new GameInput.Interact());
                shopper.await(() -> shopper.self(shopper.view.game()).items().contains(purchased.itemId()));
                itemSync(shopper, partner);
                check(shopper.self(shopper.view.game()).gold() == beforeGold - purchased.price()
                        && partner.view.game().itemOffers().stream().noneMatch(o -> o.entityId().equals(purchased.entityId())),
                        "Both clients see atomic gold spending and sold-out stock");
                for (Client actor : List.of(one, two)) { itemRecover(actor, actor == one ? two : one); }
                System.out.println("[PASS] item floor " + stage + ": personal choices, revisits, boss, stock and potion recovery");
                itemWalk(one, two, "BOSS");
                Client leader = one.self(one.view.game()).hp() > 0 ? one : two;
                leader.useStageExit(); itemSync(leader, leader == one ? two : one);
                if (stage == 1) {
                    one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 2)); two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 2));
                    check(one.view.game().players().stream().anyMatch(p -> !p.items().isEmpty()), "Item ownership survives descent over TLS");
                }
            }
            one.await(() -> one.hasPhase(GameSnapshot.Phase.CLEARED, 2)); two.await(() -> two.hasPhase(GameSnapshot.Phase.CLEARED, 2));
            long count = one.count(GameDomainEvent.ItemAcquired.class);
            check(count >= 6 && match.equals(two.view.matchId()), "Both personal choices and purchases are recorded on the same match");
            two.leave(); two.join("R1"); two.request("SYNC_REQUEST", "|R1", "OK");
            check(two.hasPhase(GameSnapshot.Phase.CLEARED, 2) && two.count(GameDomainEvent.ItemAcquired.class) == count
                    && two.view.game().players().stream().anyMatch(p -> !p.items().isEmpty()), "Ledger replay preserves item acquisition and final inventory");
            return account;
        }
    }

    private static int itemPreference(String id) {
        return switch (MvpItemCatalog.find(id)) {
            case ATTENDANCE_SLIP, WORN_JACKET -> 0;
            case RED_PEN, SCHOLARSHIP, LATE_COFFEE -> 1;
            case LAST_BANDAGE, PRESCRIPTION -> 2;
            case BROKEN_CLOCK, UNDO_KEY -> 9;
            default -> 3;
        };
    }

    private static void itemSync(Client active, Client partner) throws IOException {
        partner.await(() -> partner.view != null && partner.view.game().tick() >= active.view.game().tick());
        check(active.view.game().tick() == partner.view.game().tick()
                && active.view.game().players().equals(partner.view.game().players())
                && active.view.game().itemOffers().equals(partner.view.game().itemOffers()), "Both clients share item state on the same tick");
    }

    private static void itemMove(Client actor, Client partner, int x, int y) throws IOException {
        for (int i = 0; i < 100; i++) {
            var game = actor.view.game(); var player = actor.self(game);
            int dx = x - player.x() - 14, dy = y - player.y() - 14;
            if (Math.abs(dx) <= 9 && Math.abs(dy) <= 9) { break; }
            actor.inputFrom(actor.view, new GameInput.Move(Math.abs(dx) > 9 ? Integer.signum(dx) : 0, Math.abs(dy) > 9 ? Integer.signum(dy) : 0));
            actor.await(() -> actor.view.game().tick() > game.tick()); itemSync(actor, partner);
        }
        actor.inputFrom(actor.view, new GameInput.Move(0, 0));
        long stopped = actor.view.game().tick(); actor.await(() -> actor.view.game().tick() >= stopped + 3); itemSync(actor, partner);
    }

    private static void itemWalk(Client one, Client two, String target) throws IOException {
        var view = MvpDungeonView.from(one.view.game());
        Map<String, String> parents = new HashMap<>(); var queue = new ArrayDeque<String>();
        String start = view.currentRoomId(); parents.put(start, start); queue.add(start);
        while (!parents.containsKey(target)) {
            String room = queue.removeFirst();
            for (String neighbor : view.room(room).exits().values()) { if (parents.putIfAbsent(neighbor, room) == null) { queue.addLast(neighbor); } }
        }
        var route = new ArrayDeque<String>();
        for (String room = target; !room.equals(start); room = parents.get(room)) { route.addFirst(room); }
        for (String next : route) {
            var current = MvpDungeonView.from(one.view.game());
            var direction = current.doors().stream().filter(door -> door.targetRoomId().equals(next)).findFirst().orElseThrow().direction();
            Client leader = one.self(one.view.game()).hp() > 0 ? one : two;
            Client partner = leader == one ? two : one;
            leader.goThrough(direction, next); itemSync(leader, partner);
            var entered = MvpDungeonView.from(leader.view.game());
            if (entered.currentRoom().kind().combat() && !entered.currentRoom().cleared()) {
                leader.finishRoom(partner); itemSync(leader, partner);
            }
        }
    }

    private static void itemRecover(Client actor, Client partner) throws IOException {
        while (actor.self(actor.view.game()).hp() > 0 && actor.self(actor.view.game()).hp() < actor.self(actor.view.game()).maxHp()
                && actor.self(actor.view.game()).gold() >= MvpGameModule.HEAL_PRICE) {
            var size = MvpRoomGrid.sizeOf(actor.view.game()); itemMove(actor, partner, size.centerX(), size.centerY());
            int potions = actor.self(actor.view.game()).potions();
            actor.inputFrom(actor.view, new GameInput.Interact());
            actor.await(() -> actor.self(actor.view.game()).potions() == potions + 1);
            int health = actor.self(actor.view.game()).hp(); actor.inputFrom(actor.view, new GameInput.UsePotion());
            actor.await(() -> actor.self(actor.view.game()).hp() > health); itemSync(actor, partner);
        }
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

            check(one.request("ACHIEVEMENTS", "", "OK").equals("0,0,0"), "new account starts at zero");
            check(two.request("ACHIEVEMENTS", "", "OK").equals("0,0,0"), "teammate starts at zero");
            check(one.request("CODEX_V2", "", "OK").isEmpty() && two.request("CODEX_V2", "", "OK").isEmpty(),
                    "new accounts have no discoveries");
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

            playStage(one, two, other, true, database.getParent().getParent());
            check(one.hasPhase(GameSnapshot.Phase.TRANSITION, 1), "stage one stairs start the transition");
            one.await(() -> one.matchGold == 10);
            check(two.matchGold == 0, "only the collector receives spendable match gold");
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_rewards WHERE match_id='" + match
                    + "' AND (gold<>0 OR items NOT IN ('flawless-vscode=1;','flawless-claude=1;'))") == 0,
                    "match pickups never create persistent rewards");
            check(sqlNumber(database, "SELECT COUNT(*) FROM account_achievements") == 0,
                    "achievements settle after the match");
            check(sqlNumber(database, "SELECT stage_clears FROM matches WHERE match_id='" + match + "'") == 1,
                    "first clear is visible during the run");
            long firstStageKills = one.count(GameDomainEvent.MonsterKilled.class);
            long firstStageRooms = one.count(GameDomainEvent.DungeonRoomCleared.class);
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 2));
            check(match.equals(one.view.matchId()), "stage transition keeps match ID");
            two.await(() -> two.hasPhase(GameSnapshot.Phase.RUNNING, 2));
            check(two.view.game().dungeon().visitedRooms().equals(Set.of("START"))
                    && two.view.game().dungeon().clearedRooms().equals(Set.of("START")), "stage two opens at a new starting room");
            playStage(two, one, other, false, database.getParent().getParent());
            one.await(() -> one.hasPhase(GameSnapshot.Phase.CLEARED, 2));
            two.await(() -> two.hasPhase(GameSnapshot.Phase.CLEARED, 2));
            check(sqlNumber(database, "SELECT stage_clears FROM matches WHERE match_id='" + match + "'") == 2,
                    "both stages count once, including the final stage");
            long clearedRooms = one.count(GameDomainEvent.DungeonRoomCleared.class);
            check(match.equals(two.view.matchId()) && one.count(GameDomainEvent.MonsterKilled.class) == firstStageKills + 4
                    && one.count(GameDomainEvent.DungeonRoomDiscovered.class) == clearedRooms
                    && clearedRooms == firstStageRooms + 5
                    && one.count(GameDomainEvent.MatchCleared.class) == 1, "each stage clears once on the same match");
            one.await(() -> one.matchGold == 0);
            two.await(() -> two.matchGold == 0);
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_settlements WHERE match_id='" + match + "' AND gold=0") == 2,
                    "both accounts settle with zero earned account gold");
            check(one.request("ACHIEVEMENTS", "", "OK").equals("2," + one.killsBy(one.player) + ",1")
                    && two.request("ACHIEVEMENTS", "", "OK").equals("2," + one.killsBy(two.player) + ",1"),
                    "both players receive stage entries and clear, only the killer receives each personal kill");
            long teamKills = one.count(GameDomainEvent.MonsterKilled.class);
            long roomMoves = one.view.game().roomVisit().number() - 2;
            check(roomMoves > clearedRooms - 2, "returning to explored rooms counts as moving again");
            check(one.request("ACHIEVEMENTS_V2", "", "OK").equals("2," + one.killsBy(one.player) + ",1," + teamKills + "," + roomMoves)
                    && two.request("ACHIEVEMENTS_V2", "", "OK").equals("2," + one.killsBy(two.player) + ",1," + teamKills + "," + roomMoves),
                    "both accounts get all team kills and actual room moves");
            other.request("LIST_ROOMS", "", "OK");
            check(other.view == null && other.events.isEmpty(), "other room receives no match or ledger");
            System.out.println("[PASS] two clients share the random map, room templates, revisits and both boss clears over TLS");

            two.leave();
            two.join("R1");
            two.request("SYNC_REQUEST", "|R1", "OK");
            check(two.hasPhase(GameSnapshot.Phase.CLEARED, 2) && match.equals(two.view.matchId())
                    && two.count(GameDomainEvent.DungeonRoomCleared.class) == clearedRooms
                    && two.view.game().dungeon().equals(one.view.game().dungeon()), "rejoining replays the completed map and match");
            check(sqlNumber(database, "SELECT COUNT(*) FROM match_settlements WHERE match_id='" + match + "'") == 2,
                    "replaying the match does not duplicate the reward");
            one.request("SET_READY", "|R1|1", "OK");
            two.request("SET_READY", "|R1|1", "OK");
            one.await(() -> one.hasPhase(GameSnapshot.Phase.RUNNING, 1));
            check(!one.view.matchId().equals(match), "restart creates a new match");
            check(one.matchGold == 0 && two.matchGold == 0, "next match starts with zero gold for both players");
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

    private static void playStage(Client active, Client partner, Client isolated, boolean explore, Path artifacts) throws IOException {
        int stage = active.view.game().stageId();
        MvpDungeonView map = MvpDungeonView.from(active.view.game());
        check(map.rooms().size() >= 4 + 2 * stage && map.rooms().size() <= 5 + 2 * stage
                && map.currentRoomId().equals("START") && active.view.game().monsters().isEmpty()
                && map.doors().stream().allMatch(MvpDungeonView.Door::open), "generated stage begins in a safe starting room");
        syncParty(active, partner, isolated);
        active.collectGold();
        syncParty(active, partner, isolated);
        check(partner.view.game().pickups().isEmpty(), "both clients see the collected gold disappear");
        if (explore) {
            walkTo(active, partner, isolated, "FIGHT_1");
            VerifiedSnapshot firstVisit = active.view;
            walkTo(active, partner, isolated, "START");
            check(active.view.game().pickups().isEmpty(), "leaving and revisiting the starting room does not respawn gold");
            walkTo(active, partner, isolated, "FIGHT_1");
            check(active.view.game().monsters().isEmpty() && active.view.game().dungeon().clearedRooms().contains("FIGHT_1"),
                    "a cleared room stays empty when both players return");
            check(active.view.sequence() == firstVisit.sequence()
                    && active.view.game().dungeon().layout().equals(firstVisit.game().dungeon().layout())
                    && active.view.game().roomVisit().number() == firstVisit.game().roomVisit().number() + 2,
                    "returning keeps the room template and gives a new visit number");
            GameSnapshot returned = active.view.game();
            active.inputFrom(firstVisit, new GameInput.Move(1, 0));
            active.inputFrom(firstVisit, new GameInput.Attack(1, 0));
            active.send("ATTACK|" + ++active.id + "|" + active.room + "|" + active.view.matchId() + "|" + stage + "|1|0");
            active.await(() -> active.view.game().tick() >= returned.tick() + 4);
            check(active.view.game().players().equals(returned.players()) && active.view.game().bullets().isEmpty(),
                    "input from the same room's old visit or with no visit is ignored");
            walkTo(active, partner, isolated, "SHOP");
            walkTo(active, partner, isolated, "GOLD");
            check(active.view.game().dungeon().clearedRooms().containsAll(Set.of("SHOP", "GOLD")), "both special rooms are reachable and safe");
            var choices = active.view.game().itemOffers();
            check(choices.size() == 6 && choices.stream().allMatch(o -> o.price() == 0),
                    "The default v8 golden room sends six free personal rewards over TLS");
            for (Client actor : List.of(active, partner)) {
                check(choices.stream().filter(o -> actor.player.equals(o.ownerPlayerId())).count() == 3,
                        "Each v8 participant has three personal candidates");
            }
            syncParty(active, partner, isolated);
            check(partner.view.game().itemOffers().equals(choices), "Both default clients receive the same golden-room offers");
            String goldenParent = MvpDungeonView.from(active.view.game()).doors().getFirst().targetRoomId();
            walkTo(active, partner, isolated, goldenParent);
            walkTo(active, partner, isolated, "GOLD");
            check(active.view.game().itemOffers().equals(choices), "Default golden-room offers persist through revisits over TLS");
        }
        walkTo(active, partner, isolated, "BOSS");
        active.inputFrom(active.view, new GameInput.Move(0, 0));
        syncParty(active, partner, isolated);
        check(active.view.game().phase() == GameSnapshot.Phase.RUNNING
                && MvpDungeonView.from(active.view.game()).stageExitOpen(active.view.game().phase()),
                "both clients keep playing after the boss and see the unlocked stairs");
        if (explore) {
            long kills = active.count(GameDomainEvent.MonsterKilled.class);
            String previousRoom = MvpDungeonView.from(active.view.game()).doors().getFirst().targetRoomId();
            walkTo(active, partner, isolated, previousRoom);
            walkTo(active, partner, isolated, "BOSS");
            check(active.count(GameDomainEvent.MonsterKilled.class) == kills && active.view.game().monsters().isEmpty(),
                    "both clients can revisit the defeated boss without another spawn or kill");
        }
        Files.writeString(artifacts.resolve("stage-" + stage + "-boss-exit.frame"), RoomCodec.snapshot(active.view));
        GameSnapshot cleared = active.view.game();
        Client exiting = active.self(cleared).hp() > 0 ? active : partner;
        check(exiting.self(cleared).hp() > 0, "a surviving player can take the unlocked stairs");
        check(cleared.itemOffers().size() == 1 && cleared.itemOffers().getFirst().drop(), "boss always leaves one shared drop");
        if (!explore) { exiting.collectDrop(); }
        exiting.useStageExit();
    }

    private static void walkTo(Client active, Client partner, Client isolated, String target) throws IOException {
        MvpDungeonView map = MvpDungeonView.from(active.view.game());
        String start = map.currentRoomId();
        Map<String, String> parents = new HashMap<>();
        ArrayDeque<String> search = new ArrayDeque<>();
        parents.put(start, start);
        search.add(start);
        while (!parents.containsKey(target)) {
            check(!search.isEmpty(), "all generated rooms are reachable");
            String room = search.removeFirst();
            for (String neighbor : map.room(room).exits().values()) {
                if (parents.putIfAbsent(neighbor, room) == null) { search.addLast(neighbor); }
            }
        }
        ArrayDeque<String> route = new ArrayDeque<>();
        for (String room = target; !room.equals(start); room = parents.get(room)) { route.addFirst(room); }
        for (String next : route) {
            MvpDungeonView before = MvpDungeonView.from(active.view.game());
            MvpDungeonMap.Direction direction = before.doors().stream()
                    .filter(door -> door.open() && door.targetRoomId().equals(next)).findFirst().orElseThrow().direction();
            active.goThrough(direction, next);
            syncParty(active, partner, isolated);
            MvpDungeonView entered = MvpDungeonView.from(active.view.game());
            if (entered.currentRoom().kind().combat() && !entered.currentRoom().cleared()) {
                check(!active.view.game().monsters().isEmpty() && entered.doors().stream().noneMatch(MvpDungeonView.Door::open),
                        "the first visit to a combat room locks its doors");
                if (entered.roomVisit() == 2 && next.equals("FIGHT_1")) { observeNyangShot(active, partner); }
                if (next.equals("FIGHT_2")) { observeMonsterMovement(active, partner, MvpGameRules.CHICKEN); }
                if (next.equals("FIGHT_3")) { observeMonsterMovement(active, partner, MvpSangchiMovement.KIND_ID); }
                if (next.equals("BOSS")) { observeBossPatterns(active, partner); }
                if (next.equals("BOSS")) { active.finishRoom(partner); }
                else { active.finishRoom(); }
                syncParty(active, partner, isolated);
            } else {
                check(active.view.game().monsters().isEmpty() && entered.doors().stream().allMatch(MvpDungeonView.Door::open),
                        "a safe or cleared room stays open");
            }
        }
    }

    private static void observeMonsterMovement(Client active, Client partner, String kind) throws IOException {
        GameSnapshot first = active.view.game();
        GameSnapshot.Monster initial = first.monsters().getFirst();
        check(initial.kindId().equals(kind), "the combat room spawns " + kind);
        active.await(() -> !active.view.game().monsters().getFirst().equals(initial));
        GameSnapshot moved = active.view.game();
        partner.await(() -> partner.view.game().tick() >= moved.tick());
        check(moved.tick() == partner.view.game().tick() && moved.monsters().equals(partner.view.game().monsters()),
                "both clients see " + kind + " move on the same tick");
    }

    private static void observeBossPatterns(Client active, Client partner) throws IOException {
        if (active.view.game().monsters().getFirst().kindId().equals(MvpClaudeBossAttack.KIND_ID)) {
            observeClaudePatterns(active, partner);
            return;
        }
        active.inputFrom(active.view, new GameInput.Move(0, 0));
        for (var pattern : MvpVscodeBossAttack.Pattern.values()) {
            positionForBossPattern(active, partner, pattern);
            active.inputFrom(active.view, pattern == MvpVscodeBossAttack.Pattern.CABLE_SWEEP
                    ? new GameInput.Move(-1, 0) : new GameInput.Move(0, 0));
            partner.inputFrom(partner.view, new GameInput.Move(0, 0));
            active.await(() -> active.view.game().monsters().stream().anyMatch(monster -> {
                var time = MvpVscodeBossAttack.timeline(monster.attack());
                return time != null && time.pattern() == pattern && time.elapsed() == pattern.windupTicks();
            }));
            GameSnapshot release = active.view.game();
            var boss = release.monsters().getFirst();
            check(boss.kindId().equals("vscode") && boss.hp() == 400 && boss.maxHp() == 400,
                    "The server spawns the real VS Code boss without placeholder HP");
            if (pattern == MvpVscodeBossAttack.Pattern.ERROR_SHOT) {
                check(release.bullets().stream().filter(shot -> shot.hostile() && shot.ownerId().equals(boss.entityId())
                        && shot.x() == boss.x() && shot.y() == boss.y()).count() == 3,
                        "The server emits three error projectiles together at its release pose");
            } else {
                check(MvpVscodeBossAttack.ground(boss.attack(), boss.x(), boss.y()).stream()
                        .anyMatch(MvpVscodeBossAttack.Ground::damaging), "Ground effects activate on their release pose");
            }
            partner.await(() -> partner.view.game().tick() >= release.tick());
            check(partner.view.game().tick() == release.tick() && partner.view.game().monsters().equals(release.monsters())
                    && partner.view.game().bullets().equals(release.bullets()), "Both clients receive the same boss attack timeline and projectiles");
        }
        System.out.println("[PASS] both TLS clients share position-selected VS Code triple volleys, slams and sweeps");
    }

    private static void observeClaudePatterns(Client active, Client partner) throws IOException {
        for (var wanted : List.of(MvpClaudeBossAttack.Pattern.PAPER, MvpClaudeBossAttack.Pattern.BEAM,
                MvpClaudeBossAttack.Pattern.SLAM_PLUS)) {
            positionForClaudePattern(active, partner, wanted);
            var pattern = MvpClaudeBossAttack.timeline(active.view.game().monsters().getFirst().attack()).pattern();
            for (Client client : List.of(active, partner)) {
                // 패턴이 잠긴 뒤 예고에서 벗어난다. 특히 내려찍기 중앙에 계속 서 있지 않는다.
                client.inputFrom(client.view, pattern.slam()
                        ? new GameInput.Move(1, pattern == MvpClaudeBossAttack.Pattern.SLAM_X ? 0 : -1) : pattern == MvpClaudeBossAttack.Pattern.BEAM
                        ? new GameInput.Move(0, 1) : new GameInput.Move(0, 0));
            }
            int releaseTick = pattern == MvpClaudeBossAttack.Pattern.PAPER ? 18 : 17;
            active.await(() -> {
                var time = MvpClaudeBossAttack.timeline(active.view.game().monsters().getFirst().attack());
                return time != null && time.pattern() == pattern && time.elapsed() == releaseTick;
            });
            GameSnapshot release = active.view.game();
            var boss = release.monsters().getFirst();
            check(boss.kindId().equals("claude") && boss.hp() == 600 && boss.maxHp() == 600,
                    "Stage two spawns the real Claude boss");
            if (pattern == MvpClaudeBossAttack.Pattern.PAPER) {
                check(release.bullets().stream().filter(shot -> shot.hostile() && shot.ownerId().equals(boss.entityId())
                        && Math.abs(shot.x() - boss.x()) <= 24 && Math.abs(shot.y() - boss.y()) <= 6).count() == 3,
                        "Claude emits three notes from the native hand positions");
            } else if (pattern == MvpClaudeBossAttack.Pattern.BEAM) {
                check(MvpClaudeBossAttack.beam(boss.attack(), boss.x(), boss.y()).damaging(),
                        "The eye beam is active at its native firing pose");
            } else {
                check(MvpClaudeBossAttack.pulses(boss.attack(), boss.x(), boss.y()).stream()
                        .anyMatch(MvpClaudeBossAttack.Pulse::damaging), "The center slam activates before the outer rings");
            }
            partner.await(() -> partner.view.game().tick() >= release.tick());
            check(partner.view.game().tick() == release.tick() && partner.view.game().monsters().equals(release.monsters())
                    && partner.view.game().bullets().equals(release.bullets()),
                    "Both clients receive the same Claude attack timeline and projectiles");
        }
        System.out.println("[PASS] both TLS clients share Claude paper volleys, eye beams and delayed slams");
    }

    private static void positionForClaudePattern(Client active, Client partner, MvpClaudeBossAttack.Pattern wanted) throws IOException {
        for (int step = 0; step < 240; step++) {
            GameSnapshot game = active.view.game();
            var boss = game.monsters().getFirst();
            var time = MvpClaudeBossAttack.timeline(boss.attack());
            if (time != null && (time.pattern() == wanted || wanted.slam() && time.pattern().slam()) && time.elapsed() < 4) { return; }
            var size = MvpRoomGrid.sizeOf(game);
            for (Client client : List.of(active, partner)) {
                var player = client.self(game);
                int tx = switch (wanted) {
                    case PAPER -> boss.x() > size.centerX() ? 48 : size.width() - 48;
                    case BEAM -> boss.x() - 250;
                    default -> boss.x() + 40;
                };
                int ty = switch (wanted) {
                    case PAPER -> boss.y() > size.centerY() ? 48 : size.height() - 48;
                    case BEAM -> boss.y() - 60;
                    default -> boss.y() + 120;
                };
                int dx = tx - player.x() - 14, dy = ty - player.y() - 14;
                client.inputFrom(client.view, new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                        Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
            }
            active.await(() -> active.view.game().tick() > game.tick());
            partner.await(() -> partner.view.game().tick() >= active.view.game().tick());
        }
        throw new AssertionError("Could not position TLS players for Claude " + wanted);
    }

    private static void positionForBossPattern(Client active, Client partner, MvpVscodeBossAttack.Pattern wanted) throws IOException {
        for (int step = 0; step < 240; step++) {
            GameSnapshot game = active.view.game();
            var boss = game.monsters().getFirst();
            var time = MvpVscodeBossAttack.timeline(boss.attack());
            if (time != null && time.pattern() == wanted && time.elapsed() < 4) { return; }
            var size = MvpRoomGrid.sizeOf(game);
            for (Client client : List.of(active, partner)) {
                var player = client.self(game);
                int targetX;
                int targetY;
                if (wanted == MvpVscodeBossAttack.Pattern.ERROR_SHOT) {
                    // 두 명 모두 멀리 있어야 가장 가까운 생존자도 원거리 대상이 된다.
                    targetX = boss.x() > size.centerX() ? 48 : size.width() - 48;
                    targetY = boss.y() > size.centerY() ? 48 : size.height() - 48;
                } else if (client == partner) {
                    client.inputFrom(client.view, new GameInput.Move(0, 0));
                    continue;
                } else {
                    targetX = boss.x() - (wanted == MvpVscodeBossAttack.Pattern.CABLE_SLAM ? 156 : 0);
                    targetY = (int) Math.round(MvpVscodeBossAttack.impactY(boss.y())
                            + (wanted == MvpVscodeBossAttack.Pattern.CABLE_SWEEP ? 57 : 0));
                }
                int dx = targetX - player.x() - 14;
                int dy = targetY - player.y() - 14;
                client.inputFrom(client.view, new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                        Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
            }
            active.await(() -> active.view.game().tick() > game.tick());
            partner.await(() -> partner.view.game().tick() >= active.view.game().tick());
        }
        throw new AssertionError("Could not position TLS players for " + wanted);
    }

    private static void syncParty(Client active, Client partner, Client isolated) throws IOException {
        for (Client client : List.of(active, partner, isolated)) { client.send("PING"); }
        VerifiedSnapshot expected = active.view;
        partner.await(() -> partner.view != null && partner.view.game().tick() >= expected.game().tick());
        check(expected.matchId().equals(partner.view.matchId()) && expected.game().stageId() == partner.view.game().stageId()
                && expected.game().dungeon().equals(partner.view.game().dungeon()), "both clients see the same room and minimap");
    }

    private static void observeNyangShot(Client active, Client partner) throws IOException {
        GameSnapshot game = active.view.game();
        long start = game.tick();
        while (game.monsters().getFirst().attack() == null && game.tick() - start < 90) {
            GameSnapshot.Player player = active.self(game);
            var size = MvpRoomGrid.sizeOf(game);
            int dx = size.centerX() - player.x() - MvpGameRules.PLAYER_SIZE / 2;
            int dy = size.centerY() - player.y() - MvpGameRules.PLAYER_SIZE / 2;
            active.inputFrom(active.view, new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                    Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
            long tick = game.tick();
            active.await(() -> active.view.game().tick() > tick);
            game = active.view.game();
        }
        check(game.monsters().getFirst().attack() != null, "the server starts the cat's attack in range");
        active.inputFrom(active.view, new GameInput.Move(0, 0));
        active.await(() -> active.view.game().bullets().stream().anyMatch(GameSnapshot.Bullet::hostile));
        GameSnapshot release = active.view.game();
        partner.await(() -> partner.view.game().tick() >= release.tick());
        check(release.tick() == partner.view.game().tick() && release.monsters().getFirst().attack().frame() == 2
                && release.monsters().equals(partner.view.game().monsters())
                && release.bullets().equals(partner.view.game().bullets()), "both clients receive the same release pose and enemy shot");
        System.out.println("[PASS] both TLS clients receive the cat's firing frame and hostile projectile on the same tick");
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
        Set<String> mapRooms = IntStream.range(0, DungeonLayout.MAX_ROOMS).mapToObj(i -> "room".repeat(7) + "id_" + i)
                .collect(java.util.stream.Collectors.toSet());
        GameSnapshot.Dungeon map = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("room".repeat(7) + "id_0",
                Long.MAX_VALUE), mapRooms, mapRooms);
        VerifiedSnapshot maxDungeon = source.checkpoint(new GameSnapshot(game.tick(), game.phase(), game.stageId(),
                players, monsters, bullets, map));
        check(RoomCodec.snapshot(RoomCodec.snapshot(maxDungeon)).equals(maxDungeon), "maximum dungeon snapshot fits one frame");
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

    private static void dungeonCodecAndLedger() {
        MatchLedger.Key key = new MatchLedger.Key("R1", "00000000000000000000000000000001", MvpGameModule.DUNGEON_PLAN.rulesVersion());
        MatchLedger ledger = new MatchLedger(key);
        GameSnapshot.RoomVisit first = new GameSnapshot.RoomVisit("FIGHT_1", 1);
        GameSnapshot.Dungeon dungeon = GameSnapshot.Dungeon.beginStage(first, null);
        RoomMatchReplica replica = new RoomMatchReplica(key.room());
        for (MatchLedger.Entry entry : ledger.append(0, List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2),
                new GameDomainEvent.StageStarted(1, "stage-1"), new GameDomainEvent.DungeonRoomDiscovered(1, first)))) {
            replica.accept(MatchLedger.decode(entry.frame()));
        }
        GameSnapshot game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(), List.of(), List.of(), dungeon);
        VerifiedSnapshot view = ledger.checkpoint(game);
        String frame = RoomCodec.snapshot(view);
        check(RoomCodec.snapshot(frame).equals(view) && replica.accept(RoomCodec.snapshot(frame)), "room snapshot round trip");
        rejects(() -> RoomCodec.snapshot(frame.replace("FIGHT_1,1,FIGHT_1,", "FIGHT_1,1,FIGHT_1;FIGHT_1,")), "duplicate map room");
        GameSnapshot forged = new GameSnapshot(1, game.phase(), 1, game.players(), game.monsters(), game.bullets(),
                dungeon.clearCurrent());
        rejects(() -> replica.accept(ledger.checkpoint(forged)), "clear state needs a verified room event");
        var skipped = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT_1", 3), dungeon.visitedRooms(), Set.of());
        GameSnapshot forgedVisit = new GameSnapshot(1, game.phase(), 1, game.players(), game.monsters(), game.bullets(), skipped);
        rejects(() -> replica.accept(ledger.checkpoint(forgedVisit)), "room visits cannot skip or repeat the same room");
        RoomCodec.Input input = (RoomCodec.Input) RoomCodec.request(RoomCodec.input(1, view, new GameInput.Move(1, 0)));
        check(input.visit().equals(first) && input.stageId() == 1, "input round trip keeps the room visit");
        rejects(() -> RoomCodec.request(RoomCodec.input(1, view, new GameInput.Move(1, 0)).replace("|FIGHT_1|1", "|FIGHT_1|0")),
                "nonpositive room visit");
        for (var pattern : MvpVscodeBossAttack.Pattern.values()) {
            for (var facing : GameSnapshot.Facing.values()) {
                for (int elapsed = 0; elapsed < pattern.duration; elapsed++) {
                    var attack = new GameSnapshot.MonsterAttack(facing, pattern.ordinal() * 32 + elapsed);
                    var boss = new GameSnapshot.Monster("M1", "vscode", 420, 180, 380, 400, attack);
                    var bossShot = new GameSnapshot.Bullet("B1", "M1", 310, 180, facing);
                    var attacking = ledger.checkpoint(new GameSnapshot(1, game.phase(), 1, game.players(),
                            List.of(boss), List.of(bossShot), dungeon));
                    check(RoomCodec.snapshot(RoomCodec.snapshot(attacking)).equals(attacking),
                            "Existing monster attack fields round-trip every boss pattern, direction and timeline tick");
                }
            }
        }
        for (boolean second : new boolean[] {false, true}) {
            for (var pattern : MvpClaudeBossAttack.Pattern.values()) {
                if (!second && pattern == MvpClaudeBossAttack.Pattern.TRANSFORM) { continue; }
                for (var facing : GameSnapshot.Facing.values()) {
                    for (int elapsed = 0; elapsed < pattern.duration; elapsed++) {
                        var attack = new GameSnapshot.MonsterAttack(facing, (second ? 512 : 0) + pattern.ordinal() * 64 + elapsed);
                        var boss = new GameSnapshot.Monster("M1", "claude", 420, 180, second ? 300 : 600, 600, attack);
                        var note = new GameSnapshot.Bullet("B1", "M1", 310, 180, facing);
                        var attacking = ledger.checkpoint(new GameSnapshot(1, game.phase(), 1, game.players(),
                                List.of(boss), List.of(note), dungeon));
                        check(RoomCodec.snapshot(RoomCodec.snapshot(attacking)).equals(attacking),
                                "Claude phases, directions and native animation ticks round-trip without changing the protocol");
                    }
                }
            }
        }
    }

    private static void bossRevisitCheckpoint() {
        var key = new MatchLedger.Key("R1", "2".repeat(32), MvpGameModule.DUNGEON_PLAN.rulesVersion());
        var ledger = new MatchLedger(key);
        var replica = new RoomMatchReplica(key.room());
        var events = new ArrayList<GameDomainEvent>();
        events.add(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2));
        events.add(new GameDomainEvent.StageStarted(1, "stage-1"));
        for (var visit : List.of(new GameSnapshot.RoomVisit("FIGHT_1", 1), new GameSnapshot.RoomVisit("FIGHT_2", 2),
                new GameSnapshot.RoomVisit("BOSS", 3), new GameSnapshot.RoomVisit("FIGHT_3", 5))) {
            events.add(new GameDomainEvent.DungeonRoomDiscovered(1, visit));
            events.add(new GameDomainEvent.DungeonRoomCleared(1, visit));
        }
        events.add(new GameDomainEvent.StageCleared(1));
        for (var entry : ledger.append(10, events)) { replica.accept(entry); }
        Set<String> rooms = Set.of("FIGHT_1", "FIGHT_2", "FIGHT_3", "BOSS");
        var returned = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("BOSS", 7), rooms, rooms);
        var transition = new GameSnapshot(10, GameSnapshot.Phase.TRANSITION, 1, List.of(), List.of(), List.of(), returned);
        check(replica.accept(ledger.checkpoint(transition)), "a boss exit checkpoint accepts detours and a new boss visit");
        var wrongRoom = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT_2", 8), rooms, rooms);
        rejects(() -> replica.accept(ledger.checkpoint(new GameSnapshot(11, GameSnapshot.Phase.TRANSITION, 1,
                List.of(), List.of(), List.of(), wrongRoom))), "a finished stage must remain in the cleared boss room");
        var nextVisit = new GameSnapshot.RoomVisit("FIGHT_1", 8);
        for (var entry : ledger.append(50, List.of(new GameDomainEvent.StageStarted(2, "stage-2"),
                new GameDomainEvent.DungeonRoomDiscovered(2, nextVisit), new GameDomainEvent.DungeonRoomCleared(2, nextVisit)))) {
            replica.accept(entry);
        }
        var nextDungeon = new GameSnapshot.Dungeon(nextVisit, Set.of("FIGHT_1"), Set.of("FIGHT_1"));
        var next = new GameSnapshot(50, GameSnapshot.Phase.RUNNING, 2, List.of(), List.of(), List.of(), nextDungeon);
        check(replica.accept(ledger.checkpoint(next)), "stage two starts after the actual boss return visit");
        var replay = new RoomMatchReplica(key.room());
        for (var entry : ledger.entries()) { replay.accept(entry); }
        check(replay.accept(ledger.checkpoint(next)), "a durable checkpoint replays without earlier visit snapshots");
        var skipped = new GameSnapshot.Dungeon(new GameSnapshot.RoomVisit("FIGHT_1", 10), Set.of("FIGHT_1"), Set.of("FIGHT_1"));
        rejects(() -> replica.accept(ledger.checkpoint(new GameSnapshot(51, GameSnapshot.Phase.RUNNING, 2,
                List.of(), List.of(), List.of(), skipped))), "live room visits still cannot skip numbers");
    }

    private static void randomLayoutLedger(String rulesVersion) {
        MatchLedger.Key key = new MatchLedger.Key("R1", "00000000000000000000000000000001", rulesVersion);
        MatchLedger ledger = new MatchLedger(key);
        DungeonLayout layout = MvpDungeonMap.generate(1, 27191);
        var first = new GameSnapshot.RoomVisit("START", 1);
        var stage = new GameDomainEvent.StageStarted(1, "stage-1", layout);
        var entries = ledger.append(0, List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2), stage,
                new GameDomainEvent.DungeonRoomDiscovered(1, first), new GameDomainEvent.DungeonRoomCleared(1, first)));
        RoomMatchReplica replica = new RoomMatchReplica(key.room());
        replica.accept(MatchLedger.decode(entries.getFirst().frame()));
        MatchLedger.Entry entry = entries.get(1);
        check(MatchLedger.decode(entry.frame()).event().equals(stage), "stage frame includes coordinates, doors and templates");
        rejects(() -> replica.accept(new MatchLedger.Entry(key, entry.sequence(), entry.tick(),
                new GameDomainEvent.StageStarted(1, "stage-1", MvpDungeonMap.generate(1, 27192)),
                entry.previous(), entry.hash())), "a changed layout fails the event hash check");
        for (MatchLedger.Entry valid : entries.subList(1, entries.size())) { replica.accept(MatchLedger.decode(valid.frame())); }
        var dungeon = GameSnapshot.Dungeon.beginStage(first, null, layout).clearCurrent();
        var game = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1, List.of(), List.of(), List.of(), dungeon);
        VerifiedSnapshot wire = RoomCodec.snapshot(RoomCodec.snapshot(ledger.checkpoint(game)));
        check(wire.game().dungeon().layout() == null && replica.accept(wire)
                && replica.latest().game().equals(game), "the client restores the layout from the verified stage event");
    }

    private static void rejectOldVersion(Endpoint server) throws Exception {
        for (String version : List.of("5", "6", RoomCodec.VERSION)) {
            try (SSLSocket socket = socket(server); var writer = writer(socket)) {
                writer.write("HELLO|" + version + "\n");
                writer.flush();
                check("ERROR|PROTOCOL_MISMATCH".equals(new BoundedLineReader(socket).readLine(5000)), "older clients use their own server version");
            }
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
            this(server, RoomCodec.DUNGEON_VERSION);
        }

        private Client(Endpoint server, String version) throws Exception {
            socket = socket(server);
            try {
                reader = new BoundedLineReader(socket);
                writer = writer(socket);
                send("HELLO|" + version);
                String[] welcome = RoomCodec.fields(reader.readLine(5000));
                check(welcome.length == 3 && welcome[0].equals("WELCOME")
                        && welcome[1].equals(version), "requested protocol welcome");
                sessionId = ContractIds.uuid(welcome[2], "session ID");
            } catch (Exception | AssertionError e) {
                socket.close();
                throw e;
            }
        }

        private String credentials(String command, String username, String status) throws IOException {
            sendCredentials(command, username);
            String value = result(status);
            if (command.equals("LOGIN") && status.equals("OK")) {
                request("RENAME", "|" + RoomCodec.encoded("부기"), "OK");
            }
            return value;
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

        private void inputFrom(VerifiedSnapshot context, GameInput input) throws IOException {
            send(RoomCodec.input(++id, context, input));
        }

        private GameSnapshot.Player self(GameSnapshot game) {
            return game.players().stream().filter(p -> p.playerId().equals(player)).findFirst().orElseThrow();
        }

        private long matchGold;

        private void collectGold() throws IOException {
            check(view.game().pickups().size() == 1, "one visible gold object");
            long start = view.game().tick();
            while (!view.game().pickups().isEmpty() && view.game().tick() - start < 60) {
                GameSnapshot game = view.game();
                var player = self(game);
                var gold = game.pickups().getFirst();
                int dx = gold.x() - player.x() - MvpGameRules.PLAYER_SIZE / 2;
                int dy = gold.y() - player.y() - MvpGameRules.PLAYER_SIZE / 2;
                inputFrom(view, new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                        Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
                await(() -> view.game().tick() > game.tick());
            }
            inputFrom(view, new GameInput.Move(0, 0));
            check(view.game().pickups().isEmpty(), "server confirms pickup disappearance");
        }

        private void finishRoom() throws IOException { finishRoom(null); }

        private void finishRoom(Client companion) throws IOException {
            GameSnapshot.RoomVisit visit = view.game().roomVisit();
            long start = view.game().tick();
            Map<Client, Long> nextShots = new HashMap<>();
            List<Client> attackers = companion == null ? List.of(this) : List.of(this, companion);
            boolean claude = view.game().monsters().getFirst().kindId().equals(MvpClaudeBossAttack.KIND_ID);
            var template = MvpTestNavigation.template(view.game());
            boolean transformation = false, awakened = false;
            while (!view.game().monsters().isEmpty() && view.game().phase() == GameSnapshot.Phase.RUNNING
                    && view.game().tick() - start < (template.label() == null ? 240 : 1200)) {
                GameSnapshot game = view.game();
                GameSnapshot.Monster monster = game.monsters().getFirst();
                if (claude) {
                    var time = MvpClaudeBossAttack.timeline(monster.attack());
                    transformation |= time != null && time.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM;
                    awakened |= time != null && time.phaseTwo() && time.pattern() != MvpClaudeBossAttack.Pattern.TRANSFORM;
                    if (companion != null && time != null && time.phaseTwo()) {
                        companion.await(() -> companion.view.game().tick() >= game.tick());
                        check(companion.view.game().tick() == game.tick() && companion.view.game().monsters().equals(game.monsters()),
                                "Both TLS clients retain the same transformation and awakened state");
                    }
                }
                for (Client attacker : attackers) {
                    GameSnapshot.Player self = attacker.self(game);
                    if (self.hp() == 0) { continue; }
                    if (template.label() != null) {
                        for (var input : MvpTestNavigation.combat(template,self,game.monsters())) {
                            if (input instanceof GameInput.Attack) {
                                if (game.tick() < nextShots.getOrDefault(attacker,start)) { continue; }
                                nextShots.put(attacker,game.tick()+MvpGameRules.SHOT_COOLDOWN);
                            }
                            attacker.inputFrom(attacker.view,input);
                        }
                        continue;
                    }
                    int dx = monster.x() - (self.x() + MvpGameRules.PLAYER_SIZE / 2);
                    int dy = monster.y() - (self.y() + MvpGameRules.PLAYER_SIZE / 2);
                    boolean horizontal = Math.abs(dx) >= Math.abs(dy);
                    int moveX = !horizontal && Math.abs(dx) > 8 ? Integer.signum(dx) : 0;
                    int moveY = horizontal && Math.abs(dy) > 8 ? Integer.signum(dy) : 0;
                    if (claude && Math.hypot(dx, dy) < 220) {
                        // 직선 조준을 유지하면서 근접 내려찍기 거리 밖으로 물러난다.
                        if (horizontal) { moveX = -Integer.signum(dx); }
                        else { moveY = -Integer.signum(dy); }
                    }
                    attacker.inputFrom(attacker.view, new GameInput.Move(moveX, moveY));
                    if (game.tick() >= nextShots.getOrDefault(attacker, start)) {
                        attacker.inputFrom(attacker.view, new GameInput.Attack(horizontal ? (dx >= 0 ? 1 : -1) : 0,
                                horizontal ? 0 : (dy >= 0 ? 1 : -1)));
                        nextShots.put(attacker, game.tick() + MvpGameRules.SHOT_COOLDOWN);
                    }
                }
                await(() -> view.game().tick() > game.tick());
                if (companion != null) { companion.await(() -> companion.view.game().tick() >= view.game().tick()); }
            }
            check(view.game().roomVisit().equals(visit) && view.game().dungeon().clearedRooms().contains(visit.roomId()),
                    "real projectiles clear room " + visit + ": " + view.game());
            if (claude) {
                check(transformation && awakened, "Both phases run during a real network battle");
                System.out.println("[PASS] both TLS clients share Claude's HP-triggered transformation and awakened phase before defeat");
            }
        }

        private Codex book = Codex.EMPTY;

        private void collectDrop() throws IOException {
            var offer = view.game().itemOffers().getFirst();
            check(!book.entries().containsKey(offer.itemId()), "a visible drop alone is not a discovery");
            long start = view.game().tick();
            while (view.game().tick() - start < 140) {
                var game = view.game();
                var player = self(game);
                int dx = offer.x() - player.x() - 14, dy = offer.y() - player.y() - 14;
                if (Math.hypot(dx,dy) < 40) { break; }
                var template=MvpTestNavigation.template(game);
                inputFrom(view, template.label()==null ? new GameInput.Move(Integer.signum(dx), Integer.signum(dy))
                        : MvpTestNavigation.moveTo(template,self(game),offer.x(),offer.y()));
                await(() -> view.game().tick() > game.tick());
            }
            inputFrom(view, new GameInput.Move(0,0));
            inputFrom(view, new GameInput.Interact());
            await(() -> book.entries().containsKey(offer.itemId()));
            check(view.game().itemOffers().isEmpty() && book.entries().get(offer.itemId()).total() == 1
                    && count(GameDomainEvent.ItemAcquired.class) == 1, "pickup consumes the shared offer and registers once");
        }

        private void useStageExit() throws IOException {
            long start = view.game().tick();
            var size = MvpRoomGrid.sizeOf(view.game());
            while (view.game().phase() == GameSnapshot.Phase.RUNNING && view.game().tick() - start < 180) {
                GameSnapshot game = view.game();
                var player = self(game);
                int dx = MvpStageExit.centerX(size) - player.x() - MvpGameRules.PLAYER_SIZE / 2;
                int dy = MvpStageExit.centerY(size) - player.y() - MvpGameRules.PLAYER_SIZE / 2;
                if (Math.abs(dx) <= 6 && Math.abs(dy) <= 6) { break; }
                inputFrom(view, new GameInput.Move(Math.abs(dx) > 6 ? Integer.signum(dx) : 0,
                        Math.abs(dy) > 6 ? Integer.signum(dy) : 0));
                await(() -> view.game().tick() > game.tick());
            }
            var player = self(view.game());
            check(view.game().phase() == GameSnapshot.Phase.RUNNING && MvpStageExit.inRange(size, player.x(), player.y()),
                    "Walking onto the stairs leaves the network match running");
            inputFrom(view, new GameInput.Move(0, 0));
            inputFrom(view, new GameInput.Interact());
            await(() -> view.game().phase() != GameSnapshot.Phase.RUNNING);
            check(view.game().phase() == GameSnapshot.Phase.TRANSITION || view.game().phase() == GameSnapshot.Phase.CLEARED,
                    "the server advances both players when one interacts with the stairs");
        }

        // 문과 같은 줄로 맞추는 직선 경로에 기둥이 있으면, 먼저 장애물이 없는 중앙 통로 쪽으로 우회한다.
        private static GameInput.Move towardDoor(MvpRoomTemplate template, GameSnapshot.Player player,
                MvpDungeonMap.Direction direction) {
            if (template.label()!=null) {
                var room=MvpRoomGrid.DUNGEON;
                return MvpTestNavigation.moveTo(template,player,
                        direction.dx==0?room.centerX():direction.dx<0?-30:room.width()+30,
                        direction.dy==0?room.centerY():direction.dy<0?-30:room.height()+30);
            }
            int size = MvpGameRules.PLAYER_SIZE;
            int dx = MvpRoomGrid.DUNGEON.centerX() - player.x() - size / 2;
            int dy = MvpRoomGrid.DUNGEON.centerY() - player.y() - size / 2;
            var horizontal = new GameInput.Move(Integer.signum(dx),0);
            var vertical = new GameInput.Move(0,Integer.signum(dy));
            if (direction.dx != 0 && Math.abs(dy) > 10) {
                return template.blocksMovement(player.x(), player.y()+Math.min(0,dy), size, size+Math.abs(dy))
                        ? horizontal : vertical;
            }
            if (direction.dy != 0 && Math.abs(dx) > 10) {
                return template.blocksMovement(player.x()+Math.min(0,dx), player.y(), size+Math.abs(dx), size)
                        ? vertical : horizontal;
            }
            return new GameInput.Move(direction.dx, direction.dy);
        }

        private void goThrough(MvpDungeonMap.Direction direction, String target) throws IOException {
            // 전투 회피 입력을 놓고 다음 방으로 향하는 새 이동을 시작한다.
            inputFrom(view, new GameInput.Move(0,0));
            GameSnapshot.RoomVisit before = view.game().roomVisit();
            long start = view.game().tick();
            while (before.equals(view.game().roomVisit()) && view.game().tick() - start < 600) {
                GameSnapshot game = view.game();
                GameSnapshot.Player self = self(game);
                var room = MvpDungeonView.from(game).currentRoom();
                GameInput.Move move = towardDoor(room.template(), self, direction);
                inputFrom(view, move);
                await(() -> view.game().tick() > game.tick());
            }
            check(view.game().roomVisit().equals(new GameSnapshot.RoomVisit(target, before.number() + 1))
                    && view.game().bullets().isEmpty(), "crossing an open door switches rooms and clears the bullets: " + before + " -> " + target + " at " + view.game());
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
                        case "PONG" -> { }
                        case "MATCH_GOLD" -> {
                            check(fields[1].equals(room), "foreign gold update");
                            matchGold = Long.parseLong(fields[2]);
                        }
                        case "CODEX" -> book = Codex.decode(fields[1]);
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
                            if (replica.accept(snapshot)) { applyProgress(replica.latest()); }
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
                MatchPlan plan = snapshot.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion())
                        ? MvpGameModule.ITEM_PLAN : MvpGameModule.RANDOM_PLAN;
                progress = new GameModuleChecker(plan.setup(room, snapshot.matchId(),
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

        private long killsBy(String playerId) {
            return events.stream().filter(event -> event instanceof GameDomainEvent.MonsterKilled kill
                    && kill.killerPlayerId().equals(playerId)).count();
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
