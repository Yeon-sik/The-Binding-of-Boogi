import java.util.List;

/** 보스 처치 후 재탐험과 바닥 계단을 통한 명시적 진행을 실제 게임 입력으로 검사한다. */
public final class MvpStageExitTest {
    private MvpStageExitTest() { }

    public static void main(String[] args) {
        heldDoorOnKill();
        clearedBossRevisit();
        standingOnNewExit();
        System.out.println("ALL STAGE EXIT TESTS PASSED: walk-through, range and one shared interaction");
    }

    private static void heldDoorOnKill() {
        var driver = MvpVscodeBossAttackTest.startedBoss();
        var left = new GameInput.Move(-1,0);
        MvpDungeonTest.fight(driver, () -> driver.submit("P2", left));
        check(game(driver).roomVisit().roomId().equals("BOSS"), "kill tick left the room: " + game(driver).roomVisit());
        check(player(driver,"P2").x() == 0 && player(driver,"P2").hp() > 0, "live teammate is pushing the locked door");
        for (int i = 0; i < 8; i++) {
            driver.submit("P2", left);
            driver.step();
            check(game(driver).roomVisit().roomId().equals("BOSS"), "holding a locked door must not skip the drop");
        }
        driver.submit("P2", new GameInput.Move(0,0));
        driver.submit("P2", left);
        driver.step();
        check(game(driver).roomVisit().roomId().equals("START"), "a fresh press opens the same exit immediately");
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

        walkToExit(driver, "P1", -64);
        walkToExit(driver, "P1", 64);
        check(!inRange(driver, "P1"), "The player can walk across the stairs and out of range");
        driver.submit("P1", new GameInput.Interact());
        driver.step();
        check(game(driver).phase() == GameSnapshot.Phase.RUNNING
                && driver.lastRejections().equals(List.of(GameModule.GameError.ITEM_UNAVAILABLE)),
                "An interaction outside the stair range cannot start the transition");

        walkToExit(driver, "P1", 0);
        walkToExit(driver, "P2", 0);
        driver.submit("P2", new GameInput.Interact());
        driver.submit("P1", new GameInput.Interact());
        List<GameDomainEvent> descended = driver.step();
        check(descended.stream().filter(GameDomainEvent.StageCleared.class::isInstance).count() == 1
                && game(driver).phase() == GameSnapshot.Phase.TRANSITION
                && driver.lastRejections().equals(List.of(GameModule.GameError.NOT_PLAYING)),
                "Two interactions in one tick start a single team transition");
        for (int i = 1; i < MvpGameRules.TRANSITION_TICKS; i++) {
            driver.step();
            check(game(driver).phase() == GameSnapshot.Phase.TRANSITION, "The transition gives the client its full animation time");
        }
        driver.step();
        check(game(driver).stageId() == 2 && game(driver).players().stream().allMatch(p -> p.y() == 100),
                "Both players reach the next stage with entry positions reset");
        GameSnapshot first = game(driver);
        driver.step();
        check(game(driver).players().equals(first.players()), "The new stage has no carried input or momentum");
    }

    private static void standingOnNewExit() {
        var driver = bossRoom(MvpGameModule.fixedRooms());
        walkToExit(driver, "P1", 0);
        driver.submit("P1", new GameInput.Interact());
        driver.step();
        check(driver.lastRejections().equals(List.of(GameModule.GameError.ITEM_UNAVAILABLE)),
                "The boss still guards the stairs even if the player interacts at their position");
        for (int i = 0; i < 160 && !game(driver).monsters().isEmpty(); i++) {
            var player = game(driver).players().getFirst();
            var monster = game(driver).monsters().getFirst();
            int dx = monster.x() - player.x() - 14;
            int dy = monster.y() - player.y() - 14;
            driver.submit("P1", Math.abs(dx) >= Math.abs(dy) ? new GameInput.Attack(dx >= 0 ? 1 : -1, 0)
                    : new GameInput.Attack(0, dy >= 0 ? 1 : -1));
            driver.step();
        }
        check(game(driver).monsters().isEmpty() && inRange(driver, "P1"),
                "The boss can be defeated while the player stands on the future stairs");
        for (int i = 0; i < 50; i++) { driver.step(); }
        check(game(driver).phase() == GameSnapshot.Phase.RUNNING, "New stairs under a standing player do not activate");
        driver.submit("P1", new GameInput.Interact());
        driver.step();
        check(game(driver).phase() == GameSnapshot.Phase.TRANSITION, "A player already on the stairs can interact");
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
        walkToExit(driver, id, 0);
        driver.submit(id, new GameInput.Interact());
        var events = driver.step();
        check(game(driver).phase() == GameSnapshot.Phase.TRANSITION || game(driver).phase() == GameSnapshot.Phase.CLEARED,
                "Interacting with the open stairs advances the stage");
        return events;
    }

    private static void walkToExit(GameModuleDriver<MvpGameModule.State> driver, String id, int offsetX) {
        var room = MvpRoomGrid.sizeOf(game(driver));
        int targetX = MvpStageExit.centerX(room) - MvpGameRules.PLAYER_SIZE / 2 + offsetX;
        int targetY = MvpStageExit.centerY(room) - MvpGameRules.PLAYER_SIZE / 2;
        for (int i = 0; i < 150 && game(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            var player = player(driver, id);
            int dx = targetX - player.x(), dy = targetY - player.y();
            if (Math.abs(dx) <= 8 && Math.abs(dy) <= 8) {
                driver.submit(id, new GameInput.Move(0, 0));
                return;
            }
            driver.submit(id, new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                    Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
            driver.step();
        }
        throw new AssertionError("Walking to the expected position keeps the stage running");
    }

    private static boolean inRange(GameModuleDriver<?> driver, String id) {
        var player = player(driver, id);
        return MvpStageExit.inRange(MvpRoomGrid.sizeOf(game(driver)), player.x(), player.y());
    }

    private static GameSnapshot.Player player(GameModuleDriver<?> driver, String id) {
        return game(driver).players().stream().filter(p -> p.playerId().equals(id)).findFirst().orElseThrow();
    }

    private static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
