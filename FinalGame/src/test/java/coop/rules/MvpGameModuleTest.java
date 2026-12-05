import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** B1 실제 이동·투사체·피해 검사. 시간·네트워크·화면 없이 드라이버로 틱을 진행한다. */
public final class MvpGameModuleTest {
    private MvpGameModuleTest() { }

    public static void main(String[] args) {
        setupAndReadiness();
        movementLimits();
        shortInputAndExpiry();
        dungeonInertia();
        attackDirectionAndCooldown();
        firstMonsterKill();
        glancingHit();
        simultaneousShots();
        transitionAndClear();
        contactDamageAndFailure();
        rejectionAndCancellation();
        sharedModuleAndSnapshot();
        awayPresence();
        System.out.println("ALL MVP GAME TESTS PASSED: 13 groups (java.base only; no sockets, DB or Swing)");
    }

    private static void setupAndReadiness() {
        var driver = driver(new MvpGameModule(), MvpGameModule.PLAN, 100);
        check(driver.snapshot().isEmpty(), "No game before both players are ready");
        check(driver.setReady("P1", true).isEmpty(), "One player cannot start");
        List<GameDomainEvent> events = driver.setReady("P2", true);
        check(events.equals(List.of(new GameDomainEvent.MatchStarted(List.of("P1", "P2"), 2),
                new GameDomainEvent.StageStarted(1, "stage-1"),
                new GameDomainEvent.MonsterSpawned(1, "M1", "chaser", 500, 114, 40))), "MVP start events");
        check(view(driver).tick() == 100 && view(driver).monsters().getFirst().hp() == 40,
                "Keep setup tick; spawn a real 40 HP target");
        check(view(driver).players().stream().allMatch(player -> player.hp() == 6 && player.maxHp() == 6),
                "Both players start with three full shells, six half-shell health units");
        check(driver.setReady("P2", true).isEmpty(), "Duplicate ready cannot restart");
        var module = new MvpGameModule();
        expect(IllegalArgumentException.class, () -> module.start(
                new MatchPlan("unknown", List.of("stage-1")).setup("R1", matchId(), List.of("P1", "P2"), 0)));
        expect(IllegalArgumentException.class, () -> module.start(
                new MatchPlan("mvp-1", List.of("unknown")).setup("R1", matchId(), List.of("P1", "P2"), 0)));
        pass("ready, configuration validation and ordered start");
    }

    private static void movementLimits() {
        var driver = started();
        GameSnapshot before = view(driver);
        for (int i = 0; i < 100; i++) { driver.submit("P1", new GameInput.Move(1, 0)); }
        check(view(driver).equals(before), "Input waits until a tick");
        driver.step();
        check(player(view(driver), "P1").x() - player(before, "P1").x() == 16,
                "Input spam cannot multiply the per-tick speed");
        before = view(driver);
        driver.submit("P1", new GameInput.Move(1, 1));
        driver.step();
        GameSnapshot.Player diagonal = player(view(driver), "P1");
        GameSnapshot.Player origin = player(before, "P1");
        check(diagonal.x() > origin.x() && diagonal.y() > origin.y()
                && Math.hypot(diagonal.x() - origin.x(), diagonal.y() - origin.y()) <= 16,
                "Diagonal movement obeys the same distance cap");
        for (int i = 0; i < 40; i++) {
            driver.submit("P1", new GameInput.Move(-1, -1));
            driver.step();
        }
        check(player(view(driver), "P1").x() == 0 && player(view(driver), "P1").y() == 0,
                "Clamp the player's top-left to the arena");
        for (int i = 0; i < 70; i++) {
            driver.submit("P1", new GameInput.Move(1, 1));
            driver.step();
        }
        check(player(view(driver), "P1").x() == MvpGameRules.WIDTH - MvpGameRules.PLAYER_SIZE
                && player(view(driver), "P1").y() == MvpGameRules.HEIGHT - MvpGameRules.PLAYER_SIZE,
                "The whole player stays inside the bottom-right boundary");
        pass("queued input, speed cap, diagonals and arena bounds");
    }

