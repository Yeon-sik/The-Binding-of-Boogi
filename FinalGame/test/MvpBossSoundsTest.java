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
        claudeSequence();
        System.out.println("[PASS] both bosses, windup, skipped impact tick, duplicate state, transformation, abort and defeat");
    }

    private static void claudeSequence() {
        var sounds = new ArrayList<MvpSound>();
        GameSnapshot before = null;
        int start = 0;
        for (var pattern : MvpClaudeBossAttack.Pattern.values()) {
            for (int elapsed : new int[] {0, 1, 15, 16, 17, 19, 19, 20}) {
                int frame = 512 + pattern.ordinal() * 64 + elapsed;
                var pose = new GameSnapshot.MonsterAttack(GameSnapshot.Facing.DOWN, frame);
                var boss = new GameSnapshot.Monster("M2", MvpClaudeBossAttack.KIND_ID, 100, 100, 200, 600, pose);
                var world = new GameSnapshot(start + elapsed, GameSnapshot.Phase.RUNNING, 2, List.of(), List.of(boss), List.of());
                MvpBossSounds.accept(before, world, sounds::add);
                before = world;
            }
            start += 64;
        }
        MvpBossSounds.accept(before, new GameSnapshot(start, GameSnapshot.Phase.RUNNING, 2, List.of(), List.of(), List.of()), sounds::add);
        var expected = List.of(MvpSound.BOSS_WAKE, MvpSound.BOSS_CHARGE, MvpSound.BOSS_VOLLEY,
                MvpSound.BOSS_CHARGE, MvpSound.BOSS_BEAM, MvpSound.BOSS_CHARGE, MvpSound.BOSS_SLAM,
                MvpSound.BOSS_CHARGE, MvpSound.BOSS_SLAM, MvpSound.BOSS_SHIFT, MvpSound.BOSS_DEFEAT);
        if (!sounds.equals(expected)) { throw new AssertionError("Unexpected Claude sounds " + sounds); }
    }
}
