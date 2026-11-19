package networkgame.game.legacy;

// 불변 좌표 값. GUI에서는 EDT만 이 값들을 담은 Map을 수정한다.
// v5 STATE 메시지에 담는 플레이어 한 명의 ID와 서버 확정 좌표다.
public record PlayerState(String playerId, int x, int y) { // 플레이어 ID와 서버 확정 좌표(x, y)를 담는 불변 상태
    // 플레이어의 위치를 클라이언트에 보낼 STATE 프레임으로 만든다.
    public String message() { // 현재 상태를 STATE 전송 문자열로 변환
        return "STATE|" + playerId + "|" + x + "|" + y;
    }
}
