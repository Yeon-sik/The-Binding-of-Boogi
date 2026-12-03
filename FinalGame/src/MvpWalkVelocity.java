/** 서버와 화면이 같은 틱 단위로 가속, 회전, 제동한다. */
record MvpWalkVelocity(double x, double y) {
    static final MvpWalkVelocity STOP = new MvpWalkVelocity(0, 0);

    MvpWalkVelocity next(int dx, int dy, boolean inertia) {
        return next(dx, dy, inertia, MvpGameRules.MOVE_SPEED);
    }

    MvpWalkVelocity next(int dx, int dy, boolean inertia, double speed) {
        double length = Math.max(1, Math.hypot(dx, dy));
        int targetX = (int) (dx * speed / length);
        int targetY = (int) (dy * speed / length);
        double changeX = targetX - x, changeY = targetY - y;
        double difference = Math.hypot(changeX, changeY);
        if (difference == 0) { return this; }
        if (!inertia) { return new MvpWalkVelocity(targetX, targetY); }
        double factor = dx == 0 && dy == 0 ? MvpGameRules.MOVE_BRAKING_FACTOR : MvpGameRules.MOVE_ACCELERATION_FACTOR;
        int movingX = (int) x, movingY = (int) y;
        if (movingX * targetY != movingY * targetX || movingX * targetX + movingY * targetY < 0) {
            factor = Math.min(factor, MvpGameRules.MOVE_MAX_TURN_DELTA / difference);
        }
        double nextX = x + changeX * factor, nextY = y + changeY * factor;
        return Math.hypot(targetX - nextX, targetY - nextY) < 1
                ? new MvpWalkVelocity(targetX, targetY) : new MvpWalkVelocity(nextX, nextY);
    }

    MvpWalkVelocity hitWall(boolean blockedX, boolean blockedY) {
        return blockedX || blockedY ? new MvpWalkVelocity(blockedX ? 0 : x, blockedY ? 0 : y) : this;
    }
}
