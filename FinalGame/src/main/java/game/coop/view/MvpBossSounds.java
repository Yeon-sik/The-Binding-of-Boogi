import java.util.function.Consumer;

/** 검증된 보스 자세와 게임 틱으로 공격 하나의 예고와 발동을 구분한다. */
final class MvpBossSounds {
    private MvpBossSounds() { }

    private record Cue(long attackStart, MvpSound sound) { }

    // 전후 스냅샷에서 보스 등장, 패턴 전환과 처치를 찾아 효과음을 낸다.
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
        Cue now = cue(current, after.tick());
        if (now != null && (previous == null || !now.equals(cue(previous, before.tick())))) {
            sound.accept(now.sound());
        }
    }

    // 보스 종류와 공격 시점에 맞는 효과음 신호를 고른다.
    private static Cue cue(GameSnapshot.Monster monster, long tick) {
        if (MvpClaudeBossAttack.KIND_ID.equals(monster.kindId())) {
            var time = MvpClaudeBossAttack.timeline(monster.attack());
            if (time == null) { return null; }
            MvpSound sound = switch (time.pattern()) {
                case PAPER -> time.elapsed() >= MvpClaudeBossAttack.PAPER_RELEASE_TICK ? MvpSound.BOSS_VOLLEY : MvpSound.BOSS_CHARGE;
                case BEAM -> MvpClaudeBossAttack.bodyFrame(time) >= MvpClaudeBossAttack.BEAM_HIT_FRAME ? MvpSound.BOSS_BEAM : MvpSound.BOSS_CHARGE;
                case SLAM_PLUS, SLAM_X -> time.elapsed() >= MvpClaudeBossAttack.SLAM_HIT_TICK ? MvpSound.BOSS_SLAM : MvpSound.BOSS_CHARGE;
                case TRANSFORM -> MvpSound.BOSS_SHIFT;
                case IDLE -> null;
            };
            return sound == null ? null : new Cue(tick - time.elapsed(), sound);
        }
        var time = MvpVscodeBossAttack.timeline(monster.attack());
        if (time == null) { return null; }
        MvpSound impact = switch (time.pattern()) {
            case ERROR_SHOT -> MvpSound.BOSS_VOLLEY;
            case CABLE_SLAM -> MvpSound.BOSS_SLAM;
            case CABLE_SWEEP -> MvpSound.BOSS_SWEEP;
        };
        return new Cue(tick - time.elapsed(), time.elapsed() < time.pattern().windupTicks() ? MvpSound.BOSS_CHARGE : impact);
    }

    // 공개 게임 상태에서 현재 보스 몬스터를 찾는다.
    private static GameSnapshot.Monster boss(GameSnapshot world) {
        if (world != null) {
            for (var monster : world.monsters()) {
                if (MvpVscodeBossAttack.KIND_ID.equals(monster.kindId())
                        || MvpClaudeBossAttack.KIND_ID.equals(monster.kindId())) { return monster; }
            }
        }
        return null;
    }
}