    private static void shortInputAndExpiry() {
        var driver = started();
        int x = player(view(driver), "P1").x();
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P1", new GameInput.Move(0, 0));
        driver.step();
        check(player(view(driver), "P1").x() == x + 16, "Press/release within a tick still moves once");
        driver.step();
        check(player(view(driver), "P1").x() == x + 16, "A short press does not keep moving");
        driver.submit("P1", new GameInput.Move(0, 1));
        driver.step();
        int y = player(view(driver), "P1").y();
        for (int i = 0; i < MvpGameRules.INPUT_TTL; i++) { driver.step(); }
        int stopped = player(view(driver), "P1").y();
        check(stopped > y, "Held input lasts between refreshes");
        driver.step();
        check(player(view(driver), "P1").y() == stopped, "Lost input refresh expires after six ticks");
        pass("short press preserved once, stale held input expires");
    }

    private static void dungeonInertia() {
        var driver = driver(MvpGameModule.randomRooms(), MvpGameModule.RANDOM_PLAN, 0);
        ready(driver);
        GameSnapshot.Player partner = player(view(driver), "P2");
        int x = player(view(driver), "P1").x();
        driver.submit("P1", new GameInput.Move(1, 0));
        for (int distance : new int[] {12, 15, 16}) {
            driver.step();
            x += distance;
            check(player(view(driver), "P1").x() == x, "A held key quickly builds up to full speed");
        }
        driver.submit("P1", new GameInput.Move(0, 0));
        for (int distance : new int[] {6, 2, 1, 0}) {
            driver.step();
            x += distance;
            check(player(view(driver), "P1").x() == x, "Releasing the key brakes over a short, bounded distance");
        }
        check(player(view(driver), "P2").equals(partner), "Momentum belongs to the player who moved");

        driver.submit("P1", new GameInput.Move(1, 1));
        for (int i = 0; i < 3; i++) {
            GameSnapshot.Player before = player(view(driver), "P1");
            driver.step();
            GameSnapshot.Player after = player(view(driver), "P1");
            double distance = Math.hypot(after.x() - before.x(), after.y() - before.y());
            check(after.x() > before.x() && after.y() > before.y() && distance <= MvpGameRules.MOVE_SPEED,
                    "Diagonal acceleration respects the same distance cap");
        }
        GameSnapshot.Player beforeTurn = player(view(driver), "P1");
        driver.submit("P1", new GameInput.Move(0, 1));
        driver.step();
        GameSnapshot.Player corner = player(view(driver), "P1");
        check(corner.x() > beforeTurn.x() && corner.y() > beforeTurn.y(), "The old axis carries momentum into a turn");

        // Use a full-speed straight run to check a direct reversal.
        driver.submit("P1", new GameInput.Move(1, 0));
        for (int i = 0; i < 5; i++) { driver.step(); }
        beforeTurn = player(view(driver), "P1");
        driver.submit("P1", new GameInput.Move(-1, 0));
        driver.step();
        GameSnapshot.Player carrying = player(view(driver), "P1");
        check(carrying.x() == beforeTurn.x() + 6 && carrying.y() == beforeTurn.y(),
                "At full speed a reversal briefly carries the previous direction");
        driver.step();
        GameSnapshot.Player turned = player(view(driver), "P1");
        check(turned.x() < carrying.x() && turned.x() > carrying.x() - MvpGameRules.MOVE_SPEED,
                "The player begins moving back on the next tick");

        driver.submit("P1", new GameInput.Move(-1, -1));
        for (int i = 0; i < MvpGameRules.INPUT_TTL + 3; i++) { driver.step(); }
        GameSnapshot.Player stopped = player(view(driver), "P1");
        driver.step();
        check(player(view(driver), "P1").equals(stopped), "Expired input brakes to a complete stop");
        pass("dungeon movement accelerates, coasts on release, and carries momentum through turns");
    }

