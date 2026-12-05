/** 서버 이동과 화면 예측이 같은 장애물 가장자리에서 멈추도록 하는 축별 충돌 처리. */
final class MvpRoomCollision {
    private static final double EPSILON = 0.0000001;
    record Slide(double x, double y, boolean blockedX, boolean blockedY) { }
    private MvpRoomCollision() { }

    // 이동 전체를 취소하지 않고 벽까지 남은 거리만 이동하며 막히지 않은 축은 계속 진행한다.
    static Slide slide(MvpRoomTemplate template, MvpRoomGrid.Size room, double x, double y,
            double dx, double dy, double size) {
        double nextX = Math.clamp(x + dx, 0, room.width() - size);
        for (var block : template.blocks()) {
            if (y + size <= block.y() + EPSILON || y >= block.bottom() - EPSILON) { continue; }
            if (dx > 0 && x + size <= block.x() + EPSILON && nextX + size > block.x()) {
                nextX = Math.min(nextX, block.x() - size);
            } else if (dx < 0 && x >= block.right() - EPSILON && nextX < block.right()) {
                nextX = Math.max(nextX, block.right());
            }
        }
        double nextY = Math.clamp(y + dy, 0, room.height() - size);
        for (var block : template.blocks()) {
            if (nextX + size <= block.x() + EPSILON || nextX >= block.right() - EPSILON) { continue; }
            if (dy > 0 && y + size <= block.y() + EPSILON && nextY + size > block.y()) {
                nextY = Math.min(nextY, block.y() - size);
            } else if (dy < 0 && y >= block.bottom() - EPSILON && nextY < block.bottom()) {
                nextY = Math.max(nextY, block.bottom());
            }
        }
        return new Slide(nextX, nextY, Math.abs(nextX - x - dx) > EPSILON, Math.abs(nextY - y - dy) > EPSILON);
    }
}
