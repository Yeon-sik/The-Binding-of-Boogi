import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSocket;

/** 실제 SQLite 원자성/중복 처리와 TLS 서버의 계정 연결·퇴장 정산을 검증한다. */
public final class SettlementTest {
    private static final String ACCOUNT_A = "a".repeat(32);
    private static final String ACCOUNT_B = "b".repeat(32);
    private static final Map<String, String> ROSTER = Map.of("P1", ACCOUNT_A, "P2", ACCOUNT_B);
    private static final List<RewardGrant> REWARDS = List.of(
            new RewardGrant("chest-1", "P1", 0, Map.of("potion", 2L)),
            new RewardGrant("chest-2", "P2", 0, Map.of("key", 1L)));

    public static void main(String[] args) throws Exception {
        Path work = Path.of(args[0]);
        if (args.length == 2 && args[1].equals("locked")) {
            try (ServerDatabaseLock lock = new ServerDatabaseLock(work)) { lock.requireHeld(); }
            catch (IOException expected) { Runtime.getRuntime().halt(24); }
            throw new AssertionError("Second server acquired active database");
        }
        if (args.length == 2) { crash(work, args[1]); return; }
        profiles(work.resolve("profiles.db"));
        honors(work.resolve("honors.db"));
        discoveries(work.resolve("codex.db"));
        persistence(work.resolve("store.db"));
        legacyRecovery(work.resolve("legacy.db"));
        achievementMigration(work.resolve("achievement-migration.db"));
        ownership(work);
        recovery(work);
        startupRecovery(work.resolve("main-recovery"));
        network(work.resolve("network.db"), work.resolve("identity"));
        System.out.println("ALL SETTLEMENT TESTS PASSED");
    }

    private static void profiles(Path database) throws Exception {
        sql(database, "CREATE TABLE accounts(account_id TEXT PRIMARY KEY,username TEXT UNIQUE,salt TEXT,password_hash TEXT) STRICT");
        sql(database, "INSERT INTO accounts VALUES ('a','one','salt','hash'),('b','two','salt','hash')");
        String tag;
        try (var users = new SqliteUserStore(database)) {
            AccountProfile first = users.profile("a");
            tag = first.tag();
            check(first.nickname() == null && tag.matches("#[0-9A-Z]{8}"), "legacy first login");
            check(!users.rename("b", "부기").tag().equals(users.rename("a", "부기").tag()), "duplicate names, unique tags");
            rejects(() -> users.rename("a", "  "));
            check(users.rename("a", "새이름").tag().equals(tag), "stable tag on rename");
        }
        try (var users = new SqliteUserStore(database)) {
            check(users.profile("a").equals(new AccountProfile("새이름", tag)), "profile survives restart");
            check(users.find("one").orElseThrow().passwordHash().equals("hash"), "login data preserved");
        }
    }

    private static void ownership(Path work) throws Exception {
        Path database = work.resolve("locked.db");
        try (ServerDatabaseLock lock = new ServerDatabaseLock(database)) {
            lock.requireHeld();
            Process second = ProtocolTestSupport.launch(work.resolve("lock.log"), Map.of(), List.of(),
                    "SettlementTest", database.toString(), "locked");
            check(second.waitFor(10, TimeUnit.SECONDS) && second.exitValue() == 24, "second process refuses active database");
        }
        try (ServerDatabaseLock next = new ServerDatabaseLock(database)) { next.requireHeld(); }
        System.out.println("[PASS] server database ownership blocks accidental recovery of live matches");
    }

