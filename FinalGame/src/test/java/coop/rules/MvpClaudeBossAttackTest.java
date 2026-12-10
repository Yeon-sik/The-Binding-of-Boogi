import java.util.List;

/** 클로드 패턴과 변신을 실제 게임 입력 및 공유 판정으로 검사한다. */
public final class MvpClaudeBossAttackTest {
    private MvpClaudeBossAttackTest() { }

    public static void main(String[] args) {
        volleyAndTransformation();
        fourBeams();
        slamWaves();
        randomSlamsAndCombos();
        repetitionLimit();
        realMatch();
        System.out.println("ALL CLAUDE BOSS TESTS PASSED: volleys, four beams, random slams, awakened combos, repeat limit, transformation and real combat");
    }

    private static void volleyAndTransformation() {
        var attack = new MvpClaudeBossAttack(0, 0);
        check(!attack.tryStart(19, 400, 200, 50, 200), "Entry gives one second of grace");
        check(attack.tryStart(20, 400, 200, 50, 200), "A far off-axis target selects paper");
        check(attack.releasedAt(37).isEmpty() && attack.releasedAt(38).size() == 3, "Three notes release together after the native windup");
        check(MvpClaudeBossAttack.bodyFrame(MvpClaudeBossAttack.timeline(attack.pose(38))) == 6,
                "The release pose matches the projectile spawn tick");
        var volley = attack.releasedAt(38);
        check(Math.abs(volley.get(1).dx() + 12) < 0.001 && Math.abs(volley.get(1).dy()) < 0.001,
                "Paper aims at the original target");
        check(volley.getFirst().x() == 376 && volley.getLast().x() == 424 && volley.get(1).y() == 197,
                "The first phase uses the native three emission positions");
        check(!attack.tryStart(21, 400, 200, 410, 210), "A moving target cannot replace an active pattern");
        check(!attack.startSecondPhase(39, 301) && attack.startSecondPhase(40, 300), "Only half health triggers the second phase");
        check(attack.takeAttackCleanup() && !attack.takeAttackCleanup(), "Old attacks are cleaned exactly once");
        check(attack.invulnerable(40) && attack.invulnerable(73) && !attack.invulnerable(74), "Invulnerability covers exactly the transformation");
        check(attack.releasedAt(58).isEmpty() && !attack.tryStart(73, 400, 200, 50, 200), "Transformation cannot fire or begin another attack");
        check(!attack.startSecondPhase(74, 200) && !attack.tryStart(87, 400, 200, 50, 200), "The second phase is permanent and has recovery");
        check(attack.tryStart(88, 400, 200, 50, 200), "The second phase resumes normal attacks");
        var five = attack.releasedAt(106);
        check(five.size() == 5 && five.stream().allMatch(s -> Math.abs(Math.hypot(s.dx(), s.dy()) - 14.4) < 0.001),
                "The awakened volley has five faster notes");
        check(MvpClaudeBossAttack.timeline(attack.pose(106)).phaseTwo(), "The snapshot carries the awakened state");
        check(MvpClaudeBossAttack.timeline(new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, 1024)) == null,
                "Unknown attack timeline encodings do not become hazards");
    }

    private static void fourBeams() {
        for (var facing : GameSnapshot.Facing.values()) {
            var attack = new MvpClaudeBossAttack(0, 0);
            int tx = facing == GameSnapshot.Facing.LEFT ? 160 : facing == GameSnapshot.Facing.RIGHT ? 640 : 400;
            int ty = facing == GameSnapshot.Facing.UP ? -40 : facing == GameSnapshot.Facing.DOWN ? 430 : 140;
            check(attack.tryStart(20, 400, 200, tx, ty), "Beam target is accepted");
            var time = MvpClaudeBossAttack.timeline(attack.pose(20));
            check(time.pattern() == MvpClaudeBossAttack.Pattern.BEAM && time.facing() == facing, "A reachable cardinal target selects the matching beam");
            check(MvpClaudeBossAttack.beam(attack.pose(25), 400, 200) == null, "The head turn precedes the visible warning");
            var warning = MvpClaudeBossAttack.beam(attack.pose(35), 400, 200);
            check(warning != null && !warning.damaging() && !warning.hits(tx - 14, ty - 14, 28), "Warning rails never damage players");
            var opening = MvpClaudeBossAttack.beam(attack.pose(36), 400, 200);
            var full = MvpClaudeBossAttack.beam(attack.pose(37), 400, 200);
            check(opening.damaging() && !opening.hits(tx - 14, ty - 14, 28) && full.hits(tx - 14, ty - 14, 28),
                    "The opening beam grows to its full native length before reaching distant players");
            check(Math.abs(full.x() - warning.x()) < 0.001 && Math.abs(full.y() - warning.y()) < 0.001,
                    "The warning and firing eye stay locked together");
            check(!MvpClaudeBossAttack.beam(attack.pose(44), 400, 200).damaging(), "Fading light stops damaging players");
            int offX = (int) Math.round(full.x() + MvpClaudeBossAttack.dx(facing) * 120 + (MvpClaudeBossAttack.dx(facing) == 0 ? 35 : 0));
            int offY = (int) Math.round(full.y() + MvpClaudeBossAttack.dy(facing) * 120 + (MvpClaudeBossAttack.dy(facing) == 0 ? 35 : 0));
            check(!full.hits(offX, offY, 1), "The beam does not damage outside its drawn profile");
        }
    }

    private static void slamWaves() {
        var attack = new MvpClaudeBossAttack(0, 0);
        check(attack.tryStart(20, 400, 200, 450, 300), "A nearby target selects the two-hand slam");
        var layout = MvpClaudeBossAttack.timeline(attack.pose(20)).pattern();
        check(layout.slam(), "A nearby target selects a slam layout");
        check(MvpClaudeBossAttack.pulses(attack.pose(36), 400, 200).stream().noneMatch(MvpClaudeBossAttack.Pulse::damaging),
                "All thirteen ground warnings remain harmless before impact");
        var first = MvpClaudeBossAttack.pulses(attack.pose(37), 400, 200);
        check(first.size() == 13 && first.stream().filter(MvpClaudeBossAttack.Pulse::damaging).count() == 1, "The hand impact precedes the outer rings");
        var all = MvpClaudeBossAttack.pulses(attack.pose(43), 400, 200);
        check(all.size() == 13 && all.stream().allMatch(MvpClaudeBossAttack.Pulse::damaging), "Three outward rings follow at 100ms intervals");
        check(all.stream().anyMatch(p -> layout == MvpClaudeBossAttack.Pattern.SLAM_PLUS
                ? p.x() == 634 && p.y() == 281 : p.x() == 565 && p.y() == 446),
                "Both layouts use the authored outermost offsets");
        check(MvpClaudeBossAttack.pulses(attack.pose(51), 400, 200).isEmpty(), "No ground hazard survives its final wave");
        attack.startSecondPhase(60, 300);
        check(attack.tryStart(108, 400, 200, 450, 300), "Awakened slam starts after transforming");
        var firstLayout = MvpClaudeBossAttack.timeline(attack.pose(108)).pattern();
        check(firstLayout.slam() && !attack.tryStart(140, 400, 200, 50, 200), "The first slam completes before the second starts");
        check(attack.tryStart(141, 400, 200, 50, 200), "The second slam starts immediately even if the target retreats");
        var second = MvpClaudeBossAttack.timeline(attack.pose(141));
        check(second.pattern().slam() && second.pattern() != firstLayout && second.elapsed() == 0 && second.phaseTwo(),
                "The second slam restarts its warning with the opposite layout and keeps the awakened state");
        check(MvpClaudeBossAttack.pulses(attack.pose(157), 400, 200).stream().noneMatch(MvpClaudeBossAttack.Pulse::damaging)
                && MvpClaudeBossAttack.pulses(attack.pose(158), 400, 200).stream().anyMatch(MvpClaudeBossAttack.Pulse::damaging),
                "The second hit has its own complete warning before damage");
        check(MvpClaudeBossAttack.pulses(attack.pose(164), 400, 200).stream().anyMatch(p -> second.pattern() == MvpClaudeBossAttack.Pattern.SLAM_PLUS
                ? p.x() == 634 && p.y() == 281 : p.x() == 565 && p.y() == 446), "The opposite wave preserves its authored geometry");
        check(attack.releasedAt(159).isEmpty() && !attack.tryStart(174, 400, 200, 50, 200)
                && !attack.tryStart(187, 400, 200, 50, 200), "No projectile or third slam interrupts the combo recovery");
        check(attack.tryStart(188, 400, 200, 50, 200)
                && MvpClaudeBossAttack.timeline(attack.pose(188)).pattern() == MvpClaudeBossAttack.Pattern.PAPER,
                "Only after both hits and recovery does normal distance selection resume");
    }

    private static void randomSlamsAndCombos() {
        for (boolean second : new boolean[] {false, true}) {
            var first = new MvpClaudeBossAttack(0, 3819);
            var sameSeed = new MvpClaudeBossAttack(0, 3819);
            if (second) { first.startSecondPhase(0, 300); sameSeed.startSecondPhase(0, 300); }
            int plus = 0, diagonal = 0;
            boolean repeated = false;
            MvpClaudeBossAttack.Pattern previous = null;
            long tick = second ? 48 : 20;
            for (int i = 0; i < 32; i++) {
                check(first.tryStart(tick, 400, 200, 450, 300) && sameSeed.tryStart(tick, 400, 200, 450, 300),
                        "Each slam or two-hit combo can start after recovery");
                var pattern = MvpClaudeBossAttack.timeline(first.pose(tick)).pattern();
                check(pattern.slam() && first.pose(tick).equals(sameSeed.pose(tick)), "The match seed reproduces random layouts");
                if (pattern == MvpClaudeBossAttack.Pattern.SLAM_PLUS) { plus++; } else { diagonal++; }
                repeated |= pattern == previous;
                previous = pattern;
                tick += 33;
                if (second) {
                    check(first.tryStart(tick, 400, 200, 50, 200) && sameSeed.tryStart(tick, 400, 200, 50, 200),
                            "Every awakened combo guarantees a second hit");
                    var follow = MvpClaudeBossAttack.timeline(first.pose(tick)).pattern();
                    check(follow.slam() && follow != pattern && first.pose(tick).equals(sameSeed.pose(tick)),
                            "The combo covers both layouts in a deterministic order");
                    tick += 33;
                }
                check(!first.tryStart(tick, 400, 200, 450, 300), "Recovery follows the final hit of each attack");
                tick += 14;
                check(first.tryStart(tick, 400, 200, 50, 200) && sameSeed.tryStart(tick, 400, 200, 50, 200)
                        && MvpClaudeBossAttack.timeline(first.pose(tick)).pattern() == MvpClaudeBossAttack.Pattern.PAPER,
                        "A ranged attack separates random-layout samples without counting the second slam twice");
                tick += MvpClaudeBossAttack.Pattern.PAPER.duration + 14;
            }
            check(plus > 0 && diagonal > 0 && repeated, "Both random starts occur, including repeats instead of forced alternation");
        }
        boolean plus = false, diagonal = false;
        for (long seed = 0; seed < 32; seed++) {
            var attack = new MvpClaudeBossAttack(0, seed * 0x9E3779B97F4A7C15L);
            attack.startSecondPhase(0, 300); attack.tryStart(48, 400, 200, 450, 300);
            if (MvpClaudeBossAttack.timeline(attack.pose(48)).pattern() == MvpClaudeBossAttack.Pattern.SLAM_PLUS) { plus = true; }
            else { diagonal = true; }
        }
        check(plus && diagonal, "The first awakened combo may start with either layout across match seeds");
    }

    private static void repetitionLimit() {
        for (boolean second : new boolean[] {false, true}) {
            for (var wanted : List.of(MvpClaudeBossAttack.Pattern.PAPER, MvpClaudeBossAttack.Pattern.BEAM,
                    MvpClaudeBossAttack.Pattern.SLAM_PLUS)) {
                var attack = new MvpClaudeBossAttack(0, 3819);
                if (second) { attack.startSecondPhase(0, 300); }
                int tx = wanted.slam() ? 450 : wanted == MvpClaudeBossAttack.Pattern.BEAM ? 160 : 50;
                int ty = wanted.slam() ? 300 : wanted == MvpClaudeBossAttack.Pattern.BEAM ? 140 : 200;
                long tick = second ? 48 : 20;
                for (int i = 0; i < 2; i++) {
                    check(attack.tryStart(tick, 400, 200, tx, ty), "The preferred attack may start twice in each phase");
                    var actual = MvpClaudeBossAttack.timeline(attack.pose(tick)).pattern();
                    check(wanted.slam() ? actual.slam() : actual == wanted, "Both slam layouts count as the same action");
                    check(!attack.tryStart(tick + 1, 400, 200, tx, ty), "An active attack retry does not consume a repetition");
                    tick += actual.duration;
                    if (second && wanted.slam()) {
                        check(attack.tryStart(tick, 400, 200, 50, 200), "Each allowed slam combo retains its second hit");
                        var follow = MvpClaudeBossAttack.timeline(attack.pose(tick)).pattern();
                        check(follow.slam() && follow != actual, "The second hit changes layout without counting as a new action");
                        tick += follow.duration;
                    }
                    tick += 14;
                }
                if (wanted == MvpClaudeBossAttack.Pattern.PAPER) {
                    check(!attack.tryStart(tick, 400, 200, tx, ty) && MvpClaudeBossAttack.idle(attack.pose(tick)),
                            "After two paper volleys the boss approaches instead of firing a third or aiming an unreachable beam");
                    check(attack.tryStart(tick + 1, 400, 200, 160, 140)
                            && MvpClaudeBossAttack.timeline(attack.pose(tick + 1)).pattern() == MvpClaudeBossAttack.Pattern.BEAM,
                            "A newly reachable beam breaks the paper streak");
                } else {
                    check(attack.tryStart(tick, 400, 200, tx, ty)
                            && MvpClaudeBossAttack.timeline(attack.pose(tick)).pattern() == MvpClaudeBossAttack.Pattern.PAPER,
                            "A third beam or slam bundle becomes a paper volley");
                    check(!attack.tryStart(tick + 33, 400, 200, tx, ty), "A replaced combo has no leftover second slam");
                }
            }
        }
        var attack = new MvpClaudeBossAttack(0, 1);
        attack.tryStart(20, 400, 200, 160, 140);
        attack.tryStart(69, 400, 200, 160, 140);
        attack.startSecondPhase(104, 300);
        check(attack.tryStart(152, 400, 200, 160, 140)
                && MvpClaudeBossAttack.timeline(attack.pose(152)).pattern() == MvpClaudeBossAttack.Pattern.BEAM,
                "Transformation starts a fresh attack streak");
    }

    private static void realMatch() {
        var module = MvpGameModule.claudePractice();
        var driver = startedBoss(module);
        var isolated = startedBoss(module);
        var untouched = game(isolated);
        check(boss(driver).hp() == 600 && boss(driver).maxHp() == 600, "A real practice room spawns the final boss");
        boolean transformed = false;
        for (int i = 0; i < 220; i++) {
            var time = MvpClaudeBossAttack.timeline(boss(driver).attack());
            if (time.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM) { transformed = true; break; }
            attackStep(driver);
        }
        check(transformed && boss(driver).hp() == 300, "Real projectiles trigger transformation at half health");
        var transforming = boss(driver);
        check(game(driver).bullets().stream().noneMatch(GameSnapshot.Bullet::hostile), "The transition clears the old projectile attack");
        driver.submit("P1", new GameInput.Move(0, 0));
        for (int i = 1; i < 34; i++) {
            driver.submit("P1", new GameInput.Attack(1, 0)); driver.step();
            check(boss(driver).hp() == 300 && boss(driver).x() == transforming.x() && boss(driver).y() == transforming.y(),
                    "The transforming boss is fixed in place and cannot be skipped by continued fire");
        }
        driver.step();
        check(MvpClaudeBossAttack.timeline(boss(driver).attack()).phaseTwo(), "The awakened state remains after transformation");
        check(game(isolated).equals(untouched), "Boss state is isolated between matches sharing one module");
        MvpDungeonTest.fight(driver);
        check(game(driver).monsters().isEmpty() && game(driver).bullets().stream().noneMatch(GameSnapshot.Bullet::hostile)
                && game(driver).phase() == GameSnapshot.Phase.RUNNING, "Death opens the room and clears attacks without leaving the stage");
        MvpStageExitTest.useExit(driver, "P1");
        for (int i = 0; i < 40; i++) { driver.step(); }
        check(game(driver).stageId() == 2 && game(driver).bullets().isEmpty(), "No previous boss attack survives stage travel");
    }

    static void attackStep(GameModuleDriver<MvpGameModule.State> driver) {
        var player = game(driver).players().getFirst();
        var monster = boss(driver);
        int dx = monster.x() - player.x() - 14, dy = monster.y() - player.y() - 14;
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        driver.submit("P1", new GameInput.Move(!horizontal && Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                horizontal && Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
        driver.submit("P1", new GameInput.Attack(horizontal ? dx >= 0 ? 1 : -1 : 0, horizontal ? 0 : dy >= 0 ? 1 : -1));
        driver.step();
    }

    static GameModuleDriver<MvpGameModule.State> startedBoss() { return startedBoss(MvpGameModule.claudePractice()); }

    private static GameModuleDriver<MvpGameModule.State> startedBoss(MvpGameModule module) {
        var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", "4".repeat(32), List.of("P1", "P2"), 0));
        driver.setReady("P1", true); driver.setReady("P2", true);
        int targetY = MvpRoomGrid.DUNGEON.centerY() - 14;
        boolean aligned = false;
        for (int i = 0; i < 160 && game(driver).roomVisit().roomId().equals("START"); i++) {
            var player = game(driver).players().getFirst();
            if (Math.abs(player.y() - targetY) <= 12) { aligned = true; }
            driver.submit("P1", new GameInput.Move(aligned ? 1 : 0, aligned ? 0 : Integer.signum(targetY - player.y()))); driver.step();
        }
        check(game(driver).roomVisit().roomId().equals("BOSS") && boss(driver).kindId().equals("claude"), "Practice enters Claude through a real doorway");
        return driver;
    }

    static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    static GameSnapshot.Monster boss(GameModuleDriver<?> driver) { return game(driver).monsters().getFirst(); }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
