import java.util.List;

/** 공격 예고·피해와 회피를 순수 게임 드라이버로 검사한다. */
public final class MvpVscodeBossAttackTest {
    private MvpVscodeBossAttackTest() { }

    public static void main(String[] args) {
        positionSelection();
        repetitionLimit();
        timelinesAndDirections();
        frozenShotAndDodge();
        groundDamage(MvpVscodeBossAttack.Pattern.CABLE_SLAM);
        groundDamage(MvpVscodeBossAttack.Pattern.CABLE_SWEEP);
        deathAndIsolation();
        System.out.println("ALL VS CODE BOSS TESTS PASSED: position selection, repeat limit, triple volley, extended ground warnings, dodging, damage and stage-two Claude");
    }

    private static void positionSelection() {
        check(MvpVscodeBossAttack.choosePattern(400, 180, 139, 180) == MvpVscodeBossAttack.Pattern.ERROR_SHOT,
                "Targets beyond medium range receive projectiles");
        check(MvpVscodeBossAttack.choosePattern(400, 180, 140, 180) == MvpVscodeBossAttack.Pattern.CABLE_SLAM,
                "The medium-range boundary receives a ground wave");
        check(MvpVscodeBossAttack.choosePattern(400, 180, 400, 290) == MvpVscodeBossAttack.Pattern.CABLE_SWEEP,
                "A player directly below the feet receives the frontal sweep");
        check(MvpVscodeBossAttack.choosePattern(400, 180, 400, 80) == MvpVscodeBossAttack.Pattern.CABLE_SLAM
                && MvpVscodeBossAttack.choosePattern(400, 180, 510, 290) == MvpVscodeBossAttack.Pattern.CABLE_SLAM
                && MvpVscodeBossAttack.choosePattern(400, 180, 400, 390) == MvpVscodeBossAttack.Pattern.CABLE_SLAM,
                "Above, beside and farther below the boss do not select a sweep that cannot reach them");

        var attack = new MvpVscodeBossAttack(0);
        check(!attack.tryStart(15, 400, 180, 50, 180) && attack.tryStart(16, 400, 180, 50, 180), "Entry grace is 800ms");
        check(!attack.tryStart(17, 400, 180, 400, 290), "Moving during a windup does not replace the prepared pattern");
        check(attack.releasedAt(25).isEmpty() && attack.releasedAt(26).size() == 3, "Three shots release together after 500ms");
        var volley = attack.releasedAt(26);
        var center = volley.get(1);
        check(Math.abs(center.dx() + 12) < 0.001 && Math.abs(center.dy()) < 0.001, "The middle shot retains its original target");
        for (var shot : volley) {
            check(shot.x() == 400 && shot.y() == 180 && Math.abs(Math.hypot(shot.dx(), shot.dy()) - 12) < 0.001,
                    "All three shots share their muzzle and increased speed");
        }
        check(Math.abs(volley.getFirst().dy() + volley.getLast().dy()) < 0.001
                && Math.abs(volley.getFirst().dx() - 12 * Math.cos(Math.toRadians(165))) < 0.001,
                "The two side shots form a symmetric fifteen-degree spread");
        check(attack.pose(34) == null && !attack.tryStart(43, 400, 180, 400, 290), "Recovery and movement cooldown prevent immediate reattacks");
        check(attack.tryStart(44, 400, 180, 400, 290)
                && MvpVscodeBossAttack.timeline(attack.pose(44)).pattern() == MvpVscodeBossAttack.Pattern.CABLE_SWEEP,
                "The next attack is selected from the player's new position");
        check(!attack.tryStart(75, 400, 180, 50, 180) && attack.tryStart(76, 400, 180, 50, 180)
                && MvpVscodeBossAttack.timeline(attack.pose(76)).pattern() == MvpVscodeBossAttack.Pattern.ERROR_SHOT,
                "Moving away switches straight back to projectiles without a fixed cycle");
    }

