// 불변 좌표 값. GUI에서는 EDT만 이 값들을 담은 Map을 수정한다.
public record PlayerState(String playerId, int x, int y) {
    public String message() {
        return "STATE|" + playerId + "|" + x + "|" + y;
    }
}
