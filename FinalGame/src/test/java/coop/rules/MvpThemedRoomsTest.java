import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** 특징 방의 실제 생성, 닭장 격리, 구멍 충돌과 전리품 회수를 검사한다. */
public final class MvpThemedRoomsTest {
    private static final MvpRoomTemplate[] ROOMS = {MvpRoomTemplate.RAT_MAZE, MvpRoomTemplate.RAT_RUNWAYS,
        MvpRoomTemplate.CHICKEN_COOPS, MvpRoomTemplate.CHICKEN_COURTYARD,
        MvpRoomTemplate.NYANG_CROSSFIRE, MvpRoomTemplate.NYANG_BARRICADES,
        MvpRoomTemplate.PIT_BRIDGES, MvpRoomTemplate.PIT_ISLANDS};
    private MvpThemedRoomsTest() { }

    public static void main(String[] args) {
        generatedRooms();
        barriersAndDrops();
        for (var template : ROOMS) { actualBattle(template); }
        System.out.println("ALL THEMED ROOM TESTS PASSED: eight generated variants, shoot-through cages and pits, reachable drops and actual combat clears");
    }

    private static void generatedRooms() {
        var seen = new HashSet<String>();
        for (long seed = 1; seed <= 512; seed++) {
            var layout = MvpDungeonMap.generate(2,seed);
            check(layout.equals(MvpDungeonMap.generate(2,seed)), "A room retains its layout and hazards for the same seed");
            for (var cell : layout.cells()) {
                var template = MvpRoomTemplate.forCell(cell); seen.add(template.name());
                if (cell.kind() == DungeonLayout.Kind.NORMAL) {
                    check(template.monsterKind(MvpDungeonMap.normalMonsterKind(cell.id())).equals(MvpDungeonMap.normalMonsterKind(cell.id())),
                            "Random selection pairs a room with its intended monster");
                }
            }
        }
        for (var template : ROOMS) { check(seen.contains(template.name()), "The live random pool includes " + template); }
    }

    private static void barriersAndDrops() {
        for (var template : ROOMS) {
            for (var tile : template.blueprint().pits()) {
                check(template.blocksMovement(tile.x(),tile.y(),28), "Pits block grounded movement");
                check(!Double.isFinite(template.shotContact(tile.centerX()-10,tile.centerY(),20,0)), "Shots cross a pit");
            }
            for (var tile : template.blueprint().fences()) {
                check(template.blocksMovement(tile.x(),tile.y(),28), "Cage fences block actors");
                check(!Double.isFinite(template.shotContact(tile.centerX()-10,tile.centerY(),20,0)), "Shots cross a cage fence");
            }
            for (var spawn : template.monsterSpawns()) {
                var drop = MvpLoot.position(template,false,spawn.centerX(),spawn.centerY(),List.of());
                check(template.playerAccessible(drop), "Drops leave inaccessible cages and islands: " + template);
            }
        }
    }

    private static void actualBattle(MvpRoomTemplate template) {
        var module = MvpGameModule.roomPractice(template);
        var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1","1".repeat(32),List.of("P1","P2"),0));
        driver.setReady("P1",true); driver.setReady("P2",true);
        MvpDungeonTest.travel(module,driver,MvpDungeonMap.Direction.RIGHT);
        check(game(driver).monsters().size() == template.monsterSpawns().size()
                && game(driver).monsters().stream().allMatch(m -> m.kindId().equals(template.monsterKind(MvpNyangAttack.KIND_ID))),
                "The real room uses its authored enemy positions and kinds: " + template);
        if (template == MvpRoomTemplate.PIT_BRIDGES) {
            var rig = new MvpItemsTest.Rig(module,driver);
            MvpItemsTest.moveTo(rig,"P1",147,147);
            for(int i=0;i<35;i++) { driver.submit("P1",new GameInput.Move(1,0));driver.step(); }
            var player=game(driver).players().getFirst();
            check(player.x()+28<=168,"Real held movement stops at the pit edge");
            check(game(driver).monsters().stream().allMatch(m -> !template.blocksMovement(m.x()-17,m.y()-17,34)),
                    "Grounded monsters also stop at pit edges");
        }
        if (template == MvpRoomTemplate.CHICKEN_COOPS) {
            for (int i = 0; i < 400; i++) {
                driver.step();
                check(game(driver).monsters().stream().allMatch(m -> (m.x()>168 && m.x()<294 || m.x()>504 && m.x()<630)
                        && m.y()>168 && m.y()<294), "Wandering chickens remain on their own pit-ringed platform");
            }
            check(game(driver).players().stream().allMatch(p -> p.hp()==6), "Isolated chickens cannot contact players across the pits");
        }
        for (int tick=0; tick<5000 && !game(driver).monsters().isEmpty() && game(driver).phase()==GameSnapshot.Phase.RUNNING; tick++) {
            var game = game(driver);
            var player = game.players().stream().filter(p -> p.hp()>0).findFirst().orElseThrow();
            command(driver,template,player,game.monsters());
            driver.step();
        }
        check(game(driver).monsters().isEmpty(), "Actual projectiles can clear " + template + ": " + game(driver).players() + " / " + game(driver).monsters());
        check(driver.snapshot(module::dungeonSnapshot).orElseThrow().doors().stream().allMatch(MvpDungeonView.Door::open),
                "Clearing a featured room unlocks its doors");
        System.out.println("PASS themed room combat: " + template);
    }

    // 실제 이동·발사 입력만 제출한다.
    private static void command(GameModuleDriver<MvpGameModule.State> driver, MvpRoomTemplate template,
            GameSnapshot.Player player, List<GameSnapshot.Monster> monsters) {
        for (var input : MvpTestNavigation.combat(template,player,monsters)) { driver.submit(player.playerId(),input); }
    }
    private static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    private static void check(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
}
