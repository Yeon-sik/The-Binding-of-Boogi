import java.util.HashSet;
import java.util.Set;

/** 클라이언트에서 현재 방의 원장과 스냅샷 체크포인트를 확인한다. */
final class RoomMatchReplica {
    private final String roomId;
    private MatchLedger ledger;
    private VerifiedSnapshot latest;

    // 검증할 경기의 방 ID를 보관한다.
    RoomMatchReplica(String roomId) { this.roomId = ContractIds.room(roomId); }

    // 현재 방의 원장에 이벤트를 검증해 반영한다.
    boolean accept(MatchLedger.Entry entry) {
        MatchLedger.Key key = entry.key();
        require(roomId.equals(key.room()));
        if (ledger == null || !ledger.key().equals(key)) {
            require((ledger == null || (latest != null && latest.game().phase().terminal()
                    && !key.match().equals(ledger.key().match())))
                    && entry.sequence() == 1 && entry.event() instanceof GameDomainEvent.MatchStarted);
            MatchLedger candidate = new MatchLedger(key);
            candidate.accept(entry);
            ledger = candidate;
            latest = null;
            return true;
        }
        return ledger.accept(entry);
    }

    // 스냅샷을 원장과 대조하고 최신 공개 상태로 저장한다.
    boolean accept(VerifiedSnapshot snapshot) {
        require(ledger != null && ledger.key().equals(new MatchLedger.Key(
                snapshot.roomId(), snapshot.matchId(), snapshot.rulesVersion())));
        if (latest != null && snapshot.game().tick() < latest.game().tick()) { return false; }
        ledger.verify(snapshot);
        DungeonLayout layout = verifyDungeon(snapshot);
        latest = layout == null ? snapshot : withLayout(snapshot, layout);
        return true;
    }

    // 최근 검증을 통과한 스냅샷을 반환한다.
    VerifiedSnapshot latest() { return latest; }

    // 스냅샷에 원장에서 확인한 던전 배치를 붙인다.
    private static VerifiedSnapshot withLayout(VerifiedSnapshot snapshot, DungeonLayout layout) {
        GameSnapshot game = snapshot.game();
        GameSnapshot.Dungeon progress = game.dungeon();
        GameSnapshot.Dungeon dungeon = new GameSnapshot.Dungeon(progress.current(), progress.visitedRooms(), progress.clearedRooms(), layout);
        GameSnapshot complete = new GameSnapshot(game.tick(), game.phase(), game.stageId(),
                game.players(), game.monsters(), game.bullets(), game.pickups(), dungeon, game.itemOffers());
        return new VerifiedSnapshot(snapshot.schemaVersion(), snapshot.roomId(), snapshot.matchId(),
                snapshot.rulesVersion(), snapshot.sequence(), snapshot.headHash(), complete);
    }