    private static void attackDirectionAndCooldown() {
        var driver = started();
        GameSnapshot before = view(driver);
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P1", new GameInput.Move(0, 0));
        driver.submit("P1", new GameInput.Attack(0, -1));
        driver.submit("P1", new GameInput.Attack(1, 0));
        check(view(driver).equals(before), "Queued attacks do not deal damage immediately");
        driver.step();
        GameSnapshot.Bullet bullet = view(driver).bullets().getFirst();
        check(view(driver).bullets().size() == 1
                && driver.lastRejections().equals(List.of(GameModule.GameError.COOLDOWN)),
                "Only one shot per actor is accepted in a tick");
        check(bullet.x() == player(view(driver), "P1").x() + 14
                && bullet.y() == player(view(driver), "P1").y() + 14 - 22,
                "Shot starts after movement and travels in the requested cardinal direction");
        for (int i = 0; i < 5; i++) {
            driver.submit("P1", new GameInput.Attack(0, -1));
            driver.step();
            check(driver.lastRejections().equals(List.of(GameModule.GameError.COOLDOWN)), "Six-tick shot cooldown");
        }
        driver.submit("P1", new GameInput.Attack(0, -1));
        driver.step();
        check(driver.lastRejections().isEmpty(), "Next shot is accepted exactly six ticks later");
        for (int i = 0; i < 12; i++) { driver.step(); }
        check(view(driver).monsters().getFirst().hp() == 40 && view(driver).bullets().isEmpty(),
                "Wrong-direction bullets miss and leave the arena");
        pass("cardinal projectiles, post-move origin, cooldown and misses");
    }

