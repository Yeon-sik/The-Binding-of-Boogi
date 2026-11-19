package networkgame.game.coop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import networkgame.game.api.GameInput;
import networkgame.game.api.GameModule;
import networkgame.game.api.GameSnapshot;
import networkgame.game.api.RewardGrant;
import networkgame.game.api.StepResult;

// 골드에 접촉하면 보상이 생기고 같은 스테이지에서 중복 지급되지 않는지 확인한다.
/** 서버 위치 판정, 동시 접촉 및 스테이지별 한 번 지급을 검사한다. */
public final class MvpGoldTest {
    private MvpGoldTest() { }
    public static void main(String[] args) {
        var module = new MvpGameModule();
        var setup = MvpGameModule.PLAN.setup("R1", "1".repeat(32), List.of("P1", "P2"), 0);
        var state = module.start(setup).nextState();
        check(module.snapshot(state).pickups().size() == 1, "one pickup per stage");
        check(module.advance(state, 1).rewards().isEmpty(), "no remote pickup without contact");
        List<RewardGrant> grants = new ArrayList<>();
        // P1과 P2가 같은 틱에 닿도록 출발 위치를 맞춘다.
        for (int i = 0; i < 4; i++) {
            move(module, state, "P1", 1, 0);
            grants.addAll(step(module, state).rewards());
        }
        for (int i = 0; i < 4; i++) {
            move(module, state, "P1", 1, 0);
            move(module, state, "P2", 1, 0);
            grants.addAll(step(module, state).rewards());
        }
        check(grants.equals(List.of(new RewardGrant("stage-1-gold", "P1", 10, Map.of()))),
                "simultaneous overlap awards once in fixed participant order");
        check(module.snapshot(state).pickups().isEmpty(), "collected object disappears");
        move(module, state, "P1", 0, 0); move(module, state, "P2", 0, 0);
        for (int i = 0; i < 10; i++) { check(step(module, state).rewards().isEmpty(), "no repeat payout"); }
        fight(module, state);
        check(module.snapshot(state).phase() == GameSnapshot.Phase.TRANSITION, "stage one cleared");
        while (module.snapshot(state).phase() == GameSnapshot.Phase.TRANSITION) {
            check(step(module, state).rewards().isEmpty(), "no transition reward");
        }
        check(module.snapshot(state).pickups().getFirst().entityId().equals("G2"), "fresh object in stage two");
        for (int i = 0; i < 5; i++) {
            move(module, state, "P2", 1, 0);
            grants.addAll(step(module, state).rewards());
        }
        check(grants.size() == 2 && grants.get(1).equals(new RewardGrant("stage-2-gold", "P2", 10, Map.of())),
                "second stage belongs to actual collector");
        module.abort(state, GameModule.AbortReason.PLAYER_LEFT);
        check(module.snapshot(state).pickups().isEmpty() && step(module, state).rewards().isEmpty(),
                "terminal phase cannot award");
        var other = module.start(setup).nextState();
        check(module.snapshot(other).pickups().size() == 1, "new match resets gold");
        System.out.println("ALL GOLD PICKUP TESTS PASSED");
    }
    private static StepResult<MvpGameModule.State> step(MvpGameModule module, MvpGameModule.State state) {
        return module.advance(state, module.snapshot(state).tick() + 1);
    }
    private static void move(MvpGameModule module, MvpGameModule.State state, String player, int dx, int dy) {
        module.handle(state, new GameModule.ActorContext(player), new GameInput.Move(dx, dy));
    }
    private static void fight(MvpGameModule module, MvpGameModule.State state) {
        for (int i = 0; i < 240 && module.snapshot(state).phase() == GameSnapshot.Phase.RUNNING; i++) {
            var view = module.snapshot(state);
            var player = view.players().getFirst();
            var target = view.monsters().getFirst();
            int dx = target.x() - player.x() - 14, dy = target.y() - player.y() - 14;
            boolean horizontal = Math.abs(dx) >= Math.abs(dy);
            move(module, state, player.playerId(), !horizontal && Math.abs(dx) > 8 ? Integer.signum(dx) : 0,
                    horizontal && Math.abs(dy) > 8 ? Integer.signum(dy) : 0);
            module.handle(state, new GameModule.ActorContext(player.playerId()),
                    new GameInput.Attack(horizontal ? (dx >= 0 ? 1 : -1) : 0, horizontal ? 0 : (dy >= 0 ? 1 : -1)));
            step(module, state);
        }
    }
    private static void check(boolean ok, String message) { if (!ok) { throw new AssertionError(message); } }
}
