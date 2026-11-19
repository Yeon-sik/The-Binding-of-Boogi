package networkgame.game.legacy;

// v5 이동 키가 틱 사이에 눌렸다 떼어져도, 짧은 입력을 다음 틱까지 보관한다.
public final class MovementInput { // 서버 틱 사이에 끝난 짧은 입력을 한 번 보관
    public record Direction(int x, int y) { }

    private Direction held; // 지금 누르고 있는 방향
    private Direction pending; // 아직 이동에 사용하지 않은 방향: 틱당 하나만 보관
    private long expires;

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

    // 현재 유지 중이거나 틱 사이에 보관한 방향을 게임 갱신 한 번에 넘긴다.
    public Direction nextTick(long tick) {
        if (tick >= expires) { held = null; pending = null; }
        Direction next = held != null ? held : pending;
        pending = null; // 짧은 입력은 정확히 한 틱만 사용한다.
        return next;
    }

    public boolean idle() { return held == null && pending == null; }
}
