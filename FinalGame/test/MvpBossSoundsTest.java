import java.util.ArrayList;
import java.util.List;

public final class MvpBossSoundsTest {
    public static void main(String[] args) {
        var impacts = List.of(MvpSound.BOSS_VOLLEY, MvpSound.BOSS_SLAM, MvpSound.BOSS_SWEEP);
        int pattern = 0;
        for (int[] target : new int[][] {{700, 80}, {180, 80}, {100, 190}}) {
            var attack = new MvpVscodeBossAttack(0);
            if (!attack.tryStart(20, 100, 100, target[0], target[1])) { throw new AssertionError(); }
            int impact = 20 + MvpVscodeBossAttack.timeline(attack.pose(20)).pattern().windupTicks();
            var sounds = new ArrayList<MvpSound>();
            GameSnapshot before = null;
            for (int tick : new int[] {20, 21, impact + 1, impact + 1, impact + 2}) {
                var boss = new GameSnapshot.Monster("M1", MvpVscodeBossAttack.KIND_ID, 100, 100, 10, 400, attack.pose(tick));
                var world = new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 3, List.of(), List.of(boss), List.of());
                MvpBossSounds.accept(before, world, sounds::add);
                before = world;
            }
            for (var phase : List.of(GameSnapshot.Phase.ABORTED, GameSnapshot.Phase.CLEARED)) {
                MvpBossSounds.accept(before, new GameSnapshot(impact + 3, phase, 3, List.of(), List.of(), List.of()), sounds::add);
            }
            if (!sounds.equals(List.of(MvpSound.BOSS_WAKE, MvpSound.BOSS_CHARGE, impacts.get(pattern++), MvpSound.BOSS_DEFEAT))) {
                throw new AssertionError("Unexpected attack sequence " + sounds);
            }
        }
        System.out.println("[PASS] boss appearance, windup, skipped impact tick, duplicate state, abort and defeat");
    }
}
