package networkgame.client.view;

import networkgame.game.api.GameInput;

// 화면에서 만든 게임 입력을 전달하는 함수형 인터페이스다. 호출하는 쪽은 전송이 받아들여졌는지 결과로 확인한다.
/**
 * 클라이언트의 B → A 경계. B의 게임 화면이 EDT에서 호출한다.
 * A는 requestId·roomId와 마지막으로 showGame에 전달한 matchId·stageId를 붙여 MOVE_INPUT·ATTACK으로 보낸다.
 * 구현은 송신 대기열에 넣기만 하고 EDT를 막지 않는다. 준비·퇴장은 A의 화면이 처리하므로 여기에 없다.
 */
@FunctionalInterface
public interface GameInputSink {
    // 이동이나 공격 하나를 넘기고 전송 쪽에서 받아들였는지 반환한다.
    /** 송신 대기열에 넣었으면 true. 연결이 없거나 진행 중인 경기가 없거나 대기열이 가득 차면 false. */
    boolean send(GameInput input);
}
