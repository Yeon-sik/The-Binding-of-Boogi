package networkgame.protocol;

import java.util.HashSet;
import java.util.Set;

import networkgame.game.api.ContractIds;
import networkgame.game.api.DungeonLayout;
import networkgame.game.api.GameDomainEvent;
import networkgame.game.api.GameSnapshot;
import networkgame.game.coop.MvpDungeonMap;
import networkgame.game.coop.MvpGameModule;
import networkgame.game.coop.MvpRoomTemplate;

// 방별로 받은 경기 이벤트를 모아, 어느 스냅샷까지 화면에 넘길 수 있는지 판단한다.
/** 클라이언트에서 현재 방의 원장과 스냅샷 체크포인트를 확인한다. */
public final class RoomMatchReplica {
    private final String roomId;
    private MatchLedger ledger;
    private VerifiedSnapshot latest;

    public RoomMatchReplica(String roomId) { this.roomId = ContractIds.room(roomId); }

    // 경기 시작 이벤트는 새 원장을 만들고, 이후 이벤트는 같은 경기 원장에 추가한다.
    public boolean accept(MatchLedger.Entry entry) {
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

    // 스냅샷의 순번과 해시를 원장과 비교하고 던전 상태까지 확인한 뒤 최신 사본을 갱신한다.
    public boolean accept(VerifiedSnapshot snapshot) {
        require(ledger != null && ledger.key().equals(new MatchLedger.Key(
                snapshot.roomId(), snapshot.matchId(), snapshot.rulesVersion())));
        if (latest != null && snapshot.game().tick() < latest.game().tick()) { return false; }
        ledger.verify(snapshot);
        DungeonLayout layout = verifyDungeon(snapshot);
        latest = layout == null ? snapshot : withLayout(snapshot, layout);
        return true;
    }

    public VerifiedSnapshot latest() { return latest; }

    private static VerifiedSnapshot withLayout(VerifiedSnapshot snapshot, DungeonLayout layout) {
        GameSnapshot game = snapshot.game();
        GameSnapshot.Dungeon progress = game.dungeon();
        GameSnapshot.Dungeon dungeon = new GameSnapshot.Dungeon(progress.current(), progress.visitedRooms(), progress.clearedRooms(), layout);
        GameSnapshot complete = new GameSnapshot(game.tick(), game.phase(), game.stageId(),
                game.players(), game.monsters(), game.bullets(), game.pickups(), dungeon);
        return new VerifiedSnapshot(snapshot.schemaVersion(), snapshot.roomId(), snapshot.matchId(),
                snapshot.rulesVersion(), snapshot.sequence(), snapshot.headHash(), complete);
    }

    private DungeonLayout verifyDungeon(VerifiedSnapshot snapshot) {
        GameSnapshot game = snapshot.game();
        boolean random = switch (snapshot.rulesVersion()) {
            case "mvp-random-rooms-2", "mvp-random-rooms-3", "mvp-random-rooms-4" -> true;
            default -> snapshot.rulesVersion().equals(MvpGameModule.RANDOM_PLAN.rulesVersion());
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
        if (latest != null) { verifyRoomChange(latest.game(), game, layout); }
        return random ? layout : null;
    }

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
                        require(room.parent() == -1 && visit.number() - 1 == previous);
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
                case GameDomainEvent.StageCleared finished -> {
                    require(!stageCleared && layout != null && finished.stageId() == stage && lastDiscovery != null
                            && layout.cell(lastDiscovery.roomId()).kind() == DungeonLayout.Kind.BOSS
                            && cleared.contains(lastDiscovery.roomId()));
                    stageCleared = true;
                }
                default -> { }
            }
        }
        GameSnapshot.RoomVisit visit = game.roomVisit();
        require(stage == game.stageId() && layout != null && lastDiscovery != null
                && game.dungeon().visitedRooms().equals(visited) && game.dungeon().clearedRooms().equals(cleared));
        require(visit.equals(lastDiscovery) || visit.number() > lastDiscovery.number() && visited.equals(cleared));
        if (stageCleared) { require(visit.equals(lastDiscovery) && game.phase() != GameSnapshot.Phase.RUNNING); }
        if (game.phase() == GameSnapshot.Phase.TRANSITION || game.phase() == GameSnapshot.Phase.CLEARED) {
            require(stageCleared);
        }
        return layout;
    }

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

    private static void require(boolean valid) {
        if (!valid) { throw new IllegalArgumentException("Unexpected match or checkpoint"); }
    }
}