    // 규칙 버전과 원장에 맞는 던전 상태인지 확인한다.
    private DungeonLayout verifyDungeon(VerifiedSnapshot snapshot) {
        GameSnapshot game = snapshot.game();
        boolean random = switch (snapshot.rulesVersion()) {
            case "mvp-random-rooms-2", "mvp-random-rooms-3", "mvp-random-rooms-4", "mvp-random-rooms-gold-2" -> true;
            default -> snapshot.rulesVersion().equals(MvpGameModule.RANDOM_PLAN.rulesVersion())
                    || snapshot.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion());
        };
        if (!random && !snapshot.rulesVersion().equals(MvpGameModule.DUNGEON_PLAN.rulesVersion())) {
            require(game.dungeon() == null);
            return null;
        }
        require(game.dungeon() != null && game.dungeon().layout() == null);
        DungeonLayout layout;
        if (latest == null || latest.sequence() != snapshot.sequence()) {
            layout = verifyDungeonLedger(game, random);
        } else {
            GameSnapshot before = latest.game();
            require(before.stageId() == game.stageId() && before.phase() == game.phase()
                    && before.dungeon().visitedRooms().equals(game.dungeon().visitedRooms())
                    && before.dungeon().clearedRooms().equals(game.dungeon().clearedRooms()));
            layout = random ? before.dungeon().layout() : MvpDungeonMap.FIXED_LAYOUT;
        }
        if (game.phase() == GameSnapshot.Phase.TRANSITION || game.phase() == GameSnapshot.Phase.CLEARED) {
            require(layout.cell(game.roomVisit().roomId()).kind() == DungeonLayout.Kind.BOSS
                    && game.dungeon().clearedRooms().contains(game.roomVisit().roomId()));
        }
        if (latest != null) { verifyRoomChange(latest.game(), game, layout); }
        return random ? layout : null;
    }

    // 방 발견과 정리 이벤트를 재생해 현재 던전 진행을 검증한다.
    private DungeonLayout verifyDungeonLedger(GameSnapshot game, boolean random) {
        Set<String> visited = new HashSet<>();
        Set<String> cleared = new HashSet<>();
        GameSnapshot.RoomVisit lastDiscovery = null;
        DungeonLayout layout = null;
        int stage = 0;
        boolean stageCleared = true;
        for (MatchLedger.Entry entry : ledger.entries()) {
            switch (entry.event()) {
                case GameDomainEvent.StageStarted started -> {
                    require(stageCleared && started.stageId() == stage + 1 && (started.layout() != null) == random);
                    layout = random ? started.layout() : MvpDungeonMap.FIXED_LAYOUT;
                    if (random) {
                        require(layout.cells().getFirst().kind() == DungeonLayout.Kind.START);
                        layout.cells().forEach(MvpRoomTemplate::forCell);
                    }
                    stage = started.stageId();
                    stageCleared = false;
                    visited.clear();
                    cleared.clear();
                }
                case GameDomainEvent.DungeonRoomDiscovered discovered -> {
                    GameSnapshot.RoomVisit visit = discovered.visit();
                    require(!stageCleared && layout != null && discovered.stageId() == stage && visited.equals(cleared));
                    DungeonLayout.Cell room = layout.cell(visit.roomId());
                    long previous = lastDiscovery == null ? 0 : lastDiscovery.number();
                    if (visited.isEmpty()) {
                        // 재방문은 발견 이벤트를 추가하지 않으므로 지난 스테이지의 마지막 발견 회차보다 클 수 있다.
                        require(room.parent() == -1 && (lastDiscovery == null ? visit.number() == 1 : visit.number() > previous));
                    } else {
                        DungeonLayout currentLayout = layout;
                        require(visit.number() > previous && cleared.stream().anyMatch(id -> currentLayout.connects(id, room.id())));
                    }
                    require(visited.add(room.id()));
                    lastDiscovery = visit;
                }
                case GameDomainEvent.DungeonRoomCleared finished -> {
                    require(!stageCleared && finished.stageId() == stage && finished.visit().equals(lastDiscovery)
                            && visited.contains(finished.visit().roomId()) && cleared.add(finished.visit().roomId()));
                }
                case GameDomainEvent.DungeonRoomReset reset -> {
                    require(!stageCleared && reset.stageId() == stage && reset.visit().equals(lastDiscovery)
                            && !cleared.contains(reset.visit().roomId()) && layout.cell(reset.visit().roomId()).kind().combat());
                }
                case GameDomainEvent.StageCleared finished -> {
                    require(!stageCleared && layout != null && finished.stageId() == stage && lastDiscovery != null
                            && layout.cells().stream().anyMatch(cell -> cell.kind() == DungeonLayout.Kind.BOSS
                                    && cleared.contains(cell.id())));
                    stageCleared = true;
                }
                default -> { }
            }
        }
        GameSnapshot.RoomVisit visit = game.roomVisit();
        require(stage == game.stageId() && layout != null && lastDiscovery != null
                && game.dungeon().visitedRooms().equals(visited) && game.dungeon().clearedRooms().equals(cleared));
        require(visit.equals(lastDiscovery) || visit.number() > lastDiscovery.number() && visited.equals(cleared));
        if (stageCleared) {
            require(game.phase() != GameSnapshot.Phase.RUNNING
                    && layout.cell(visit.roomId()).kind() == DungeonLayout.Kind.BOSS && cleared.contains(visit.roomId()));
        }
        if (game.phase() == GameSnapshot.Phase.TRANSITION || game.phase() == GameSnapshot.Phase.CLEARED) {
            require(stageCleared);
        }
        return layout;
    }

    // 두 스냅샷 사이의 방 방문과 스테이지 변경이 가능한지 검사한다.
    private static void verifyRoomChange(GameSnapshot before, GameSnapshot after, DungeonLayout layout) {
        GameSnapshot.RoomVisit previous = before.roomVisit();
        GameSnapshot.RoomVisit next = after.roomVisit();
        if (next.equals(previous)) {
            require(after.stageId() == before.stageId());
            return;
        }
        require(after.tick() > before.tick() && next.number() - 1 == previous.number());
        if (after.stageId() == before.stageId()) {
            require(after.dungeon().clearedRooms().contains(previous.roomId())
                    && layout.connects(previous.roomId(), next.roomId()));
        } else {
            require(after.stageId() == before.stageId() + 1 && next.roomId().equals(layout.cells().getFirst().id()));
        }
    }

    // 경기 또는 스냅샷 검증 조건이 깨지면 예외를 던진다.
    private static void require(boolean valid) {
        if (!valid) { throw new IllegalArgumentException("Unexpected match or checkpoint"); }
    }
}
