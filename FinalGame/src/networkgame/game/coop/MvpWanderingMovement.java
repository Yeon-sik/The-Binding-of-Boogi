package networkgame.game.coop;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

// 몬스터가 한 방향으로 얼마 동안 움직일지 기억해 틱마다 배회 움직임을 계산한다.
/** 이동 가능한 방향을 뽑아 무작위 시간 동안 유지한다. */
final class MvpWanderingMovement {
    private static final double CHICKEN_SPEED = 2.4;
    private static final double DIAGONAL_SPEED = CHICKEN_SPEED / Math.sqrt(2);
    private static final Step STOP = new Step(0, 0);
    private static final List<Step> CHICKEN_DIRECTIONS = List.of(
            new Step(CHICKEN_SPEED, 0), new Step(DIAGONAL_SPEED, DIAGONAL_SPEED),
            new Step(0, CHICKEN_SPEED), new Step(-DIAGONAL_SPEED, DIAGONAL_SPEED),
            new Step(-CHICKEN_SPEED, 0), new Step(-DIAGONAL_SPEED, -DIAGONAL_SPEED),
            new Step(0, -CHICKEN_SPEED), new Step(DIAGONAL_SPEED, -DIAGONAL_SPEED));

    record Step(double dx, double dy) { }

    private final Random random;
    private final List<Step> directions;
    private final int minWalkTicks;
    private final int maxWalkTicks;
    private Step heading;
    private long turnAt;

    private MvpWanderingMovement(long seed, List<Step> directions, int minWalkTicks, int maxWalkTicks) {
        random = new Random(seed);
        this.directions = directions;
        this.minWalkTicks = minWalkTicks;
        this.maxWalkTicks = maxWalkTicks;
    }

    static MvpWanderingMovement chicken(long seed) {
        return new MvpWanderingMovement(seed, CHICKEN_DIRECTIONS, 8, 22);
    }

    static MvpWanderingMovement cardinal(long seed, double speed, int minWalkTicks, int maxWalkTicks) {
        return new MvpWanderingMovement(seed,
                List.of(new Step(speed, 0), new Step(0, speed), new Step(-speed, 0), new Step(0, -speed)),
                minWalkTicks, maxWalkTicks);
    }

    void turnNow() { turnAt = 0; }

    // 방향을 유지할 수 없으면 장애물을 피하는 이동 벡터를 골라 새 유지 시간을 정한다.
    Step nextStep(long tick, MvpRoomTemplate room, double x, double y) {
        boolean canContinue = heading != null && fits(heading, room, x, y);
        if (canContinue && tick < turnAt) { return heading; }

        List<Step> choices = new ArrayList<>(directions.size());
        for (Step candidate : directions) {
            if (!candidate.equals(heading) && fits(candidate, room, x, y)) { choices.add(candidate); }
        }
        if (choices.isEmpty()) { return canContinue ? heading : STOP; }

        heading = choices.get(random.nextInt(choices.size()));
        turnAt = tick + random.nextInt(minWalkTicks, maxWalkTicks + 1);
        return heading;
    }

    static boolean fits(Step step, MvpRoomTemplate room, double x, double y) {
        double radius = MvpGameRules.HIT_RADIUS;
        double nextX = x + step.dx();
        double nextY = y + step.dy();
        return nextX >= radius && nextX <= MvpRoomGrid.DUNGEON.width() - radius
                && nextY >= radius && nextY <= MvpRoomGrid.DUNGEON.height() - radius
                && !room.blocksMovement(nextX - radius, y - radius, radius * 2)
                && !room.blocksMovement(nextX - radius, nextY - radius, radius * 2);
    }
}
