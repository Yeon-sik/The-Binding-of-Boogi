import java.util.function.Predicate;
import javax.swing.JComponent;

/**
 * 클라이언트의 A → B 경계. A는 수신·검증을 마친 타입만 전달하며 모든 호출은 EDT에서 한다.
 * B의 화면은 전송 문자열을 파싱하지 않고, 게임 입력은 enterRoom으로 받은 GameInputSink로만 보낸다.
 * 접속·로그인·방 선택·준비와 채팅 전송은 A, 게임 키 입력·캐릭터·스테이지·게임 내 채팅 표시는 B가 구현한다.
 * 게임 키 바인딩은 B의 component에 두고, A의 텍스트 입력에 포커스가 있을 때는 게임 키를 처리하지 않는다.
 * 확정 이벤트 전달은 클라이언트 원장 검증(M3)과 함께 추가하며 공통 계약 변경으로 다룬다.
 */
public interface GameScreen {
    /** A의 창에 붙일 B의 게임 화면. 같은 인스턴스를 계속 반환한다. */
    JComponent component();

    /** 게임 HUD에 방 나가기 버튼을 둘 공간이 있으면 배치한다. */
    default boolean placeRoomAction(JComponent action) { return false; }

    /** 로컬 표시 설정. 전투 규칙과 서버 입력에는 영향을 주지 않는다. */
    default java.awt.image.BufferedImage discoveryArt(String id) { return null; }
    // 새로 해금된 도감 항목의 알림을 표시한다.
    default void discoveryNotice(String name) { }

    // 화면의 피격 범위 표시 여부를 설정한다.
    default void showHitboxes(boolean enabled) { }

    /** 방 참가 직후 한 번. selfPlayerId로 자기 캐릭터를 구분한다. */
    void enterRoom(String selfPlayerId, GameInputSink input);

    /** 대기방 상태. 첫 경기 전에는 이것만 오고, 경기 종료 뒤에는 마지막 showGame과 함께 표시한다. */
    void showLobby(LobbySnapshot lobby);

    /**
     * 원장 검증을 통과한 최신 상태. A는 오래된 순번을 전달하지 않는다.
     * matchId 또는 game().stageId()가 바뀌면 B는 유지 중인 입력과 보간 상태를 비운다.
     */
    void showGame(VerifiedSnapshot snapshot);

    /** 서버가 방 채팅을 활성화한 뒤, 입력한 한 줄을 전송할 수 있게 한다. */
    default void enableChat(Predicate<String> send) { }

    /** 방에서 호출한다. 완료되면 해당 외형의 모든 게임 자세를 즉시 그릴 수 있다. */
    default java.util.concurrent.CompletableFuture<Void> prepareOutfit(PlayerOutfit outfit) {
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    // 지정한 외형과 앞뒤 방향으로 미리보기를 그린다.
    default void paintOutfitPreview(java.awt.Graphics2D g, PlayerOutfit outfit, boolean rear, int x, int feet, double scale) { }

    // 플레이어 이름 표시에 쓸 정보를 갱신한다.
    default void showNames(java.util.Map<String, String> names) { }

    // 플레이어별 장착 외형을 갱신한다.
    default void showOutfits(java.util.Map<String, PlayerOutfit> players) { }

    // 화면에 표시할 경기 골드를 갱신한다.
    default void showMatchGold(long gold) { }

    /** 서버 왕복 지연 시간(ms). 측정값이 없으면 -1을 전달한다. */
    default void showPing(long millis) { }

    /** 명단에만 서버의 자리 번호를 표시한다. */
    record Member(String seat, String nickname, String tag, long clears) { }

    // 화면에 표시할 방 명단을 갱신한다.
    default void showMembers(java.util.List<Member> members) { }

    // 받은 귓속말을 채팅 화면에 표시한다.
    default void showWhisper(String caption, String text) { }

    // 보낸 플레이어 ID와 방 채팅 내용을 표시한다.
    default void showChat(String playerId, String text) { }

    /** 말풍선 위치는 자리 번호로 찾고 채팅에는 동명이인을 구별하는 표시 이름을 쓴다. */
    default void showChat(String playerId, String caption, String text) { showChat(playerId, text); }

    /** 관전 화면을 지원하면 true. false인 화면에서는 A가 관전 메뉴를 보여 주지 않는다. */
    default boolean supportsSpectating() { return false; }

    /** 관전 입장 직후 한 번. enterRoom 대신 호출하며, 입력 없이 공개 상태만 표시한다. */
    default void spectateRoom(String spectatorId) { throw new UnsupportedOperationException("Spectating is not supported"); }

    /** 서버가 팀 신호를 활성화한 뒤 한 번. 종류만 전달하며 위치와 대상은 서버가 정한다. */
    default void enableSignals(Predicate<TeamSignal.Kind> send) { }

    /** 서버가 중계한 팀 신호. 게임 상태나 원장에는 포함하지 않는 표시 정보다. */
    default void showSignal(TeamSignal signal) { }

    /** 연결이 끊겨 재접속을 기다리는 참가자와 수신 시점의 남은 초. 빈 맵이면 모두 연결되어 있다. */
    default void showPresence(java.util.Map<String, Integer> awaySeconds) { }

    /** 자기 연결의 재접속 안내. null이면 연결이 정상이다. */
    default void showConnectionNotice(String notice) { }

    /** 결과 모션이 남아 있으면 대기실로 돌아가기까지 기다릴 밀리초를 반환한다. */
    default int resultAnimationMillisRemaining() { return 0; }

    /** 사용자가 승리 연출을 건너뛰면 대기실 화면을 즉시 다시 판단한다. */
    default void onResultSkipped(Runnable refresh) { }

    /** 방 퇴장·연결 종료. 유지 입력·보간·표시 상태를 모두 비우고 sink를 더 쓰지 않는다. */
    void leaveRoom();
}
