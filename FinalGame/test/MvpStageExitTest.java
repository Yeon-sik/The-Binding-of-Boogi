import java.util.ArrayList;
import java.util.List;

/** 보스 처치 후 재탐험과 바닥 계단을 통한 명시적 진행을 실제 게임 입력으로 검사한다. */
public final class MvpStageExitTest {
    private MvpStageExitTest() { }

    public static void main(String[] args) {
        clearedBossRevisit();
        standingOnNewExit();
        System.out.println("ALL STAGE EXIT TESTS PASSED: boss revisits, deliberate entry and one shared transition");
    }

    private static void clearedBossRevisit() {
        MvpGameModule module = MvpGameModule.fixedRooms();
        var driver = bossRoom(module);
        List<GameDomainEvent> killed = MvpDungeonTest.fight(driver);
        check(killed.stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance), "Killing the boss does not clear the stage");
        driver.submit("P1", new GameInput.Move(0, 0));
        for (int i = 0; i < MvpGameRules.TRANSITION_TICKS + 10; i++) {
            check(driver.step().stream().noneMatch(GameDomainEvent.StageCleared.class::isInstance), "Waiting cannot descend");
        }
        check(game(driver).stageId() == 1 && game(driver).phase() == GameSnapshot.Phase.RUNNING,
                "The stage stays playable beyond the former automatic transition delay");
        MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.LEFT);
        MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.DOWN);
        MvpDungeonTest.fight(driver);
        MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.UP);
        List<GameDomainEvent> returned = MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        check(game(driver).monsters().isEmpty() && returned.stream().noneMatch(event ->
                event instanceof GameDomainEvent.MonsterSpawned || event instanceof GameDomainEvent.DungeonRoomCleared),
                "Returning to the boss does not respawn it or clear the room twice");
        check(MvpDungeonView.from(game(driver)).stageExitOpen(game(driver).phase()), "The stairs persist on a return visit");
        List<GameDomainEvent> descended = useExit(driver, "P2");
        check(descended.stream().filter(GameDomainEvent.StageCleared.class::isInstance).count() == 1
                && game(driver).phase() == GameSnapshot.Phase.TRANSITION,
                "The other live player can descend for the entire team exactly once");
        for (int i = 0; i < 40; i++) { driver.step(); }
        check(game(driver).stageId() == 2 && game(driver).players().stream().allMatch(p -> p.y() == 100),
                "Both players reach the next stage with entry positions reset");
        GameSnapshot first = game(driver);
        driver.step();
        check(game(driver).players().equals(first.players()), "The new stage has no carried input or momentum");
    }

    private static void standingOnNewExit() {
        var driver = bossRoom(MvpGameModule.fixedRooms());
        var room = MvpRoomGrid.sizeOf(game(driver));
        int targetX = MvpStageExit.centerX(room) - MvpGameRules.PLAYER_SIZE / 2;
        int targetY = MvpStageExit.centerY(room) - MvpGameRules.PLAYER_SIZE / 2;
        for (int i = 0; i < 80; i++) {
            var player = game(driver).players().getFirst();
            if (Math.abs(targetX - player.x()) <= 8 && Math.abs(targetY - player.y()) <= 8) { break; }
            driver.submit("P1", new GameInput.Move(Math.abs(targetX - player.x()) > 8 ? Integer.signum(targetX - player.x()) : 0,
                    Math.abs(targetY - player.y()) > 8 ? Integer.signum(targetY - player.y()) : 0));
            driver.step();
        }
        driver.submit("P1", new GameInput.Move(0, 0));
        for (int i = 0; i < 160 && !game(driver).monsters().isEmpty(); i++) {
            var player = game(driver).players().getFirst();
            var monster = game(driver).monsters().getFirst();
            int dx = monster.x() - player.x() - 14;
            int dy = monster.y() - player.y() - 14;
            driver.submit("P1", Math.abs(dx) >= Math.abs(dy) ? new GameInput.Attack(dx >= 0 ? 1 : -1, 0)
                    : new GameInput.Attack(0, dy >= 0 ? 1 : -1));
            driver.step();
        }
        var player = game(driver).players().getFirst();
        check(game(driver).monsters().isEmpty() && MvpStageExit.contains(room, player.x(), player.y()),
                "The boss can be defeated while the player stands on the future stairs");
        for (int i = 0; i < 50; i++) { driver.step(); }
        check(game(driver).phase() == GameSnapshot.Phase.RUNNING, "New stairs under a standing player do not activate");
        useExit(driver, "P1");
        check(game(driver).phase() == GameSnapshot.Phase.TRANSITION, "Leaving and deliberately reentering the stairs works");
    }

    private static GameModuleDriver<MvpGameModule.State> bossRoom(MvpGameModule module) {
        var driver = new GameModuleDriver<>(module, MvpGameModule.DUNGEON_PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0));
        driver.setReady("P1", true);
        driver.setReady("P2", true);
        MvpDungeonTest.fight(driver);
        MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        MvpDungeonTest.fight(driver);
        MvpDungeonTest.travel(module, driver, MvpDungeonMap.Direction.RIGHT);
        return driver;
    }

    static List<GameDomainEvent> useExit(GameModuleDriver<MvpGameModule.State> driver, String id) {
        var events = new ArrayList<GameDomainEvent>();
        var room = MvpRoomGrid.sizeOf(game(driver));
        int stage = game(driver).stageId();
        boolean leaveFirst = MvpStageExit.contains(room, player(driver, id).x(), player(driver, id).y());
        for (int i = 0; i < 150 && game(driver).phase() == GameSnapshot.Phase.RUNNING && game(driver).stageId() == stage; i++) {
            var player = player(driver, id);
            if (leaveFirst && !MvpStageExit.contains(room, player.x(), player.y())) { leaveFirst = false; }
            int dx = MvpStageExit.centerX(room) - player.x() - 14;
            int dy = MvpStageExit.centerY(room) - player.y() - 14;
            driver.submit(id, leaveFirst ? new GameInput.Move(-1, 0)
                    : new GameInput.Move(Math.abs(dx) > 6 ? Integer.signum(dx) : 0, Math.abs(dy) > 6 ? Integer.signum(dy) : 0));
            events.addAll(driver.step());
        }
        check(game(driver).phase() == GameSnapshot.Phase.TRANSITION || game(driver).phase() == GameSnapshot.Phase.CLEARED,
                "Walking into the stairs advances the stage");
        return List.copyOf(events);
    }

    private static GameSnapshot.Player player(GameModuleDriver<?> driver, String id) {
        return game(driver).players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElseThrow();
    }

    private static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