    private static void repetitionLimit() {
        for (var wanted : MvpVscodeBossAttack.Pattern.values()) {
            var attack = new MvpVscodeBossAttack(0);
            int tx = wanted == MvpVscodeBossAttack.Pattern.ERROR_SHOT ? 50
                    : wanted == MvpVscodeBossAttack.Pattern.CABLE_SLAM ? 220 : 400;
            int ty = wanted == MvpVscodeBossAttack.Pattern.CABLE_SWEEP ? 290 : 180;
            long tick = 16;
            for (int i = 0; i < 2; i++) {
                check(attack.tryStart(tick, 400, 180, tx, ty), "The same action may start twice");
                check(MvpVscodeBossAttack.timeline(attack.pose(tick)).pattern() == wanted, "Position preference is retained for two attacks");
                for (int retry = 0; retry < 5; retry++) {
                    check(!attack.tryStart(tick + 1, 400, 180, tx, ty), "Rejected starts do not count as attacks");
                }
                tick += wanted.duration + MvpVscodeBossAttack.COOLDOWN_TICKS;
            }
            if (wanted == MvpVscodeBossAttack.Pattern.ERROR_SHOT) {
                check(!attack.tryStart(tick, 400, 180, tx, ty) && attack.pose(tick) == null,
                        "A third ranged volley gives way to approaching rather than an unreachable ground attack");
                check(attack.tryStart(tick + 1, 400, 180, 220, 180)
                        && MvpVscodeBossAttack.timeline(attack.pose(tick + 1)).pattern() == MvpVscodeBossAttack.Pattern.CABLE_SLAM,
                        "A different action starts as soon as a reachable target is available");
            } else {
                check(attack.tryStart(tick, 400, 180, tx, ty), "An alternative attack can start without extra waiting");
                var alternative = MvpVscodeBossAttack.timeline(attack.pose(tick)).pattern();
                check(alternative == (wanted == MvpVscodeBossAttack.Pattern.CABLE_SWEEP
                        ? MvpVscodeBossAttack.Pattern.CABLE_SLAM : MvpVscodeBossAttack.Pattern.ERROR_SHOT),
                        "The third attack changes to another reachable pattern");
                tick += alternative.duration + MvpVscodeBossAttack.COOLDOWN_TICKS;
                check(attack.tryStart(tick, 400, 180, tx, ty)
                        && MvpVscodeBossAttack.timeline(attack.pose(tick)).pattern() == wanted,
                        "An intervening action resets the repetition count");
            }
        }
    }