    private static void legacyRecovery(Path database) throws Exception {
        seed(database);
        Fixture match = new Fixture();
        try (SqliteMatchStore store = new SqliteMatchStore(database)) {
            match.save(store, List.of());
            match.advance(5, GameSnapshot.Phase.RUNNING);
            match.save(store, REWARDS);
        }
        // v6에 저장되던 13필드 스냅샷과 해당 원본 해시를 재현한다.
        String frame = RoomCodec.snapshot(match.ledger.checkpoint(match.snapshot));
        String legacy = frame.substring(0, frame.lastIndexOf('|'));
        String events = String.join("\n", match.ledger.entries().stream().map(MatchLedger.Entry::frame).toList());
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest((legacy + "\n" + events).getBytes(StandardCharsets.UTF_8)));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
                var update = connection.prepareStatement("UPDATE matches SET snapshot=?,result_hash=?")) {
            update.setString(1, legacy); update.setString(2, hash); update.executeUpdate();
        }
        sql(database, "ALTER TABLE account_assets ADD COLUMN gold INTEGER NOT NULL DEFAULT 0");
        sql(database, "UPDATE account_assets SET gold=17 WHERE account_id='" + ACCOUNT_A + "'");
        String legacyReward = "Reward.v1|" + match.id + "|chest-1|P1|5|30|potion=2;";
        String rewardHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(legacyReward.getBytes(StandardCharsets.UTF_8)));
        sql(database, "UPDATE match_rewards SET gold=30,payload_hash='" + rewardHash + "' WHERE grant_id='chest-1'");
        try (SqliteMatchStore store = new SqliteMatchStore(database)) {
            check(store.recover() == 1 && store.assets(ACCOUNT_A).items().get("potion") == 2, "legacy reward keeps its item");
            check(store.recover() == 0 && store.assets(ACCOUNT_A).items().get("potion") == 2, "legacy recovery remains idempotent");
            check(query(database, "SELECT gold FROM account_assets WHERE account_id='" + ACCOUNT_A + "'") == 17,
                    "historical account balance is untouched during recovery");
        }
        System.out.println("[PASS] v6 durable checkpoint migrates and recovers on v7 exactly once");
    }

    private static void achievementMigration(Path database) throws Exception {
        seed(database);
        sql(database, """
                CREATE TABLE account_achievements (
                    account_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(account_id),
                    stage_entries INTEGER NOT NULL, monster_kills INTEGER NOT NULL, final_clears INTEGER NOT NULL
                ) STRICT
                """);
        sql(database, "INSERT INTO account_achievements VALUES ('" + ACCOUNT_A + "',4,7,2)");
        try (var store = new SqliteMatchStore(database); var reopened = new SqliteMatchStore(database)) {
            var expected = new MatchStore.Achievements(4, 7, 2, 0, 0);
            check(store.achievements(ACCOUNT_A).equals(expected) && reopened.achievements(ACCOUNT_A).equals(expected),
                    "legacy achievements preserve personal counts when team fields are added");
        }
        System.out.println("[PASS] achievement migration preserves legacy counters");
    }

    private static void seed(Path database) throws Exception {
        try (SqliteUserStore users = new SqliteUserStore(database)) {
            users.add(new UserStore.User(ACCOUNT_A, "first_user", "legacy-salt", "legacy-hash"));
            users.add(new UserStore.User(ACCOUNT_B, "second_user", "legacy-salt", "legacy-hash"));
        }
    }

    private static void honors(Path database) throws Exception {
        seed(database);
        var graduate = new Honors(PlayerOutfit.Mark.NONE, Honors.Title.GRADUATE);
        var full = new Honors(PlayerOutfit.Mark.SUN, Honors.Title.GRADUATE);
        try (var store = new SqliteMatchStore(database)) {
            check(!store.equipHonors(ACCOUNT_A, graduate), "locked title refused");
            sql(database, "INSERT INTO account_achievements(account_id,stage_entries,monster_kills,final_clears) VALUES ('"
                    + ACCOUNT_A + "',2,1,1)");
            check(store.equipHonors(ACCOUNT_A, graduate), "existing achievements unlock titles");
            for (int n = 0; n <= Codex.BOOK.size(); n++) {
                if (n > 0) {
                    sql(database, "INSERT INTO discoveries VALUES ('" + ACCOUNT_A + "','"
                            + Codex.BOOK.get(n-1).id() + "',1,1)");
                }
                for (var mark : PlayerOutfit.Mark.values()) {
                    boolean allowed = n >= switch (mark) { case NONE -> 0; case LEAF -> 7; case MOON -> 13; case SUN -> 25; };
                    check(store.equipHonors(ACCOUNT_A, new Honors(mark, Honors.Title.GRADUATE)) == allowed,
                            "server threshold " + mark + " at " + n);
                }
            }
        }
        try (var store = new SqliteMatchStore(database)) {
            check(store.honors(ACCOUNT_A).equals(full) && store.honors(ACCOUNT_B).equals(Honors.NONE), "account isolation and reopen");
            check(store.equipHonors(ACCOUNT_A, Honors.NONE) && store.honors(ACCOUNT_A).equals(Honors.NONE), "remove both decorations");
        }
        System.out.println("[PASS] all codex thresholds, title eligibility and persistent equipment");
    }

    private static void discoveries(Path database) throws Exception {
        seed(database);
        var match = new Fixture();
        var clean = new RewardGrant("clean-M1-P2", "P2", 0, Map.of("flawless-vscode", 1L));
        try (var store = new SqliteMatchStore(database)) {
            match.save(store, List.of());
            match.advance(1, GameSnapshot.Phase.RUNNING);
            match.ledger.append(1, List.of(new GameDomainEvent.MonsterSpawned(1, "M1", "vscode", 30, 30, 400)));
            match.save(store, List.of());
            check(store.codex(ACCOUNT_A).equals(Codex.EMPTY), "spawn does not unlock a page");
            match.advance(2, GameSnapshot.Phase.RUNNING);
            match.ledger.append(2, List.of(new GameDomainEvent.MonsterKilled(1, "M1", "P1"),
                    new GameDomainEvent.ItemAcquired(1, "P1", "I1", "red-pen", 0)));
            match.save(store, List.of(clean));
            match.save(store, List.of(clean));
            check(store.codex(ACCOUNT_A).entries().get("red-pen").total() == 1
                    && !store.codex(ACCOUNT_B).entries().containsKey("red-pen"), "only the collector registers an item");
            match.advance(3, GameSnapshot.Phase.ABORTED);
            match.save(store, List.of());
        }
        for (int pass = 0; pass < 3; pass++) {
            if (pass == 1) { sql(database, "DROP TABLE discoveries"); }
            try (var store = new SqliteMatchStore(database)) {
                var a = store.codex(ACCOUNT_A);
                var b = store.codex(ACCOUNT_B);
                check(a.entries().get("vscode").equals(new Codex.Count(1,0))
                        && b.entries().get("vscode").equals(new Codex.Count(1,1)), "team kill and individual flawless survive migration");
                check(Codex.decode(a.encode()).equals(a) && Codex.decode(b.encode()).equals(b), "codex wire round trip");
            }
        }
        System.out.println("[PASS] account discoveries, replay, recovery and individual flawless credit");
    }

    private static void persistence(Path database) throws Exception {
        seed(database);
        try (SqliteMatchStore store = new SqliteMatchStore(database)) {
            check(store.assets(ACCOUNT_A).items().isEmpty(), "existing accounts receive zero asset rows");
            Fixture match = new Fixture();
            match.save(store, List.of());
            match.advance(5, GameSnapshot.Phase.RUNNING);
            match.save(store, REWARDS);
            match.save(store, REWARDS);
            check(store.assets(ACCOUNT_A).items().isEmpty(), "acquisition is pending until settlement");
            rejects(() -> match.save(store, List.of(new RewardGrant("chest-1", "P1", 0, Map.of("potion", 3L)))));
            rejects(() -> match.save(store, List.of(new RewardGrant("unknown", "P9", 0, Map.of("potion", 1L)))));
            rejects(() -> match.save(store, List.of(new RewardGrant("match-gold", "P1", 10, Map.of()))));
            check(query(database, "SELECT COUNT(*) FROM match_rewards") == 2, "duplicate and invalid rewards do not add rows");
            match.advance(10, GameSnapshot.Phase.CLEARED);
            // 2번째 계정 지급 직전에 오류를 발생시켜 1번째 지급까지 롤백되는지 검사한다.
            sql(database, "CREATE TRIGGER fail_second BEFORE INSERT ON match_settlements WHEN NEW.account_id='"
                    + ACCOUNT_B + "' BEGIN SELECT RAISE(ABORT, 'injected failure'); END");
            rejects(() -> match.save(store, List.of()));
            check(store.assets(ACCOUNT_A).items().isEmpty() && store.assets(ACCOUNT_B).items().isEmpty(), "both balances roll back");
            check(query(database, "SELECT COUNT(*) FROM match_settlements") == 0, "partial settlement rolls back");
            check(store.achievements(ACCOUNT_A).equals(MatchStore.Achievements.EMPTY), "partial achievement rolls back");
            sql(database, "DROP TRIGGER fail_second");
            match.save(store, List.of());
            match.save(store, REWARDS);
            store.abort(match.id, "DUPLICATE_DISCONNECT");
            check(store.assets(ACCOUNT_A).equals(new SqliteMatchStore.Assets(500, Map.of("potion", 2L))), "first balance exactly once");
            check(store.assets(ACCOUNT_B).equals(new SqliteMatchStore.Assets(500, Map.of("key", 1L))), "second balance exactly once");
            check(store.achievements(ACCOUNT_A).finalClears() == 1 && store.achievements(ACCOUNT_B).finalClears() == 1,
                    "retry settles final clear exactly once for both accounts");
            check(query(database, "SELECT COUNT(*) FROM cleared_matches") == 1, "only completed clear appears");
            check(store.stageClears(ACCOUNT_A) == 1 && store.stageClears(ACCOUNT_B) == 1, "one clear per player after retries");
            sql(database, "ALTER TABLE matches DROP COLUMN stage_clears");
            try (var migrated = new SqliteMatchStore(database)) {
                check(migrated.stageClears(ACCOUNT_A) == 1 && migrated.stageClears(ACCOUNT_B) == 1, "old ledger backfill");
            }
            check(store.recover() == 0, "settled match is skipped on restart");
            rejects(() -> match.save(store, List.of(new RewardGrant("late", "P1", 0, Map.of("potion", 1L)))));
            System.out.println("[PASS] migration, acquisition deduplication, conflicting reward refusal, atomic rollback and retry");

            Fixture concurrent = new Fixture();
            concurrent.save(store, REWARDS);
            concurrent.advance(2, GameSnapshot.Phase.FAILED);
            try (SqliteMatchStore second = new SqliteMatchStore(database);
                    var workers = Executors.newFixedThreadPool(2)) {
                CountDownLatch start = new CountDownLatch(1);
                var first = workers.submit(() -> { start.await(); concurrent.save(store, REWARDS); return null; });
                var other = workers.submit(() -> { start.await(); concurrent.save(second, REWARDS); return null; });
                start.countDown();
                first.get(10, TimeUnit.SECONDS);
                other.get(10, TimeUnit.SECONDS);
            }
            check(store.assets(ACCOUNT_A).playMillis() == 600, "concurrent settlement exactly once");
            check(query(database, "SELECT COUNT(*) FROM match_settlements") == 4, "two rows per match");
            check(query(database, "SELECT COUNT(*) FROM cleared_matches") == 1, "failed match excluded from clears");
            System.out.println("[PASS] two SQLite connections settle concurrently without duplicate payments");

            Fixture overflow = new Fixture();
            rejects(() -> overflow.save(store, List.of(new RewardGrant("overflow", "P1", 0, Map.of("potion", Long.MAX_VALUE)))));
            check(store.assets(ACCOUNT_A).items().get("potion") == 4, "overflow leaves existing items intact");
            check(query(database, "SELECT COUNT(*) FROM matches WHERE match_id='" + overflow.id + "'") == 0,
                    "unpayable reward is rejected before becoming durable");
        }
        try (SqliteMatchStore reopened = new SqliteMatchStore(database)) {
            check(reopened.recover() == 0 && reopened.assets(ACCOUNT_A).items().get("potion") == 4, "reopen keeps committed assets");
        }
    }

    private static void recovery(Path work) throws Exception {
        for (String mode : List.of("after-save", "after-settle", "during-transaction")) {
            Path database = work.resolve(mode + ".db");
            Process process = ProtocolTestSupport.launch(work.resolve(mode + ".log"), Map.of(), List.of(),
                    "SettlementTest", database.toString(), mode);
            check(process.waitFor(20, TimeUnit.SECONDS), "crash child finished");
            check(process.exitValue() == 23, "child halted without closing stores");
            try (SqliteMatchStore store = new SqliteMatchStore(database)) {
                check(store.recover() == (mode.equals("after-settle") ? 0 : 1), "recover only unsettled matches");
                check(store.assets(ACCOUNT_A).equals(new SqliteMatchStore.Assets(350, Map.of("potion", 2L))), "recovered first assets");
                check(store.assets(ACCOUNT_B).items().get("key") == 1, "recovered second assets");
                check(store.recover() == 0, "recovery is idempotent");
                check(query(database, "SELECT COUNT(*) FROM match_settlements") == 2, "exactly two recovered settlements");
                check(query(database, "SELECT COUNT(*) FROM cleared_matches") == (mode.equals("after-settle") ? 1 : 0), "crash is not a clear");
            }
        }
        System.out.println("[PASS] abrupt process halt before/after settlement and during an uncommitted transaction");
    }

    private static void crash(Path database, String mode) throws Exception {
        seed(database);
        SqliteMatchStore store = new SqliteMatchStore(database);
        Fixture match = new Fixture();
        match.save(store, List.of());
        match.advance(mode.equals("after-settle") ? 6 : 7, GameSnapshot.Phase.RUNNING);
        match.save(store, REWARDS);
        if (mode.equals("after-settle")) {
            match.advance(7, GameSnapshot.Phase.CLEARED);
            match.save(store, List.of());
        } else if (mode.equals("during-transaction")) {
            var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
            var statement = connection.createStatement();
            statement.execute("BEGIN IMMEDIATE");
            statement.execute("UPDATE account_assets SET play_millis=9999");
            statement.execute("UPDATE matches SET settled=1");
        }
        Runtime.getRuntime().halt(23);
    }

    private static void startupRecovery(Path work) throws Exception {
        java.nio.file.Files.createDirectories(work);
        Path database = work.resolve("accounts/accounts.db");
        Process interrupted = ProtocolTestSupport.launch(work.resolve("interrupted.log"), Map.of(), List.of(),
                "SettlementTest", database.toString(), "after-save");
        check(interrupted.waitFor(20, TimeUnit.SECONDS) && interrupted.exitValue() == 23, "prepare interrupted game");
        Path log = work.resolve("server.log");
        Process server = ProtocolTestSupport.launch(log, Map.of("NETWORK_GAME_PROTOCOL_VERSION", RoomCodec.VERSION,
                "NETWORK_GAME_DATA_DIR", work.toAbsolutePath().toString()), List.of(), "GameServer", "--port", "0");
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            String output = "";
            while (System.nanoTime() < deadline) {
                output = java.nio.file.Files.readString(log);
                if (output.contains("LISTENING=")) { break; }
                check(server.isAlive(), "startup failed: " + output);
                Thread.sleep(25);
            }
            check(output.contains("RECOVERED_MATCHES=1") && output.contains("LISTENING="), "normal GameServer entry point recovers before serving");
            server.getOutputStream().write("quit\n".getBytes(StandardCharsets.UTF_8));
            server.getOutputStream().flush();
            check(server.waitFor(8, TimeUnit.SECONDS) && server.exitValue() == 0, "normal server shutdown");
        } finally {
            if (server.isAlive()) { server.destroyForcibly(); server.waitFor(5, TimeUnit.SECONDS); }
        }
        try (SqliteMatchStore store = new SqliteMatchStore(database)) {
            check(store.recover() == 0 && store.assets(ACCOUNT_A).items().get("potion") == 2 && store.assets(ACCOUNT_B).items().get("key") == 1,
                    "normal startup recovers durable items");
        }
        System.out.println("[PASS] GameServer main recovers durable rewards before opening the listening port");
    }

    private static void network(Path database, Path identity) throws Exception {
        try (SqliteUserStore users = new SqliteUserStore(database);
                SqliteMatchStore store = new SqliteMatchStore(database)) {
            AuthService auth = new AuthService(users);
            auth.signup("network_one", "test-password");
            auth.signup("network_two", "test-password");
            String accountA = auth.login("network_one", "test-password").orElseThrow();
            String accountB = auth.login("network_two", "test-password").orElseThrow();
            GameServer server = new GameServer("127.0.0.1", 0, 4, identity,
                    new RoomService<>(auth, new RewardModule(), StubGameModule.PLAN, store));
            try {
                Thread serving = Thread.ofVirtual().start(() -> {
                    try { server.serve(); } catch (IOException e) { throw new UncheckedIOException(e); }
                });
                try (Client a = new Client(server); Client b = new Client(server)) {
                    a.login("network_one"); b.login("network_two");
                    check(a.request("BUY_CROWN", "").equals("0,0"), "crown requires a final clear");
                    check(b.request("ACHIEVEMENTS", "").equals("0,0,0"), "legacy account query keeps its format");
                    check(b.request("ACHIEVEMENTS_V2", "").equals("0,0,0,0,0"), "new account starts without achievements");
                    check(b.request("SET_COSTUME", "|HOODIE|EQUIP").equals("0,01,01"), "new account can select mint for free");
                    check(b.request("SET_COSTUME", "|HOODIE|REMOVE").equals("0,01,00"), "new account can switch to base colour");
                    a.request("JOIN_ROOM", "|R1"); b.request("JOIN_ROOM", "|R1");
                    a.request("SET_READY", "|R1|1"); b.request("SET_READY", "|R1|1");
                    a.snapshot();
                    a.send("BUY_CROWN|" + ++a.request);
                    a.result("SHOP_IN_ROOM");
                    check(store.assets(accountA).items().isEmpty(), "live rewards remain pending");
                    a.request("LEAVE_ROOM", "|R1");
                    check(store.assets(accountA).items().get("potion") == 2 && store.assets(accountB).items().get("key") == 1,
                            "leaving participant and remaining participant both settled through TLS");
                    check(a.request("ACHIEVEMENTS", "").equals("1,0,0"), "aborted match records one stage, zero clears");
                    check(a.request("SHOP_VIEW", "").equals("0,0"), "historical balance is outside the account shop");
                    check(a.request("BUY_CROWN", "").equals("0,0"), "legacy command still requires an achievement");
                    sql(database, "INSERT INTO account_items VALUES ('" + accountA + "','costume_crown',1)");
                    check(a.request("SHOP_VIEW", "").equals("0,1"), "legacy crown refreshes as equipped");
                    check(!store.wardrobe(accountB).crownOwned(), "crown ownership is account scoped");
                    a.login("network_two", "ALREADY_LOGGED_IN");
                    String crownPlayer = a.request("JOIN_ROOM", "|R1");
                    a.request("SET_READY", "|R1|1"); b.request("SET_READY", "|R1|1");
                    check(a.frameStartingWith("COSTUMES|R1|").equals("COSTUMES|R1|" + crownPlayer),
                            "rejected login preserves the signed-in account's equipped costume");
                    b.snapshot();
                    a.socket.close();
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
                    while (store.achievements(accountA).stageEntries() < 2 && System.nanoTime() < deadline) { Thread.sleep(20); }
                    check(store.achievements(accountA).stageEntries() == 2 && store.achievements(accountB).stageEntries() == 2,
                            "reused seats map to the current accounts after disconnect");
                    check(query(database, "SELECT COUNT(*) FROM match_settlements") == 4, "TLS path settles each player once");
                    try (Client again = new Client(server)) {
                        again.login("network_one");
                        check(again.request("WARDROBE", "").equals("0,10,10"), "legacy crown remains equipped");
                        check(again.request("ACHIEVEMENTS", "").equals("2,0,0"), "below the former hoodie requirement");
                        check(again.request("SET_COSTUME", "|HOODIE|EQUIP").equals("0,11,11"), "free mint unlocks and equips");
                        check(again.request("SET_COSTUME", "|HOODIE|EQUIP").equals("0,11,11"), "repeat mint is idempotent");
                        check(again.request("SET_COSTUME", "|CROWN|REMOVE").equals("0,11,01"), "remove retains ownership");
                        check(again.request("SET_COSTUME", "|HOODIE|REMOVE").equals("0,11,00"), "restore base colour");
                        check(again.request("SET_COSTUME", "|HOODIE|EQUIP").equals("0,11,01"), "choose mint again");
                        check(again.request("WARDROBE_V2", "").equals("0,11000,010000"), "existing mint maps to the new format");
                        check(again.request("SET_STYLE", "|YELLOW|1").equals("0,11000,021000"), "yellow and green apply together");
                        check(again.request("SET_STYLE", "|YELLOW|0").equals("0,11000,020000"), "shell change keeps yellow");
                        check(again.request("SET_STYLE", "|YELLOW|1").equals("0,11000,021000"), "green shell can be reapplied");
                        for (String reward : List.of("GOLDEN_PAPER", "VIOLET_AURA", "STAR_STEPS")) {
                            check(again.request("SET_COSTUME", "|" + reward + "|BUY").equals("0,11000,021000"),
                                    "each reward stays locked before its own goal");
                        }
                        sql(database, "UPDATE account_achievements SET stage_entries=5,team_kills=10,team_room_moves=15"
                                + " WHERE account_id='" + accountA + "'");
                        check(again.request("SET_COSTUME", "|GOLDEN_PAPER|BUY").equals("0,11100,021100"), "stage progress unlocks golden paper");
                        check(again.request("SET_COSTUME", "|VIOLET_AURA|BUY").equals("0,11110,021110"), "team kills unlock the aura");
                        check(again.request("SET_COSTUME", "|STAR_STEPS|BUY").equals("0,11111,021111"), "team travel unlocks the stars");
                        check(again.request("SET_COSTUME", "|VIOLET_AURA|REMOVE").equals("0,11111,021101"), "one effect can be removed");
                        check(again.request("SET_COSTUME", "|VIOLET_AURA|EQUIP").equals("0,11111,021111"), "owned effects can be equipped again");
                        check(again.request("SET_STYLE", "|BASIC|0").equals("0,11111,000111"), "changing colours preserves equipped rewards");
                        check(again.request("SET_STYLE", "|YELLOW|1").equals("0,11111,021111"), "restore the selected colours");
                        check(again.request("WARDROBE_V3", "").equals("0,111110,021111"), "V3 appends black shell ownership");
                        check(again.request("SET_STYLE", "|MINT|2").equals("0,111110,021111"), "locked black shell leaves the whole outfit unchanged");
                        sql(database, "UPDATE account_achievements SET monster_kills=25 WHERE account_id='" + accountA + "'");
                        check(again.request("SET_STYLE", "|MINT|2").equals("0,111111,012111"), "25 personal kills unlock the black shell and apply mint");
                        check(again.request("SET_STYLE", "|YELLOW|1").equals("0,111111,021111"), "green replaces the equipped black shell");
                        check(again.request("SET_COSTUME", "|WOODEN_SHELL|EQUIP").equals("0,111111,022111"), "legacy equip token selects the black shell");
                        check(again.request("SET_COSTUME", "|WOODEN_SHELL|REMOVE").equals("0,111111,020111"), "removing the black shell restores the basic shell");
                        check(again.request("SET_COSTUME", "|WOODEN_SHELL|EQUIP").equals("0,111111,022111"), "owned black shell can be equipped again");
                        again.request("JOIN_ROOM", "|R2");
                        again.send("SET_STYLE|" + ++again.request + "|BASIC|0");
                        again.result("SHOP_IN_ROOM");
                        again.send("SET_COSTUME|" + ++again.request + "|CROWN|EQUIP");
                        again.result("SHOP_IN_ROOM");
                    }
                    sql(database, "INSERT INTO account_items VALUES ('" + accountB + "','costume_wooden_shell',1)");
                } finally { server.close(); serving.join(5000); }
            } finally { server.close(); }
        }
        try (SqliteMatchStore reopened = new SqliteMatchStore(database);
                SqliteUserStore users = new SqliteUserStore(database)) {
            String account = users.find("network_one").orElseThrow().accountId();
            var expected = new PlayerOutfit(false, new PlayerOutfit.Body(PlayerOutfit.Hoodie.YELLOW, PlayerOutfit.Shell.BLACK),
                    new PlayerOutfit.Rewards(true, true, true));
            check(reopened.wardrobe(account).equipped().equals(expected)
                    && reopened.wardrobe(account).owned().containsAll(List.of(MatchStore.Item.values())),
                    "reopen preserves ownership, colours and all rewards");
            check(RoomCodec.wardrobe(reopened.wardrobe(account), RoomCodec.WardrobeFormat.STYLES).equals("0,11111,020111"),
                    "V2 represents the black shell as a basic shell");
            String second = users.find("network_two").orElseThrow().accountId();
            check(reopened.wardrobe(second).mintOwned() && !reopened.wardrobe(second).equipped().mintHoodie(),
                    "reopen preserves the restored base colour");
            check(reopened.wardrobe(second).owns(MatchStore.Item.BLACK_SHELL)
                    && reopened.wardrobe(second).wears(MatchStore.Item.BLACK_SHELL),
                    "a stored wooden shell item retains ownership and equipped status as the black shell");
        }
        System.out.println("[PASS] account shop, purchase restrictions, relogin and database reopen");
        System.out.println("[PASS] authenticated TLS clients, teammate reward API, leave and disconnect settlement");
    }

    private static final class RewardModule implements GameModule<StubGameModule.State> {
        private final StubGameModule stub = new StubGameModule();
        @Override public StepResult<StubGameModule.State> start(MatchSetup setup) {
            var result = stub.start(setup);
            return StepResult.accepted(result.nextState(), result.events(), grants(setup));
        }
        private List<RewardGrant> grants(MatchSetup setup) {
            return List.of(
                    new RewardGrant("one", setup.playerIds().getFirst(), 0, Map.of("potion", 2L)),
                    new RewardGrant("two", setup.playerIds().getLast(), 0, Map.of("key", 1L)));
        }
        @Override public StepResult<StubGameModule.State> handle(StubGameModule.State state, ActorContext actor, GameInput input) {
            return stub.handle(state, actor, input);
        }
        @Override public StepResult<StubGameModule.State> advance(StubGameModule.State state, long tick) {
            var result = stub.advance(state, tick);
            return StepResult.accepted(result.nextState(), result.events(), grants(state.setup()));
        }
        @Override public StepResult<StubGameModule.State> abort(StubGameModule.State state, AbortReason reason) {
            var result = stub.abort(state, reason);
            return StepResult.accepted(result.nextState(), result.events(), grants(state.setup()));
        }
        @Override public GameSnapshot snapshot(StubGameModule.State state) { return stub.snapshot(state); }
    }

    private static final class Client implements AutoCloseable {
        private final SSLSocket socket;
        private final BufferedWriter writer;
        private final BoundedLineReader reader;
        private long request;
        private Client(GameServer server) throws Exception {
            socket = (SSLSocket) NetworkSecurity.clientContext(server.fingerprint()).getSocketFactory().createSocket();
            socket.connect(new InetSocketAddress("127.0.0.1", server.port()), 5000);
            socket.setEnabledProtocols(new String[] {"TLSv1.3"});
            socket.startHandshake();
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            reader = new BoundedLineReader(socket);
            send("HELLO|" + RoomCodec.VERSION);
            check(reader.readLine(5000).startsWith("WELCOME|" + RoomCodec.VERSION + "|"), "welcome");
        }
        private void send(String frame) throws IOException { writer.write(frame + "\n"); writer.flush(); }
        private void login(String username) throws IOException { login(username, "OK"); }
        private void login(String username, String expected) throws IOException {
            send(RoomCodec.credentials("LOGIN", ++request, username, "test-password"));
            result(expected);
            if (expected.equals("OK")) { request("RENAME", "|" + RoomCodec.encoded("부기")); }
        }
        private String request(String command, String suffix) throws IOException { send(command + "|" + ++request + suffix); return result("OK"); }
        private String result(String expected) throws IOException {
            for (int i = 0; i < 500; i++) {
                String frame = reader.readLine(5000);
                check(frame != null, "server stays connected");
                if (frame.startsWith("RESULT|" + request + "|")) {
                    String[] fields = RoomCodec.fields(frame);
                    check(fields[2].equals(expected), "request status: " + frame);
                    return fields[3];
                }
            }
            throw new AssertionError("No result");
        }
        private void snapshot() throws IOException { frameStartingWith("SNAPSHOT|"); }
        private String frameStartingWith(String prefix) throws IOException {
            for (int i = 0; i < 500; i++) {
                String frame = reader.readLine(5000);
                check(frame != null, "server stays connected");
                if (frame.startsWith(prefix)) { return frame; }
            }
            throw new AssertionError("Missing frame: " + prefix);
        }
        @Override public void close() throws IOException { socket.close(); }
    }

    private static final class Fixture {
        private final String id = UUID.randomUUID().toString().replace("-", "");
        private final MatchLedger ledger = new MatchLedger(new MatchLedger.Key("R1", id, "test-1"));
        private GameSnapshot snapshot = new GameSnapshot(0, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 0, 0, 10, 10), new GameSnapshot.Player("P2", 0, 0, 10, 10)), List.of(), List.of());
        private Fixture() { ledger.append(0, List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 1))); }
        private void advance(long tick, GameSnapshot.Phase phase) {
            snapshot = new GameSnapshot(tick, phase, 1, snapshot.players(), List.of(), List.of());
            if (phase == GameSnapshot.Phase.CLEARED) { ledger.append(tick, List.of(new GameDomainEvent.StageCleared(1), new GameDomainEvent.MatchCleared(1))); }
            if (phase == GameSnapshot.Phase.FAILED) { ledger.append(tick, List.of(new GameDomainEvent.MatchFailed(1, "TEST"))); }
            if (phase == GameSnapshot.Phase.ABORTED) { ledger.append(tick, List.of(new GameDomainEvent.MatchAborted(1, GameModule.AbortReason.PLAYER_LEFT))); }
        }
        private void save(MatchStore store, List<RewardGrant> rewards) { store.save(ledger.checkpoint(snapshot), ledger.entries(), ROSTER, rewards); }
    }

    private static void sql(Path database, String sql) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
                var statement = connection.createStatement()) { statement.execute(sql); }
    }
    private static long query(Path database, String sql) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
                var statement = connection.createStatement(); var row = statement.executeQuery(sql)) {
            check(row.next(), "query has row"); return row.getLong(1);
        }
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException | UncheckedIOException | ArithmeticException expected) { return; }
        throw new AssertionError("Expected rejection");
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } }
}
