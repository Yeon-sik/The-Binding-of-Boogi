/** 한성냥의 방향 고정, 공격 모션, 단발 발사를 서버 틱으로 진행한다. */
final class MvpNyangAttack {
    static final String KIND_ID = "cat";
    static final double WALK_SPEED = 1.4;
    static final double STOP_DISTANCE = 36;
    static final int DAMAGE = MvpGameRules.PLAYER_HIT_DAMAGE;

    private static final double RANGE = 208;
    static final double SHOT_SPEED = 12;
    static final int SHOT_SIZE = 20;
    static final double SHOT_RADIUS = 3.6;
    // atlas.json의 120/280/360/540ms 프레임 경계를 50ms 틱에 맞춘다.
    private static final int OPEN_TICK = 3;
    private static final int RELEASE_TICK = 6;
    private static final int RECOVER_TICK = 8;
    private static final int END_TICK = 11;
    private static final int COOLDOWN_TICKS = 30;

    private long startedAt;
    private long readyAt;
    private Shot shot;

    record Shot(double x, double y, double dx, double dy, GameSnapshot.Facing facing) { }

    // 한성냥의 원거리 공격 동작이 진행 중인지 확인한다.
    boolean active(long tick) { return shot != null && tick - startedAt < END_TICK; }

    // 한성냥이 목표를 향해 발사할 수 있으면 공격 준비를 시작한다.
    boolean tryStart(long tick, MvpRoomTemplate room, double x, double y, double targetX, double targetY) {
        double toTargetX = targetX - x;
        double toTargetY = targetY - y;
        if (tick < readyAt || Math.hypot(toTargetX, toTargetY) > RANGE) { return false; }

        GameSnapshot.Facing facing = facing(toTargetX, toTargetY);
        int mouthInSprite = facing == GameSnapshot.Facing.UP ? 13 : 37;
        double mouthY = y + MvpGameRules.MONSTER_FEET_OFFSET
                - (MvpGameRules.MONSTER_SPRITE_FOOT_Y - mouthInSprite) * MvpGameRules.ACTOR_SPRITE_SCALE;
        double dy = targetY - mouthY;
        if (mouthY < 0 || (facing == GameSnapshot.Facing.UP && dy >= 0) || toTargetX * toTargetX + dy * toTargetY <= 0) {
            // 입이 방 밖에 있거나 대상이 입보다 가까우면 몸 중심에서 발사한다.
            mouthY = y;
            dy = toTargetY;
        }
        if (Double.isFinite(room.shotContact(x, y, 0, mouthY - y))
                || Double.isFinite(room.shotContact(x, mouthY, toTargetX, dy))) { return false; }

        double distance = Math.hypot(toTargetX, dy);
        shot = distance == 0 ? new Shot(x, mouthY, 0, SHOT_SPEED, facing)
                : new Shot(x, mouthY, toTargetX * SHOT_SPEED / distance, dy * SHOT_SPEED / distance, facing);
        startedAt = tick;
        readyAt = tick + END_TICK + COOLDOWN_TICKS;
        return true;
    }

    // 발사 시점이 되면 준비한 침 발사체를 반환한다.
    Shot releasedAt(long tick) { return active(tick) && tick - startedAt == RELEASE_TICK ? shot : null; }

    // 공격의 진행 시간에 맞는 한성냥의 방향과 자세를 계산한다.
    GameSnapshot.MonsterAttack pose(long tick) {
        if (!active(tick)) { return null; }
        long elapsed = tick - startedAt;
        int frame;
        if (elapsed < OPEN_TICK) { frame = 0; }
        else if (elapsed < RELEASE_TICK) { frame = 1; }
        else if (elapsed < RECOVER_TICK) { frame = 2; }
        else { frame = 3; }
        return new GameSnapshot.MonsterAttack(shot.facing(), frame);
    }

    // 이동 벡터의 크기가 더 큰 축으로 바라볼 방향을 정한다.
    private static GameSnapshot.Facing facing(double dx, double dy) {
        if (Math.abs(dx) > Math.abs(dy)) { return dx < 0 ? GameSnapshot.Facing.LEFT : GameSnapshot.Facing.RIGHT; }
        return dy < 0 ? GameSnapshot.Facing.UP : GameSnapshot.Facing.DOWN;
    }
}
