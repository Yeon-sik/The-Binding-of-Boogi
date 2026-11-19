package networkgame.game.coop;

// 상치의 이동을 배회와 직선 돌진으로 나누어 관리한다.
/** 상하좌우로 배회하다 열린 직선 경로에서 플레이어를 발견하면 그 방향으로 돌진한다. */
public final class MvpSangchiMovement {
    public static final String KIND_ID = "sangchi";

    private static final double WANDER_SPEED = 3.6;
    private static final double CHARGE_SPEED = 8.5;
    private static final int CHARGE_TICKS = 16;
    private static final int COOLDOWN_TICKS = 14;
    private static final double ALIGN_TOLERANCE = MvpGameRules.PLAYER_SIZE / 2.0;

    private final MvpWanderingMovement wander;
    private MvpWanderingMovement.Step charge;
    private long chargeUntil;
    private long readyAt;

    MvpSangchiMovement(long seed) { wander = MvpWanderingMovement.cardinal(seed, WANDER_SPEED, 6, 16); }

    boolean canCharge(long tick) { return charge == null && tick >= readyAt; }

    MvpWanderingMovement.Step nextStep(long tick, MvpRoomTemplate room, double x, double y, MvpDungeonMap.Direction target) {
        if (charge != null) {
            if (tick < chargeUntil && MvpWanderingMovement.fits(charge, room, x, y)) { return charge; }
            charge = null;
            readyAt = tick + COOLDOWN_TICKS;
            wander.turnNow();
        }
        if (target != null && canCharge(tick)) {
            MvpWanderingMovement.Step step = chargeStep(target);
            if (MvpWanderingMovement.fits(step, room, x, y)) {
                charge = step;
                chargeUntil = tick + CHARGE_TICKS;
                return charge;
            }
        }
        return wander.nextStep(tick, room, x, y);
    }

    // 플레이어를 향해 돌진할 수 있는 방향인지 위치 정렬과 경로를 검사한다.
    static MvpDungeonMap.Direction alignedDirection(MvpRoomTemplate room, double x, double y, double targetX, double targetY) {
        double dx = targetX - x;
        double dy = targetY - y;
        double horizontal = Math.abs(dx);
        double vertical = Math.abs(dy);
        MvpDungeonMap.Direction direction;
        if (horizontal >= vertical && horizontal > 0 && vertical <= ALIGN_TOLERANCE) {
            direction = dx < 0 ? MvpDungeonMap.Direction.LEFT : MvpDungeonMap.Direction.RIGHT;
        } else if (vertical > 0 && horizontal <= ALIGN_TOLERANCE) {
            direction = dy < 0 ? MvpDungeonMap.Direction.UP : MvpDungeonMap.Direction.DOWN;
        } else { return null; }

        // 돌진 경로 전체에 몸통 폭을 더해 기둥에 걸리는 길도 거른다.
        double travelX = direction.dx == 0 ? 0 : dx;
        double travelY = direction.dy == 0 ? 0 : dy;
        double radius = MvpGameRules.HIT_RADIUS;
        if (room.blocksMovement(x + Math.min(0, travelX) - radius, y + Math.min(0, travelY) - radius,
                Math.abs(travelX) + radius * 2, Math.abs(travelY) + radius * 2)) { return null; }
        return MvpWanderingMovement.fits(chargeStep(direction), room, x, y) ? direction : null;
    }

    private static MvpWanderingMovement.Step chargeStep(MvpDungeonMap.Direction direction) {
        return new MvpWanderingMovement.Step(direction.dx * CHARGE_SPEED, direction.dy * CHARGE_SPEED);
    }
}
