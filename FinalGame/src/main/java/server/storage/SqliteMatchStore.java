import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 계정 DB에 경기 체크포인트·획득·정산을 저장한다. SQLite 트랜잭션이 중복/동시 지급을 직렬화한다. */
final class SqliteMatchStore implements MatchStore, AutoCloseable {
    record Assets(long playMillis, Map<String, Long> items) { }
    private record StoredMatch(String snapshot, String events, String hash, boolean settled) { }

    private static final String YELLOW_HOODIE = "costume_yellow_hoodie";
    private static final String GREEN_SHELL = "costume_green_shell";
    private final Connection connection;

    // SQLite 경기 저장소를 열고 테이블을 준비한다.
    SqliteMatchStore(Path database) throws IOException {
        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString());
        } catch (SQLException e) { throw new IOException("Cannot open match database", e); }
        try {
            execute("PRAGMA busy_timeout = 3000");
            execute("PRAGMA foreign_keys = ON");
            execute("PRAGMA synchronous = FULL");
            initialize();
        } catch (SQLException | RuntimeException e) {
            try { connection.close(); } catch (SQLException cleanup) { e.addSuppressed(cleanup); }
            throw new IOException("Cannot initialize match database", e);
        }
    }

    // 경기, 보상, 업적, 외형에 필요한 테이블을 준비한다.
    private void initialize() throws SQLException {
        execute("""
                CREATE TABLE IF NOT EXISTS matches (
                    match_id TEXT PRIMARY KEY NOT NULL,
                    room_id TEXT NOT NULL, rules_version TEXT NOT NULL,
                    started_at INTEGER NOT NULL, ended_at INTEGER,
                    outcome TEXT NOT NULL CHECK(outcome IN ('RUNNING','CLEARED','FAILED','ABORTED')),
                    reason TEXT NOT NULL DEFAULT '',
                    snapshot TEXT NOT NULL, events TEXT NOT NULL, result_hash TEXT NOT NULL,
                    settled INTEGER NOT NULL DEFAULT 0 CHECK(settled IN (0,1))
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS match_players (
                    match_id TEXT NOT NULL REFERENCES matches(match_id),
                    player_id TEXT NOT NULL, account_id TEXT NOT NULL REFERENCES accounts(account_id),
                    PRIMARY KEY(match_id, player_id), UNIQUE(match_id, account_id)
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS match_rewards (
                    match_id TEXT NOT NULL, grant_id TEXT NOT NULL, player_id TEXT NOT NULL,
                    tick INTEGER NOT NULL CHECK(tick >= 0), gold INTEGER NOT NULL CHECK(gold >= 0),
                    items TEXT NOT NULL, payload_hash TEXT NOT NULL,
                    PRIMARY KEY(match_id, grant_id),
                    FOREIGN KEY(match_id, player_id) REFERENCES match_players(match_id, player_id)
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS account_assets (
                    account_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(account_id),
                    play_millis INTEGER NOT NULL DEFAULT 0 CHECK(play_millis >= 0)
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS account_items (
                    account_id TEXT NOT NULL REFERENCES accounts(account_id), item_id TEXT NOT NULL,
                    quantity INTEGER NOT NULL CHECK(quantity > 0), PRIMARY KEY(account_id, item_id)
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS match_settlements (
                    match_id TEXT NOT NULL, account_id TEXT NOT NULL,
                    gold INTEGER NOT NULL CHECK(gold >= 0), play_millis INTEGER NOT NULL CHECK(play_millis >= 0),
                    items TEXT NOT NULL, settled_at INTEGER NOT NULL,
                    PRIMARY KEY(match_id, account_id),
                    FOREIGN KEY(match_id, account_id) REFERENCES match_players(match_id, account_id)
                ) STRICT
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS account_achievements (
                    account_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(account_id),
                    stage_entries INTEGER NOT NULL CHECK(stage_entries >= 0),
                    monster_kills INTEGER NOT NULL CHECK(monster_kills >= 0),
                    final_clears INTEGER NOT NULL CHECK(final_clears >= 0),
                    team_kills INTEGER NOT NULL DEFAULT 0 CHECK(team_kills >= 0),
                    team_room_moves INTEGER NOT NULL DEFAULT 0 CHECK(team_room_moves >= 0)
                ) STRICT
                """);
        transaction(() -> {
            addAchievementColumn("team_kills");
            addAchievementColumn("team_room_moves");
        });
        // Existing purchased items were automatically equipped. A row records an explicit removal.
        execute("""
                CREATE TABLE IF NOT EXISTS unequipped_costumes (
                    account_id TEXT NOT NULL, item_id TEXT NOT NULL, PRIMARY KEY(account_id,item_id),
                    FOREIGN KEY(account_id,item_id) REFERENCES account_items(account_id,item_id) ON DELETE CASCADE
                ) STRICT
                """);
        execute("CREATE INDEX IF NOT EXISTS match_players_account ON match_players(account_id,match_id)");
        migrateStageClears();
        execute("""
                CREATE TABLE IF NOT EXISTS account_honors (
                    account_id TEXT PRIMARY KEY REFERENCES accounts(account_id) ON DELETE CASCADE,
                    equipped TEXT NOT NULL
                ) STRICT
                """);
        transaction(this::migrateCodex);
        execute("CREATE VIEW IF NOT EXISTS cleared_matches AS SELECT * FROM matches WHERE outcome = 'CLEARED' AND settled = 1");
        execute("""
                CREATE TRIGGER IF NOT EXISTS account_assets_on_signup AFTER INSERT ON accounts BEGIN
                    INSERT INTO account_assets(account_id) VALUES (NEW.account_id);
                END
                """);
        execute("INSERT INTO account_assets(account_id) SELECT account_id FROM accounts WHERE account_id NOT IN (SELECT account_id FROM account_assets)");
    }

    // 기존 DB에 업적 열이 없으면 추가한다.
    private void addAchievementColumn(String column) throws SQLException {
        try (var query = statement("SELECT name FROM pragma_table_info('account_achievements') WHERE name=?", column);
                var row = query.executeQuery()) {
            if (row.next()) { return; }
        }
        execute("ALTER TABLE account_achievements ADD COLUMN " + column + " INTEGER NOT NULL DEFAULT 0 CHECK(" + column + " >= 0)");
    }

    // 테이블 생성과 과거 원장 반영을 같은 트랜잭션에 넣어 중단 후 재실행해도 중복되지 않는다.
    private void migrateCodex() throws SQLException {
        try (var q = statement("SELECT 1 FROM sqlite_master WHERE type='table' AND name='discoveries'");
                var rows = q.executeQuery()) {
            if (rows.next()) { return; }
        }
        execute("""
                CREATE TABLE discoveries (
                    account_id TEXT NOT NULL REFERENCES accounts(account_id) ON DELETE CASCADE,
                    entry_id TEXT NOT NULL, total INTEGER NOT NULL CHECK(total > 0), first_seen INTEGER NOT NULL,
                    PRIMARY KEY(account_id,entry_id)
                ) STRICT
                """);
        try (var q = statement("SELECT match_id,events,started_at FROM matches ORDER BY started_at,match_id");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                indexDiscoveries(rows.getString(2).lines().map(MatchLedger::decode).toList(), 0,
                        roster(rows.getString(1)), rows.getLong(3));
            }
        }
    }

    // 새 원장 이벤트에서 몬스터나 아이템의 도감 발견을 집계한다.
    private void indexDiscoveries(List<MatchLedger.Entry> events, int first, Map<String,String> roster,
            long time) throws SQLException {
        if (events.subList(first, events.size()).stream().noneMatch(e ->
                e.event() instanceof GameDomainEvent.MonsterKilled || e.event() instanceof GameDomainEvent.ItemAcquired)) { return; }
        var spawned = new java.util.HashMap<String,String>();
        for (int i = 0; i < events.size(); i++) {
            var event = events.get(i).event();
            if (event instanceof GameDomainEvent.MonsterSpawned spawn) {
                spawned.put(spawn.stageId() + ":" + spawn.entityId(), spawn.kindId());
            } else if (i >= first && event instanceof GameDomainEvent.MonsterKilled kill) {
                String kind = spawned.get(kill.stageId() + ":" + kill.entityId());
                if (kind != null) {
                    for (String account : roster.values()) { discover(account, kind, time); }
                }
            } else if (i >= first && event instanceof GameDomainEvent.ItemAcquired item) {
                discover(roster.get(item.playerId()), item.itemId(), time);
            }
        }
    }

    // 계정의 도감 항목 발견 횟수를 하나 늘린다.
    private void discover(String account, String id, long time) throws SQLException {
        update("""
                INSERT INTO discoveries(account_id,entry_id,total,first_seen) VALUES (?,?,1,?)
                ON CONFLICT(account_id,entry_id) DO UPDATE SET total=total+1
                """, account, id, time);
    }

    // 계정이 장착한 표식과 칭호를 조회한다.
    @Override public synchronized Honors honors(String account) {
        try (var q = statement("SELECT equipped FROM account_honors WHERE account_id=?", account);
                var rows = q.executeQuery()) {
            return rows.next() ? Honors.decode(rows.getString(1)) : Honors.NONE;
        } catch (SQLException e) { throw storageFailure(e); }
    }

    // 해금 조건을 충족한 표식과 칭호를 계정에 저장한다.
    @Override public synchronized boolean equipHonors(String account, Honors value) {
        if (!value.unlocked(codex(account), achievements(account))) { return false; }
        transaction(() -> update("""
                INSERT INTO account_honors(account_id,equipped) VALUES (?,?)
                ON CONFLICT(account_id) DO UPDATE SET equipped=excluded.equipped
                """, account, value.encode()));
        return true;
    }

    // 계정의 도감 발견 기록과 무피격 횟수를 조회한다.
    @Override public synchronized Codex codex(String account) {
        var entries = new TreeMap<String,Codex.Count>();
        try (var q = statement("""
                SELECT d.entry_id,d.total,COALESCE(i.quantity,0) FROM discoveries d
                LEFT JOIN account_items i ON i.account_id=d.account_id AND i.item_id='flawless-' || d.entry_id
                WHERE d.account_id=?
                """, account); var rows = q.executeQuery()) {
            while (rows.next()) { entries.put(rows.getString(1), new Codex.Count(rows.getLong(2), rows.getLong(3))); }
        } catch (SQLException e) { throw storageFailure(e); }
        return new Codex(entries);
    }

    // 기존 경기 기록에 스테이지 완료 횟수 열을 추가하고 채운다.
    private void migrateStageClears() {
        transaction(() -> {
            try (var query = statement("SELECT 1 FROM pragma_table_info('matches') WHERE name='stage_clears'");
                    var rows = query.executeQuery()) {
                if (rows.next()) { return; }
            }
            execute("ALTER TABLE matches ADD COLUMN stage_clears INTEGER NOT NULL DEFAULT 0 CHECK(stage_clears >= 0)");
            // 기존 경기의 원장에서 실제 클리어만 복원한다. 진입 직후 중단한 경기는 증가하지 않는다.
            try (var query = statement("SELECT match_id,events FROM matches");
                    var rows = query.executeQuery()) {
                while (rows.next()) {
                    long clears = rows.getString(2).lines().map(MatchLedger::decode)
                            .filter(entry -> entry.event() instanceof GameDomainEvent.StageCleared).count();
                    update("UPDATE matches SET stage_clears=? WHERE match_id=?", clears, rows.getString(1));
                }
            }
        });
    }

    // 계정이 참가한 경기의 스테이지 완료 횟수를 합산한다.
    @Override public synchronized long stageClears(String account) {
        try (var query = statement("""
                SELECT COALESCE(SUM(m.stage_clears),0) FROM match_players p
                JOIN matches m ON m.match_id=p.match_id WHERE p.account_id=?
                """, account); var rows = query.executeQuery()) {
            if (!rows.next()) { throw new SQLException("Missing stage total"); }
            return rows.getLong(1);
        } catch (SQLException e) { throw storageFailure(e); }
    }

    // 스냅샷과 원장 연속성을 검증하고 경기 진행과 보상을 저장한다.
    @Override public synchronized void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
            Map<String, String> accountsByPlayer, List<RewardGrant> rewards) {
        String frame = RoomCodec.snapshot(snapshot);
        String eventFrames = String.join("\n", events.stream().map(MatchLedger.Entry::frame).toList());
        verifyCheckpoint(frame, eventFrames, digest(frame + "\n" + eventFrames));
        Map<String, String> roster = Map.copyOf(accountsByPlayer);
        require(roster.size() == 2 && roster.values().stream().distinct().count() == 2, "Two distinct accounts required");
        roster.forEach((player, account) -> { ContractIds.player(player); ContractIds.uuid(account, "account ID"); });
        require(events.getFirst().event() instanceof GameDomainEvent.MatchStarted start
                && roster.keySet().equals(java.util.Set.copyOf(start.playerIds())), "Roster differs from match start");
        transaction(() -> {
            StoredMatch old = find(snapshot.matchId());
            if (old == null) {
                require(snapshot.game().tick() == 0 && !snapshot.game().phase().terminal(), "Match must start at tick zero");
                update("""
                        INSERT INTO matches(match_id,room_id,rules_version,started_at,outcome,snapshot,events,result_hash)
                        VALUES (?,?,?,?, 'RUNNING',?,?,?)
                        """, snapshot.matchId(), snapshot.roomId(), snapshot.rulesVersion(), System.currentTimeMillis(),
                        frame, eventFrames, digest(frame + "\n" + eventFrames));
                for (var member : roster.entrySet()) {
                    update("INSERT INTO match_players(match_id,player_id,account_id) VALUES (?,?,?)",
                            snapshot.matchId(), member.getKey(), member.getValue());
                }
            } else {
                verifyCheckpoint(old.snapshot(), old.events(), old.hash());
                require(roster.equals(roster(snapshot.matchId())), "Account mapping changed");
                VerifiedSnapshot previous = RoomCodec.snapshot(old.snapshot());
                require(snapshot.game().tick() >= previous.game().tick(), "Stale checkpoint");
                require(eventFrames.equals(old.events()) || eventFrames.startsWith(old.events() + "\n"), "History replaced");
                if (old.settled()) {
                    require(frame.equals(old.snapshot()) && eventFrames.equals(old.events()), "Settled result changed");
                    for (RewardGrant reward : rewards) { verifyExistingReward(snapshot.matchId(), reward); }
                    return;
                }
                require(snapshot.game().tick() > previous.game().tick() || frame.equals(old.snapshot())
                        || snapshot.game().phase() == GameSnapshot.Phase.ABORTED, "Conflicting checkpoint tick");
            }
            if (old == null || eventFrames.length() != old.events().length()) {
                int first = old == null ? 0 : Math.toIntExact(old.events().lines().count());
                indexDiscoveries(events, first, roster, System.currentTimeMillis());
            }
            for (RewardGrant reward : rewards) { saveReward(snapshot, reward); }
            String outcome = snapshot.game().phase().terminal() ? snapshot.game().phase().name() : "RUNNING";
            long clears = events.stream().filter(entry -> entry.event() instanceof GameDomainEvent.StageCleared).count();
            update("UPDATE matches SET snapshot=?,events=?,result_hash=?,outcome=?,stage_clears=? WHERE match_id=?",
                    frame, eventFrames, digest(frame + "\n" + eventFrames), outcome, clears, snapshot.matchId());
            if (snapshot.game().phase().terminal()) { settle(snapshot.matchId(), outcome, outcome); }
        });
    }

    // 처음 보는 보상 지급을 경기 기록에 저장한다.
    private void saveReward(VerifiedSnapshot snapshot, RewardGrant reward) throws SQLException {
        try (PreparedStatement query = statement("SELECT 1 FROM match_rewards WHERE match_id=? AND grant_id=?",
                snapshot.matchId(), reward.grantId()); ResultSet row = query.executeQuery()) {
            if (row.next()) { verifyExistingReward(snapshot.matchId(), reward); return; }
        }
        require(reward.gold() == 0, "Match gold cannot be an account reward");
        validateRewardCapacity(snapshot.matchId(), reward);
        update("INSERT INTO match_rewards(match_id,grant_id,player_id,tick,gold,items,payload_hash) VALUES (?,?,?,?,?,?,?)",
                snapshot.matchId(), reward.grantId(), reward.playerId(), snapshot.game().tick(), reward.gold(),
                reward.encodedItems(), rewardHash(snapshot.matchId(), reward, snapshot.game().tick()));
    }

    // 보상 수령자와 합산 후 보상 수량이 유효한지 확인한다.
    private void validateRewardCapacity(String match, RewardGrant reward) throws SQLException {
        String account = roster(match).get(reward.playerId());
        require(account != null, "Reward recipient is not a participant");
        Assets current = assets(account);
        Map<String, Long> quantities = new TreeMap<>(current.items());
        reward.items().forEach((id, amount) -> quantities.merge(id, amount, Math::addExact));
        try (PreparedStatement query = statement("""
                SELECT r.items FROM match_rewards r
                JOIN match_players p ON p.match_id=r.match_id AND p.player_id=r.player_id
                JOIN matches m ON m.match_id=r.match_id WHERE p.account_id=? AND m.settled=0
                """, account); ResultSet rows = query.executeQuery()) {
            while (rows.next()) {
                RewardGrant.decodeItems(rows.getString(1)).forEach((id, amount) -> quantities.merge(id, amount, Math::addExact));
            }
        }
    }

    // 다시 받은 보상 지급이 기존 저장 내용과 일치하는지 확인한다.
    private void verifyExistingReward(String match, RewardGrant reward) throws SQLException {
        try (PreparedStatement query = statement("SELECT player_id,tick,gold,items,payload_hash FROM match_rewards WHERE match_id=? AND grant_id=?",
                match, reward.grantId()); ResultSet row = query.executeQuery()) {
            require(row.next(), "New reward after settlement");
            require(reward.playerId().equals(row.getString(1)) && reward.gold() == row.getLong(3)
                    && reward.encodedItems().equals(row.getString(4))
                    && rewardHash(match, reward, row.getLong(2)).equals(row.getString(5)), "Reward ID reused with different contents");
        }
    }

    /** 서버가 포트를 열기 전에 한 번 호출한다. 마지막 커밋까지만 중도 종료로 정산한다. */
    synchronized int recover() {
        List<String> pending = new ArrayList<>();
        transaction(() -> {
            try (PreparedStatement query = statement("SELECT match_id FROM matches WHERE settled=0 ORDER BY started_at,match_id");
                    ResultSet rows = query.executeQuery()) {
                while (rows.next()) { pending.add(rows.getString(1)); }
            }
            for (String match : pending) { settle(match, "ABORTED", "SERVER_RESTART"); }
        });
        return pending.size();
    }

    // 저장된 경기가 있으면 중단 결과로 정산한다.
    @Override public synchronized void abort(String matchId, String reason) {
        transaction(() -> {
            if (find(matchId) != null) { settle(matchId, "ABORTED", ContractIds.token(reason, "abort reason")); }
        });
    }

    // 종료된 경기의 결과와 보상을 참가자 계정에 한 번만 정산한다.
    private void settle(String match, String outcome, String reason) throws SQLException {
        StoredMatch saved = find(match);
        require(saved != null, "Missing match");
        if (saved.settled()) { return; }
        VerifiedSnapshot checkpoint = verifyCheckpoint(saved.snapshot(), saved.events(), saved.hash());
        long playMillis = Math.multiplyExact(checkpoint.game().tick(), GameProtocol.TICK_INTERVAL_MS);
        Map<String, String> players = roster(match);
        require(players.size() == 2, "Incomplete roster");
        long stageEntries = 0;
        var killsByPlayer = new LinkedHashMap<String, Long>();
        for (String frame : saved.events().split("\n")) {
            switch (MatchLedger.decode(frame).event()) {
                case GameDomainEvent.StageStarted ignored -> stageEntries++;
                case GameDomainEvent.MonsterKilled kill -> killsByPlayer.merge(kill.killerPlayerId(), 1L, Long::sum);
                default -> { }
            }
        }
        long teamKills = killsByPlayer.values().stream().mapToLong(Long::longValue).sum();
        GameSnapshot.RoomVisit current = checkpoint.game().roomVisit();
        // The visit number advances on every doorway traversal and on the first room of each stage.
        long teamRoomMoves = current == null ? 0 : Math.max(0, current.number() - stageEntries);
        int finalClear = outcome.equals("CLEARED") ? 1 : 0;
        long now = System.currentTimeMillis();
        for (var player : players.entrySet()) {
            Map<String, Long> items = new TreeMap<>();
            try (PreparedStatement query = statement("SELECT grant_id,tick,gold,items,payload_hash FROM match_rewards WHERE match_id=? AND player_id=?",
                    match, player.getKey()); ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    RewardGrant grant = new RewardGrant(rows.getString(1), player.getKey(), rows.getLong(3),
                            RewardGrant.decodeItems(rows.getString(4)));
                    require(rows.getLong(2) <= checkpoint.game().tick()
                            && rewardHash(match, grant, rows.getLong(2)).equals(rows.getString(5)), "Invalid saved reward");
                    grant.items().forEach((id, amount) -> items.merge(id, amount, Math::addExact));
                }
            }
            String account = player.getValue();
            Assets before = assets(account);
            long time = Math.addExact(before.playMillis(), playMillis);
            // 같은 트랜잭션의 유일 키 INSERT가 지급 내역과 잔액 갱신을 함께 보호한다.
            update("INSERT INTO match_settlements(match_id,account_id,gold,play_millis,items,settled_at) VALUES (?,?,?,?,?,?)",
                    match, account, 0, playMillis, RewardGrant.encodeItems(items), now);
            update("UPDATE account_assets SET play_millis=? WHERE account_id=?", time, account);
            update("""
                    INSERT INTO account_achievements(account_id,stage_entries,monster_kills,final_clears,team_kills,team_room_moves)
                    VALUES (?,?,?,?,?,?)
                    ON CONFLICT(account_id) DO UPDATE SET
                        stage_entries=stage_entries+excluded.stage_entries,
                        monster_kills=monster_kills+excluded.monster_kills,
                        final_clears=final_clears+excluded.final_clears,
                        team_kills=team_kills+excluded.team_kills,
                        team_room_moves=team_room_moves+excluded.team_room_moves
                    """, account, stageEntries, killsByPlayer.getOrDefault(player.getKey(), 0L), finalClear, teamKills, teamRoomMoves);
            for (var item : items.entrySet()) {
                long quantity = Math.addExact(before.items().getOrDefault(item.getKey(), 0L), item.getValue());
                update("""
                        INSERT INTO account_items(account_id,item_id,quantity) VALUES (?,?,?)
                        ON CONFLICT(account_id,item_id) DO UPDATE SET quantity=excluded.quantity
                        """, account, item.getKey(), quantity);
            }
        }
        update("UPDATE matches SET outcome=?,reason=?,ended_at=?,settled=1 WHERE match_id=?", outcome, reason, now, match);
    }

    // 계정의 누적 경기 및 팀 업적을 조회한다.
    @Override public synchronized Achievements achievements(String account) {
        try (var query = statement("""
                SELECT stage_entries,monster_kills,final_clears,team_kills,team_room_moves FROM account_achievements WHERE account_id=?
                """, account); var row = query.executeQuery()) {
            return row.next() ? new Achievements(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4), row.getLong(5)) : Achievements.EMPTY;
        } catch (SQLException e) { throw storageFailure(e); }
    }

    // 계정에 저장된 보유 외형과 장착 상태를 복원한다.
    @Override public synchronized Wardrobe wardrobe(String account) {
        var owned = assets(account).items().keySet();
        var equipped = new java.util.HashSet<>(owned);
        try (var query = statement("SELECT item_id FROM unequipped_costumes WHERE account_id=?", account);
                var rows = query.executeQuery()) {
            while (rows.next()) { equipped.remove(rows.getString(1)); }
        } catch (SQLException e) { throw storageFailure(e); }
        PlayerOutfit.Hoodie hoodie = equipped.contains(YELLOW_HOODIE) ? PlayerOutfit.Hoodie.YELLOW
                : equipped.contains(Item.HOODIE.id) ? PlayerOutfit.Hoodie.MINT : PlayerOutfit.Hoodie.BASIC;
        var rewards = new PlayerOutfit.Rewards(equipped.contains(Item.GOLDEN_PAPER.id),
                equipped.contains(Item.VIOLET_AURA.id), equipped.contains(Item.STAR_STEPS.id));
        var shell = equipped.contains(Item.BLACK_SHELL.id) ? PlayerOutfit.Shell.BLACK
                : equipped.contains(GREEN_SHELL) ? PlayerOutfit.Shell.GREEN : PlayerOutfit.Shell.BASIC;
        var style = new PlayerOutfit.Body(hoodie, shell);
        var ownedCostumes = java.util.EnumSet.noneOf(Item.class);
        for (Item item : Item.values()) { if (owned.contains(item.id)) { ownedCostumes.add(item); } }
        return new Wardrobe(ownedCostumes, new PlayerOutfit(equipped.contains(Item.CROWN.id), style, rewards));
    }

    // 아이템 선택 요청을 처리해 갱신된 옷장을 반환한다.
    @Override public synchronized Wardrobe change(String account, Item item, Change change) {
        transaction(() -> {
            Wardrobe before = wardrobe(account);
            if (item == Item.HOODIE) {
                // The two-colour client still selects and removes mint using SET_COSTUME.
                if (change == Change.REMOVE && before.equipped().mintHoodie()) {
                    selectHoodie(account, PlayerOutfit.Hoodie.BASIC);
                } else if (change == Change.EQUIP || change == Change.BUY && !before.mintOwned()) {
                    selectHoodie(account, PlayerOutfit.Hoodie.MINT);
                }
            } else if (!before.owns(item)) {
                if (change == Change.BUY && item.unlocked(achievements(account))) {
                    update("INSERT INTO account_items(account_id,item_id,quantity) VALUES (?,?,1)", account, item.id);
                    if (item == Item.BLACK_SHELL) { markUnequipped(account, GREEN_SHELL); }
                }
            } else if (change == Change.EQUIP) {
                markEquipped(account, item.id);
                if (item == Item.BLACK_SHELL) { markUnequipped(account, GREEN_SHELL); }
            } else if (change == Change.REMOVE) {
                markUnequipped(account, item.id);
            }
        });
        return wardrobe(account);
    }

    // 해금 여부를 확인하고 계정의 후드와 등껍질 선택을 저장한다.
    @Override public synchronized Wardrobe selectStyle(String account, PlayerOutfit.Body body) {
        transaction(() -> {
            if (body.shell() == PlayerOutfit.Shell.BLACK && !wardrobe(account).owns(Item.BLACK_SHELL)) {
                if (!Item.BLACK_SHELL.unlocked(achievements(account))) { return; }
                update("INSERT INTO account_items(account_id,item_id,quantity) VALUES (?,?,1)", account, Item.BLACK_SHELL.id);
            }
            selectHoodie(account, body.hoodie());
            setFreeStyleItem(account, GREEN_SHELL, body.shell() == PlayerOutfit.Shell.GREEN);
            if (body.shell() == PlayerOutfit.Shell.BLACK) { markEquipped(account, Item.BLACK_SHELL.id); }
            else { markUnequipped(account, Item.BLACK_SHELL.id); }
        });
        return wardrobe(account);
    }

    // 후드 종류에 따라 각 후드 아이템의 장착 상태를 맞춘다.
    private void selectHoodie(String account, PlayerOutfit.Hoodie hoodie) throws SQLException {
        setFreeStyleItem(account, Item.HOODIE.id, hoodie == PlayerOutfit.Hoodie.MINT);
        setFreeStyleItem(account, YELLOW_HOODIE, hoodie == PlayerOutfit.Hoodie.YELLOW);
    }

    // 무료 외형 아이템을 등록하고 선택 상태를 기록한다.
    private void setFreeStyleItem(String account, String item, boolean equipped) throws SQLException {
        if (equipped) {
            update("INSERT OR IGNORE INTO account_items(account_id,item_id,quantity) VALUES (?,?,1)", account, item);
            markEquipped(account, item);
        } else {
            markUnequipped(account, item);
        }
    }

    // 아이템의 장착 해제 기록을 지운다.
    private void markEquipped(String account, String item) throws SQLException {
        update("DELETE FROM unequipped_costumes WHERE account_id=? AND item_id=?", account, item);
    }

    // 소유한 아이템의 장착 해제를 기록한다.
    private void markUnequipped(String account, String item) throws SQLException {
        update("""
                INSERT OR IGNORE INTO unequipped_costumes(account_id,item_id)
                SELECT account_id,item_id FROM account_items WHERE account_id=? AND item_id=?
                """, account, item);
    }

    // 계정의 누적 플레이 시간과 보유 아이템 수량을 조회한다.
    synchronized Assets assets(String account) {
        try {
            long time;
            try (PreparedStatement query = statement("SELECT play_millis FROM account_assets WHERE account_id=?", account);
                    ResultSet row = query.executeQuery()) {
                require(row.next(), "Unknown account");
                time = row.getLong(1);
            }
            Map<String, Long> items = new TreeMap<>();
            try (PreparedStatement query = statement("SELECT item_id,quantity FROM account_items WHERE account_id=?", account);
                    ResultSet rows = query.executeQuery()) {
                while (rows.next()) { items.put(rows.getString(1), rows.getLong(2)); }
            }
            return new Assets(time, Map.copyOf(items));
        } catch (SQLException e) { throw storageFailure(e); }
    }

    // 경기 참가자의 플레이어 ID를 계정 ID에 연결한다.
    private Map<String, String> roster(String match) throws SQLException {
        Map<String, String> roster = new LinkedHashMap<>();
        try (PreparedStatement query = statement("SELECT player_id,account_id FROM match_players WHERE match_id=? ORDER BY player_id", match);
                ResultSet rows = query.executeQuery()) {
            while (rows.next()) { roster.put(rows.getString(1), rows.getString(2)); }
        }
        return roster;
    }

    // 경기에 저장된 마지막 스냅샷과 원장, 정산 여부를 읽는다.
    private StoredMatch find(String match) throws SQLException {
        try (PreparedStatement query = statement("SELECT snapshot,events,result_hash,settled FROM matches WHERE match_id=?", match);
                ResultSet row = query.executeQuery()) {
            return row.next() ? new StoredMatch(row.getString(1), row.getString(2), row.getString(3), row.getInt(4) == 1) : null;
        }
    }

    // 저장한 스냅샷과 이벤트의 해시 및 원장 일관성을 검증한다.
    private static VerifiedSnapshot verifyCheckpoint(String frame, String events, String hash) {
        require(digest(frame + "\n" + events).equals(hash), "Stored checkpoint hash mismatch");
        VerifiedSnapshot snapshot = RoomCodec.snapshot(frame);
        RoomMatchReplica replica = new RoomMatchReplica(snapshot.roomId());
        for (String event : events.split("\n")) { replica.accept(MatchLedger.decode(event)); }
        replica.accept(snapshot);
        return snapshot;
    }

    // 경기, 지급 시점, 보상 내용으로 보상 식별 해시를 계산한다.
    private static String rewardHash(String match, RewardGrant reward, long tick) {
        return digest("Reward.v1|" + match + "|" + reward.grantId() + "|" + reward.playerId() + "|" + tick
                + "|" + reward.gold() + "|" + reward.encodedItems());
    }

    // 문자열의 UTF-8 바이트로 SHA-256 해시를 계산한다.
    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // 한 트랜잭션 안에서 실행할 데이터베이스 작업을 정의한다.
    @FunctionalInterface private interface Transaction { void run() throws SQLException; }

    // 저장 작업을 하나의 트랜잭션으로 실행하고 실패하면 롤백한다.
    private void transaction(Transaction work) {
        try {
            execute("BEGIN IMMEDIATE");
        } catch (SQLException e) { throw storageFailure(e); }
        try {
            work.run();
            execute("COMMIT");
        } catch (SQLException | RuntimeException e) {
            try { execute("ROLLBACK"); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            if (e instanceof SQLException sql) { throw storageFailure(sql); }
            throw (RuntimeException) e;
        }
    }

    // SQL과 매개변수를 받아 실행 준비된 문을 만든다.
    private PreparedStatement statement(String sql, Object... values) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < values.length; i++) { statement.setObject(i + 1, values[i]); }
            return statement;
        } catch (SQLException e) { statement.close(); throw e; }
    }

    // 매개변수가 있는 SQL 갱신문을 실행한다.
    private void update(String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = statement(sql, values)) { statement.executeUpdate(); }
    }

    // 매개변수가 없는 SQL 문을 실행한다.
    private void execute(String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }

    // 저장 데이터의 조건이 맞지 않으면 예외를 던진다.
    private static void require(boolean condition, String message) {
        if (!condition) { throw new IllegalArgumentException(message); }
    }

    // SQLite 오류를 경기 저장 실패 예외로 바꾼다.
    private static UncheckedIOException storageFailure(SQLException e) {
        return new UncheckedIOException("Match persistence failed", new IOException(e));
    }

    // 경기 저장소의 SQLite 연결을 닫는다.
    @Override public synchronized void close() throws IOException {
        try { connection.close(); } catch (SQLException e) { throw new IOException("Cannot close match database", e); }
    }
}
