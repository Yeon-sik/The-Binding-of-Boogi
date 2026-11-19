package networkgame.client.view;

// 걷기 시간과 공격 시간을 따로 기록해 두 동작을 같은 순간에 재생하는 협동 화면용 애니메이션 시계다.
/** PlayerAnimation에서 옮긴 B 전용 걷기·공격 시계. 화면 EDT에서만 사용한다. */
public final class MvpPlayerAnimation {
    public enum Facing {
        DOWN("down"), LEFT("left"), RIGHT("right"), UP("up");
        private final String asset;
        Facing(String asset) { this.asset = asset; }
        public String asset() { return asset; }
        public static Facing of(int dx, int dy) {
            if (Math.abs(dx) > Math.abs(dy)) { return dx < 0 ? LEFT : RIGHT; }
            return dy < 0 ? UP : DOWN;
        }
    }
    public record Pose(Facing facing, int walkFrame, int attackFrame) { }
    private static final long WALK_FRAME = 120_000_000L;
    private static final long[] ATTACK_ENDS = {40_000_000L, 100_000_000L, 180_000_000L, 280_000_000L};
    private Facing movementFacing = Facing.DOWN;
    private Facing attackFacing = Facing.DOWN;
    private Facing aim;
    private boolean moving;
    private boolean sampled;
    private boolean attacking;
    private long sampledAt;
    private long walkTime;
    private long attackAt;

    public void movement(int dx, int dy, long now) {
        advance(now);
        boolean next = dx != 0 || dy != 0;
        if (next && !moving) { walkTime = 0; }
        if (next) { movementFacing = Facing.of(dx, dy); }
        moving = next;
    }

    public void aim(Facing direction) { aim = direction; }

    public void attack(Facing direction, long now) {
        advance(now);
        attackFacing = direction;
        attackAt = now;
        attacking = true;
        // Never rewind the gait when a shot starts or its direction changes.
    }

    // 현재 시각에 표시할 방향, 걷기 프레임, 공격 프레임을 계산한다.
    public Pose pose(long now) {
        advance(now);
        int attackFrame = -1;
        if (attacking) {
            long elapsed = Math.max(0, now - attackAt);
            for (int i = 0; i < ATTACK_ENDS.length; i++) {
                if (elapsed < ATTACK_ENDS[i]) { attackFrame = i; break; }
            }
            if (attackFrame < 0) { attacking = false; }
        }
        Facing facing = attackFrame >= 0 ? attackFacing : aim != null ? aim : movementFacing;
        return new Pose(facing, moving ? (int) (walkTime / WALK_FRAME % 4) : -1, attackFrame);
    }

    private void advance(long now) {
        if (sampled && moving) { walkTime += Math.max(0, now - sampledAt); }
        sampled = true;
        sampledAt = now;
    }
}
