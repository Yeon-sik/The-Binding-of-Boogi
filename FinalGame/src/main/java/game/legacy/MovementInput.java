public final class MovementInput { // 서버 틱 사이에 끝난 짧은 입력을 한 번 보관
    public record Direction(int x, int y) { }

    private Direction held; // 지금 누르고 있는 방향
    private Direction pending; // 아직 이동에 사용하지 않은 방향: 틱당 하나만 보관
    private long expires;

    // 이동 방향을 보관하고 짧은 입력도 다음 틱까지 남긴다.
    public void update(int x, int y, long tick) {
        if (x == 0 && y == 0) {
            held = null; // 해제되어도 아직 처리하지 않은 입력은 지우지 않는다.
        } else {
            Direction next = new Direction(x, y);
            if (!next.equals(held)) { pending = next; }
            held = next;
            expires = tick + 6; // 연결·입력 갱신이 끊기면 약 300ms 뒤 정지
        }
    }

    // 이번 틱에 적용할 이동 방향을 꺼낸다.
    public Direction nextTick(long tick) {
        if (tick >= expires) { held = null; pending = null; }
        Direction next = held != null ? held : pending;
        pending = null; // 짧은 입력은 정확히 한 틱만 사용한다.
        return next;
    }

    // 누르는 중이거나 처리 대기 중인 이동 입력이 없는지 확인한다.
    public boolean idle() { return held == null && pending == null; }
}
