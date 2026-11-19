package networkgame.client.view;

import javax.swing.JComponent;

import networkgame.protocol.LobbySnapshot;
import networkgame.protocol.VerifiedSnapshot;

// 방에 들어갈 때부터 떠날 때까지 세션이 실제 게임 화면에 호출하는 메서드를 정의한다.
/**
 * 클라이언트의 A → B 경계. A는 수신·검증을 마친 타입만 전달하며 모든 호출은 EDT에서 한다.
 * B의 화면은 전송 문자열을 파싱하지 않고, 게임 입력은 enterRoom으로 받은 GameInputSink로만 보낸다.
 * 접속·로그인·방 선택·준비 화면은 A, 게임 키 입력·캐릭터·스테이지 화면은 B가 구현한다.
 * 게임 키 바인딩은 B의 component에 두고, A의 텍스트 입력에 포커스가 있을 때는 게임 키를 처리하지 않는다.
 * 접속 세션에서 원장을 검증하고, 이 인터페이스에는 검증된 대기방·경기 상태를 전달한다.
 */
public interface GameScreen {
    /** A의 창에 붙일 B의 게임 화면. 같은 인스턴스를 계속 반환한다. */
    JComponent component();

    // 이 방의 내 플레이어 ID와 입력을 보낼 통로를 화면에 전달한다.
    /** 방 참가 직후 한 번. selfPlayerId로 자기 캐릭터를 구분한다. */
    void enterRoom(String selfPlayerId, GameInputSink input);

    /** 대기방 상태. 첫 경기 전에는 이것만 오고, 경기 종료 뒤에는 마지막 showGame과 함께 표시한다. */
    void showLobby(LobbySnapshot lobby);

    // 원장 검증을 거쳐 세션이 전달한 경기 상태를 화면에 반영한다.
    /**
     * 원장 검증을 통과한 최신 상태. A는 오래된 순번을 전달하지 않는다.
     * matchId 또는 game().stageId()가 바뀌면 B는 유지 중인 입력과 보간 상태를 비운다.
     */
    void showGame(VerifiedSnapshot snapshot);

    /** 결과 모션이 남아 있으면 대기실로 돌아가기까지 기다릴 밀리초를 반환한다. */
    default int resultAnimationMillisRemaining() { return 0; }

    /** 방 퇴장·연결 종료. 유지 입력·보간·표시 상태를 모두 비우고 sink를 더 쓰지 않는다. */
    void leaveRoom();
}