    private static void timelinesAndDirections() {
        for (var facing : GameSnapshot.Facing.values()) {
            var attack = new MvpVscodeBossAttack(0);
            int dx = facing == GameSnapshot.Facing.LEFT ? -180 : facing == GameSnapshot.Facing.RIGHT ? 180 : 0;
            int dy = facing == GameSnapshot.Facing.UP ? -180 : facing == GameSnapshot.Facing.DOWN ? 180 : 0;
            check(attack.tryStart(16, 400, 180, 400 + dx, 180 + dy), "Medium-range targets select a directional slam");
            var before = MvpVscodeBossAttack.ground(attack.pose(33), 400, 180);
            check(before.size() == 16 && before.stream().noneMatch(MvpVscodeBossAttack.Ground::damaging),
                    "All fan positions are visible as warnings before the strike");
            check(MvpVscodeBossAttack.ground(attack.pose(30), 400, 180).stream().noneMatch(MvpVscodeBossAttack.Ground::damaging)
                    && MvpVscodeBossAttack.bodyFrame(MvpVscodeBossAttack.timeline(attack.pose(30))) == 3,
                    "At the former 700ms strike time the boss still holds a harmless warning pose");
            var strike = MvpVscodeBossAttack.ground(attack.pose(34), 400, 180);
            var center = strike.getFirst();
            check(center.damaging() && strike.stream().filter(MvpVscodeBossAttack.Ground::damaging).count() == 1,
                    "The first impact precedes the outer rings");
            check(center.x() == MvpVscodeBossAttack.impactX(400, facing)
                    && center.y() == MvpVscodeBossAttack.impactY(180), "Each direction uses the correct hand impact anchor");
            check(MvpVscodeBossAttack.bodyFrame(MvpVscodeBossAttack.timeline(attack.pose(34))) == 4,
                    "The slam body and ground strike together after 900ms");
            var rings = MvpVscodeBossAttack.ground(attack.pose(37), 400, 180);
            check(rings.size() == 16 && rings.stream().allMatch(MvpVscodeBossAttack.Ground::damaging), "The three outer rings follow at 50ms intervals");
            var far = rings.get(12);
            check(Math.abs(far.x() - (center.x() + dx / 180.0 * 174 * 1.5)) < 0.001
                    && Math.abs(far.y() - (center.y() + dy / 180.0 * 174 * 1.5)) < 0.001,
                    "Fan rotation points toward the locked cardinal direction");
            check(attack.tryStart(53, 400, 180, 400, 290), "The next close target selects a sweep");
            check(MvpVscodeBossAttack.ground(attack.pose(63), 400, 180).stream().noneMatch(MvpVscodeBossAttack.Ground::damaging)
                    && MvpVscodeBossAttack.bodyFrame(MvpVscodeBossAttack.timeline(attack.pose(63))) == 3,
                    "At the former 500ms sweep time the warning and ready pose remain harmless");
            check(MvpVscodeBossAttack.ground(attack.pose(66), 400, 180).stream().noneMatch(MvpVscodeBossAttack.Ground::damaging)
                    && MvpVscodeBossAttack.ground(attack.pose(67), 400, 180).getFirst().damaging()
                    && MvpVscodeBossAttack.bodyFrame(MvpVscodeBossAttack.timeline(attack.pose(67))) == 4,
                    "Sweep warning and impact have separate damage windows");
            check(MvpVscodeBossAttack.ground(attack.pose(73), 400, 180).isEmpty(), "A recovered sweep has no lingering damage band");
        }
        check(MvpVscodeBossAttack.timeline(new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, 999)) == null,
                "Unknown timeline indices do not become arbitrary ground effects");
    }

    private static void frozenShotAndDodge() {
        var driver = startedBoss();
        var initial = boss(driver);
        waitFor(driver, MvpVscodeBossAttack.Pattern.ERROR_SHOT);
        var stopped = boss(driver);
        check(stopped.maxHp() == 400 && stopped.x() < initial.x(), "The real boss walks before attacking and has boss HP");
        for (int elapsed = 1; elapsed <= 10; elapsed++) {
            driver.step();
            var now = boss(driver);
            check(now.x() == stopped.x() && now.y() == stopped.y(), "The boss stays planted throughout the windup");
            check(game(driver).bullets().size() == (elapsed < 10 ? 0 : 3), "Exactly three error shots appear together at release");
        }
        var shot = game(driver).bullets().get(1);
        check(shot.hostile() && shot.ownerId().equals(stopped.entityId()) && shot.x() == stopped.x() && shot.y() == stopped.y(),
                "The projectile starts at the monitor muzzle and belongs to the boss");
        long releasedTick = game(driver).tick();
        int flightTicks = (int) Math.ceil(Math.hypot(player(driver).x() + 14 - stopped.x(), player(driver).y() + 14 - stopped.y()) / 12) + 2;
        for (int elapsed = 11; elapsed <= 18; elapsed++) { driver.step(); }
        check(boss(driver).attack() == null && boss(driver).x() < stopped.x(), "Walking resumes after attack recovery");
        long until = releasedTick + flightTicks;
        while (game(driver).tick() < until) { driver.step(); }
        check(player(driver).hp() == 100 - MvpVscodeBossAttack.SHOT_DAMAGE
                && game(driver).players().getLast().hp() == 100, "The server applies one error shot to its locked target");

        var dodging = startedBoss();
        waitFor(dodging, MvpVscodeBossAttack.Pattern.ERROR_SHOT);
        var pose = boss(dodging).attack();
        for (int i = 0; i < 3; i++) { move(dodging, 0, 1); }
        move(dodging, 0, 0);
        check(boss(dodging).attack().facing() == pose.facing(), "Target movement does not retarget the prepared shot");
        for (int i = 0; i < flightTicks + 6; i++) { dodging.step(); }
        check(game(dodging).players().stream().allMatch(p -> p.hp() == 100), "Moving between the locked three shot lanes dodges the volley");
    }

    private static void groundDamage(MvpVscodeBossAttack.Pattern wanted) {
        var driver = startedBoss();
        positionForPattern(driver, wanted);
        driver.submit("P1", new GameInput.Move(0, 0));
        int hp = player(driver).hp();
        int initialFrame = MvpVscodeBossAttack.timeline(boss(driver).attack()).elapsed();
        boolean hit = false;
        for (int frame = initialFrame + 1; frame < wanted.duration; frame++) {
            var monster = boss(driver);
            var player = player(driver);
            var pose = new GameSnapshot.MonsterAttack(monster.attack().facing(), wanted.ordinal() * 32 + frame);
            boolean inWave = MvpVscodeBossAttack.ground(pose, monster.x(), monster.y()).stream()
                    .anyMatch(area -> area.hits(player.x(), player.y(), 28));
            driver.step();
            hit |= inWave;
            check(player(driver).hp() == hp - (hit ? MvpVscodeBossAttack.GROUND_DAMAGE : 0),
                    "Only the visible wave damages the player; warning, overlap and recovery do not add damage");
        }
        check(hit, "The position-selected attack reaches its target after the warning");
    }

    static void positionForPattern(GameModuleDriver<MvpGameModule.State> driver, MvpVscodeBossAttack.Pattern wanted) {
        int stableTicks = 0;
        for (int tick = 0; tick < 350; tick++) {
            var monster = boss(driver);
            var player = player(driver);
            var time = MvpVscodeBossAttack.timeline(monster.attack());
            if (time != null && time.pattern() == wanted && time.elapsed() <= 5 && stableTicks >= 2) { return; }
            int targetX = monster.x() - (wanted == MvpVscodeBossAttack.Pattern.CABLE_SLAM ? 156 : 0);
            int targetY = (int) Math.round(MvpVscodeBossAttack.impactY(monster.y())
                    + (wanted == MvpVscodeBossAttack.Pattern.CABLE_SWEEP ? 38 * 1.5 : 0));
            int dx = targetX - player.x() - 14;
            int dy = targetY - player.y() - 14;
            move(driver, Math.abs(dx) > 8 ? Integer.signum(dx) : 0, Math.abs(dy) > 8 ? Integer.signum(dy) : 0);
            var next = player(driver);
            stableTicks = next.x() == player.x() && next.y() == player.y() ? stableTicks + 1 : 0;
        }
        throw new AssertionError("Could not reach a stable position for " + wanted + ": " + game(driver));
    }

    private static void deathAndIsolation() {
        var module = MvpGameModule.bossPractice();
        var first = startedBoss(module);
        var second = startedBoss(module);
        var untouched = game(second);
        MvpDungeonTest.fight(first);
        var clean = game(first).players().stream().filter(p -> p.hp() == p.maxHp()).map(GameSnapshot.Player::playerId).sorted().toList();
        check(!clean.isEmpty() && first.rewards().stream().map(RewardGrant::playerId).sorted().toList().equals(clean)
                && first.rewards().stream().allMatch(r -> r.items().equals(java.util.Map.of("flawless-vscode", 1L))),
                "Practice has no healing, so only full-health participants earn the flawless mark: " + clean + first.rewards());
        check(game(first).monsters().isEmpty() && game(first).bullets().stream().noneMatch(GameSnapshot.Bullet::hostile)
                && game(first).phase() == GameSnapshot.Phase.RUNNING && game(first).dungeon().clearedRooms().contains("BOSS"),
                "Death removes attacks and hostile bullets while opening the room and stairs");
        check(game(second).equals(untouched), "A shared module keeps each boss timeline in its own match state");
        MvpStageExitTest.useExit(first, "P1");
        for (int i = 0; i < 40; i++) { first.step(); }
        check(game(first).stageId() == 2 && game(first).bullets().isEmpty(), "No boss attack survives a stage change");
        enterBossRoom(first);
        check(boss(first).kindId().equals(MvpClaudeBossAttack.KIND_ID) && boss(first).maxHp() == 600,
                "Even the VS Code practice stairs lead to Claude on floor two");
    }

    static GameModuleDriver<MvpGameModule.State> startedBoss() { return startedBoss(MvpGameModule.bossPractice()); }

    private static GameModuleDriver<MvpGameModule.State> startedBoss(MvpGameModule module) {
        var driver = new GameModuleDriver<>(module, MvpGameModule.RANDOM_PLAN.setup("R1", "4".repeat(32), List.of("P1", "P2"), 0));
        driver.setReady("P1", true); driver.setReady("P2", true);
        enterBossRoom(driver);
        check(boss(driver).kindId().equals(MvpVscodeBossAttack.KIND_ID), "The first practice boss is VS Code");
        return driver;
    }

    private static void enterBossRoom(GameModuleDriver<MvpGameModule.State> driver) {
        int targetY = MvpRoomGrid.DUNGEON.centerY() - 14;
        boolean aligned = false;
        for (int i = 0; i < 160 && game(driver).roomVisit().roomId().equals("START"); i++) {
            if (Math.abs(player(driver).y() - targetY) <= 12) { aligned = true; }
            move(driver, aligned ? 1 : 0, aligned ? 0 : Integer.signum(targetY - player(driver).y()));
        }
        check(game(driver).roomVisit().roomId().equals("BOSS"),
                "Practice mode enters a real boss room through a real doorway");
    }

    private static void waitFor(GameModuleDriver<MvpGameModule.State> driver, MvpVscodeBossAttack.Pattern wanted) {
        for (int i = 0; i < 250; i++) {
            var time = MvpVscodeBossAttack.timeline(boss(driver).attack());
            if (time != null && time.pattern() == wanted) { return; }
            driver.step();
        }
        throw new AssertionError("Boss pattern did not start: " + wanted);
    }

    private static void move(GameModuleDriver<MvpGameModule.State> driver, int dx, int dy) {
        driver.submit("P1", new GameInput.Move(dx, dy)); driver.step();
    }
    private static GameSnapshot.Monster boss(GameModuleDriver<?> driver) { return game(driver).monsters().getFirst(); }
    private static GameSnapshot.Player player(GameModuleDriver<?> driver) { return game(driver).players().getFirst(); }
    private static GameSnapshot game(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
