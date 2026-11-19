package networkgame.client.view;

// v5 화면에서 방향과 경과 시간으로 걷기·공격 포즈를 계산한다.
/** Independent locomotion and attack clocks. Owned by the Swing EDT. */
public final class PlayerAnimation {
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

    // 공격 시작 시간과 방향을 기록해 걷기 동작을 이어 가면서 공격할 수 있게 한다.
    public void attack(Facing direction, long now) {
        advance(now);
        attackFacing = direction;
        attackAt = now;
        attacking = true;
        // Never rewind the gait when a shot starts or its direction changes.
    }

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