    private static void firstMonsterKill() {
        var driver = started();
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P1", new GameInput.Move(0, 0));
        driver.step();
        String target = view(driver).monsters().getFirst().entityId();
        driver.submit("P1", new GameInput.Attack(1, 0));
        check(driver.step().isEmpty() && view(driver).monsters().getFirst().hp() == 40,
                "A distant monster does not die on the attack request");
        for (int i = 0; i < 40 && view(driver).monsters().getFirst().hp() == 40; i++) { driver.step(); }
        check(view(driver).monsters().getFirst().hp() == 20, "First collision deals 20 damage, not a stub kill");
        GameSnapshot wounded = view(driver);
        driver.submit("P1", new GameInput.Attack(1, 0));
        List<GameDomainEvent> killed = new ArrayList<>(driver.step());
        for (int i = 0; i < 40 && view(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            killed.addAll(driver.step());
        }
        check(killed.equals(List.of(new GameDomainEvent.MonsterKilled(1, target, "P1"),
                new GameDomainEvent.StageCleared(1))), "Second real hit emits one kill and one stage clear");
        check(view(driver).monsters().isEmpty() && view(driver).bullets().isEmpty(), "Clear removes the target and shots");
        check(wounded.monsters().getFirst().hp() == 20, "Published snapshots are not live state");
        pass("movement -> projectile flight -> two hits -> first monster kill");
    }

    private static void glancingHit() {
        var driver = started();
        // 중심에서 16px 빗겨가는 경로는 원의 짧은 현을 지난다. 끝점 검사만으로는 명중을 놓칠 수 있다.
        driver.submit("P1", new GameInput.Move(0, 1));
        driver.submit("P1", new GameInput.Move(0, 0));
        driver.step();
        driver.submit("P1", new GameInput.Move(1, 0));
        driver.submit("P1", new GameInput.Move(0, 0));
        driver.step();
        driver.submit("P1", new GameInput.Attack(1, 0));
        for (int i = 0; i < 30 && view(driver).monsters().getFirst().hp() == 40; i++) { driver.step(); }
        check(view(driver).monsters().getFirst().hp() == 20, "Swept collision detects a glancing projectile");
        pass("glancing hit is detected along the projectile segment");
    }

    private static void simultaneousShots() {
        var driver = started();
        driver.submit("P1", new GameInput.Attack(1, 0));
        for (int i = 0; i < 40 && view(driver).monsters().getFirst().hp() == 40; i++) { driver.step(); }
        check(view(driver).monsters().getFirst().hp() == 20, "Prepare a wounded target through actual combat");
        driver.submit("P1", new GameInput.Attack(1, 0));
        driver.submit("P2", new GameInput.Attack(1, 0));
        List<GameDomainEvent> events = new ArrayList<>();
        for (int i = 0; i < 40 && view(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            events.addAll(driver.step());
        }
        check(events.stream().filter(GameDomainEvent.MonsterKilled.class::isInstance).count() == 1,
                "Competing lethal shots cannot duplicate a kill");
        check(events.stream().filter(GameDomainEvent.StageCleared.class::isInstance).count() == 1,
                "Competing lethal shots cannot duplicate a stage clear");
        pass("two attackers produce one kill and one stage clear");
    }

    private static void transitionAndClear() {
        var driver = started();
        List<GameDomainEvent> first = fightStage(driver);
        check(first.stream().anyMatch(GameDomainEvent.StageCleared.class::isInstance), "Stage one clears");
        long clearedAt = view(driver).tick();
        for (int i = 0; i < 39; i++) {
            driver.submit("P1", new GameInput.Move(1, 0));
            driver.submit("P2", new GameInput.Attack(1, 0));
            check(driver.step().isEmpty(), "No early stage start");
            check(driver.lastRejections().equals(List.of(GameModule.GameError.NOT_PLAYING, GameModule.GameError.NOT_PLAYING)),
                    "Transition inputs are rejected");
        }
        List<GameDomainEvent> next = driver.step();
        check(next.equals(List.of(new GameDomainEvent.StageStarted(2, "stage-2"),
                new GameDomainEvent.MonsterSpawned(2, "M2", "chaser", 600, 240, 40))), "Stage two uses its definition and a fresh ID");
        check(view(driver).tick() == clearedAt + 40 && view(driver).stageId() == 2, "Exactly forty transition ticks");
        GameSnapshot reset = view(driver);
        driver.step();
        check(view(driver).players().equals(reset.players()) && view(driver).bullets().isEmpty(),
                "Previous-stage movement and attacks do not leak into the next stage");
        List<GameDomainEvent> end = fightStage(driver);
        check(end.getLast().equals(new GameDomainEvent.MatchCleared(2)), "Last stage ends the match");
        GameSnapshot finished = view(driver);
        driver.submit("P1", new GameInput.Attack(1, 0));
        check(driver.step().isEmpty() && driver.abort(GameModule.AbortReason.PLAYER_LEFT).isEmpty()
                && view(driver).equals(finished), "No extra events or changes after clear");
        pass("stage definitions, forty-tick transition, input reset and final clear");
    }

    private static void contactDamageAndFailure() {
        var driver = started();
        Set<String> down = new HashSet<>();
        Map<String, Long> lastHurt = new HashMap<>();
        List<GameDomainEvent> events = new ArrayList<>();
        int failures = 0;
        for (int i = 0; i < 1000 && !view(driver).phase().terminal(); i++) {
            GameSnapshot before = view(driver);
            for (String id : down) { driver.submit(id, new GameInput.Attack(1, 0)); }
            List<GameDomainEvent> step = driver.step();
            check(driver.lastRejections().stream().allMatch(error -> error == GameModule.GameError.PLAYER_DOWN),
                    "Downed players cannot attack");
            for (GameDomainEvent event : step) {
                if (event instanceof GameDomainEvent.PlayerDown e) {
                    check(down.add(e.playerId()), "A player dies once");
                }
                if (event instanceof GameDomainEvent.MatchFailed) { failures++; }
            }
            events.addAll(step);
            for (GameSnapshot.Player player : view(driver).players()) {
                int lost = player(before, player.playerId()).hp() - player.hp();
                check(lost == 0 || lost == 1, "Contact removes exactly one half-shell without underflow");
                if (lost > 0) {
                    Long previousTick = lastHurt.put(player.playerId(), view(driver).tick());
                    check(previousTick == null || view(driver).tick() - previousTick >= 20,
                            "Each player has twenty ticks of contact invulnerability");
                }
            }
        }
        check(view(driver).phase() == GameSnapshot.Phase.FAILED && down.size() == 2 && failures == 1,
                "Chasing monsters eventually defeat an idle team exactly once");
        check(events.stream().noneMatch(event -> event instanceof GameDomainEvent.StageCleared
                || event instanceof GameDomainEvent.MatchCleared), "A dead team never clears a stage");
        check(view(driver).bullets().isEmpty() && driver.step().isEmpty(), "Failure clears attacks and stops events");
        pass("monster chase, contact damage, player-down rejection and team failure");
    }

    private static void rejectionAndCancellation() {
        var module = new MvpGameModule();
        var state = module.start(MvpGameModule.PLAN.setup("R1", matchId(), List.of("P1", "P2"), 0)).nextState();
        GameSnapshot before = module.snapshot(state);
        StepResult<MvpGameModule.State> rejected = module.handle(state,
                new GameModule.ActorContext("P3"), new GameInput.Move(1, 0));
        check(rejected.error() == GameModule.GameError.NOT_MEMBER && rejected.nextState() == state
                && rejected.events().isEmpty() && module.snapshot(state).equals(before), "Rejection preserves state");
        expect(IllegalArgumentException.class, () -> module.advance(state, 2));
        check(module.snapshot(state).equals(before), "Invalid tick cannot mutate state");
        for (boolean transition : List.of(false, true)) {
            var driver = started();
            if (transition) { fightStage(driver); }
            driver.submit("P1", new GameInput.Attack(1, 0));
            check(driver.abort(GameModule.AbortReason.CONNECTION_LOST).equals(List.of(
                    new GameDomainEvent.MatchAborted(1, GameModule.AbortReason.CONNECTION_LOST))), "Abort once");
            GameSnapshot aborted = view(driver);
            for (int i = 0; i < 45; i++) { check(driver.step().isEmpty(), "No delayed combat or transition after abort"); }
            check(driver.abort(GameModule.AbortReason.PLAYER_LEFT).isEmpty() && view(driver).equals(aborted)
                    && aborted.bullets().isEmpty(), "Abort is idempotent and discards queued attacks");
        }
        pass("unchanged rejection, strict ticks and cancellation in combat or transition");
    }

    private static void sharedModuleAndSnapshot() {
        var module = new MvpGameModule();
        var first = driver(module, MvpGameModule.PLAN, 0);
        var second = new GameModuleDriver<>(module, new MatchPlan(MvpGameModule.PLAN.rulesVersion(), List.of("stage-2"))
                .setup("R2", "00000000000000000000000000000002", List.of("P1", "P2"), 500));
        ready(first);
        ready(second);
        GameSnapshot untouched = view(second);
        GameSnapshot published = view(first);
        first.submit("P1", new GameInput.Move(1, 0));
        first.step();
        first.abort(GameModule.AbortReason.PLAYER_LEFT);
        check(view(second).equals(untouched), "One shared module keeps separate match state and ticks");
        check(published.phase() == GameSnapshot.Phase.RUNNING && player(published, "P1").x() == 80,
                "Old snapshots stay unchanged after movement and abort");
        expect(UnsupportedOperationException.class, () -> published.players().clear());
        expect(UnsupportedOperationException.class, () -> published.monsters().clear());
        List<GameDomainEvent> events = fightStage(second);
        check(events.getLast().equals(new GameDomainEvent.MatchCleared(1)), "Stage count comes from MatchPlan");
        pass("shared module isolation, immutable snapshots and alternative match plan");
    }

    /** 재접속을 기다리는 참가자는 피해를 받지 않고 몬스터의 목표에서도 빠진다. 돌아오면 다시 목표가 된다. */
    private static void awayPresence() {
        var module = new MvpGameModule();
        var state = module.start(MvpGameModule.PLAN.setup("R1", matchId(), List.of("P1", "P2"), 0)).nextState();
        check(module.presence(state, new GameModule.ActorContext("P3"), true).error() == GameModule.GameError.NOT_MEMBER,
                "Only match members can be away");
        StepResult<MvpGameModule.State> marked = module.presence(state, new GameModule.ActorContext("P1"), true);
        check(marked.error() == null && marked.events().isEmpty() && marked.rewards().isEmpty(),
                "Presence changes publish no game events");
        state = marked.nextState();
        int full = player(module.snapshot(state), "P1").hp();
        long tick = 0;
        while (tick < 900 && player(module.snapshot(state), "P2").hp() > 0) {
            state = module.advance(state, ++tick).nextState();
            check(player(module.snapshot(state), "P1").hp() == full, "An away player is never hurt");
        }
        check(player(module.snapshot(state), "P2").hp() == 0, "Monsters keep chasing the connected player");
        check(module.snapshot(state).phase() == GameSnapshot.Phase.RUNNING,
                "An away survivor keeps the match open until the server's grace ends");
        state = module.presence(state, new GameModule.ActorContext("P1"), false).nextState();
        while (tick < 2400 && player(module.snapshot(state), "P1").hp() == full) {
            state = module.advance(state, ++tick).nextState();
        }
        check(player(module.snapshot(state), "P1").hp() < full, "A returning player is targeted again");
        pass("away players are untargeted and invulnerable until they return");
    }

    /** 공개 스냅샷만 보고 조준한다. 내부 상태·체력을 바꿔 실제 전투를 생략하지 않는다. */
    private static List<GameDomainEvent> fightStage(GameModuleDriver<MvpGameModule.State> driver) {
        List<GameDomainEvent> events = new ArrayList<>();
        for (int i = 0; i < 300 && view(driver).phase() == GameSnapshot.Phase.RUNNING; i++) {
            GameSnapshot snapshot = view(driver);
            GameSnapshot.Player player = player(snapshot, "P1");
            GameSnapshot.Monster monster = snapshot.monsters().getFirst();
            int dx = monster.x() - (player.x() + 14);
            int dy = monster.y() - (player.y() + 14);
            if (Math.abs(dx) >= Math.abs(dy)) {
                driver.submit("P1", new GameInput.Move(0, Math.abs(dy) > 8 ? Integer.signum(dy) : 0));
                driver.submit("P1", new GameInput.Attack(dx >= 0 ? 1 : -1, 0));
            } else {
                driver.submit("P1", new GameInput.Move(Math.abs(dx) > 8 ? Integer.signum(dx) : 0, 0));
                driver.submit("P1", new GameInput.Attack(0, dy >= 0 ? 1 : -1));
            }
            events.addAll(driver.step());
        }
        check(view(driver).phase() == GameSnapshot.Phase.TRANSITION || view(driver).phase() == GameSnapshot.Phase.CLEARED,
                "Real projectiles must finish the stage within the bounded combat script");
        return List.copyOf(events);
    }

    private static GameModuleDriver<MvpGameModule.State> started() {
        var driver = driver(new MvpGameModule(), MvpGameModule.PLAN, 0);
        ready(driver);
        return driver;
    }

    private static void ready(GameModuleDriver<MvpGameModule.State> driver) {
        driver.setReady("P1", true);
        driver.setReady("P2", true);
    }

    private static GameModuleDriver<MvpGameModule.State> driver(MvpGameModule module, MatchPlan plan, long tick) {
        return new GameModuleDriver<>(module, plan.setup("R1", matchId(), List.of("P1", "P2"), tick));
    }

    private static String matchId() { return "00000000000000000000000000000001"; }

    private static GameSnapshot view(GameModuleDriver<?> driver) { return driver.snapshot().orElseThrow(); }

    private static GameSnapshot.Player player(GameSnapshot snapshot, String id) {
        return snapshot.players().stream().filter(player -> player.playerId().equals(id)).findFirst().orElseThrow();
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private static void expect(Class<? extends Throwable> expected, Runnable action) {
        try { action.run(); }
        catch (Throwable error) {
            if (expected.isInstance(error)) { return; }
            throw new AssertionError("Expected " + expected.getSimpleName(), error);
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }

    private static void pass(String message) { System.out.println("PASS " + message); }
}
