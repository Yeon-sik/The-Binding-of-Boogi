import java.util.function.Consumer;

/** 검증된 보스 자세와 게임 틱으로 공격 하나의 예고와 발동을 구분한다. */
final class MvpBossSounds {
    private MvpBossSounds() { }

    static void accept(GameSnapshot before, GameSnapshot after, Consumer<MvpSound> sound) {
        if (after.phase() == GameSnapshot.Phase.ABORTED || after.phase() == GameSnapshot.Phase.FAILED) { return; }
        var previous = boss(before);
        var current = boss(after);
        if (current == null) {
            if (previous != null && before.phase() == GameSnapshot.Phase.RUNNING) { sound.accept(MvpSound.BOSS_DEFEAT); }
            return;
        }
        if (previous == null || !previous.entityId().equals(current.entityId())) {
            sound.accept(MvpSound.BOSS_WAKE);
            previous = null;
        }
        var now = MvpVscodeBossAttack.timeline(current.attack());
        if (now == null) { return; }
        var old = previous == null ? null : MvpVscodeBossAttack.timeline(previous.attack());
        boolean sameAttack = old != null && old.pattern() == now.pattern()
                && before.tick() - old.elapsed() == after.tick() - now.elapsed();
        int impact = now.pattern().windupTicks();
        if (now.elapsed() < impact) {
            if (!sameAttack) { sound.accept(MvpSound.BOSS_CHARGE); }
        } else if (!sameAttack || old.elapsed() < impact) {
            sound.accept(switch (now.pattern()) {
                case ERROR_SHOT -> MvpSound.BOSS_VOLLEY;
                case CABLE_SLAM -> MvpSound.BOSS_SLAM;
                case CABLE_SWEEP -> MvpSound.BOSS_SWEEP;
            });
        }
    }

    private static GameSnapshot.Monster boss(GameSnapshot world) {
        if (world != null) {
            for (var monster : world.monsters()) {
                if (MvpVscodeBossAttack.KIND_ID.equals(monster.kindId())) { return monster; }
            }
        }
        return null;
    }
}
