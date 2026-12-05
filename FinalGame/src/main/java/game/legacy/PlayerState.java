// 불변 좌표 값. GUI에서는 EDT만 이 값들을 담은 Map을 수정한다.
public record PlayerState(String playerId, int x, int y) { // 플레이어 ID와 서버 확정 좌표(x, y)를 담는 불변 상태
    public String message() { // 현재 상태를 STATE 전송 문자열로 변환
        return "STATE|" + playerId + "|" + x + "|" + y;
    }
}
