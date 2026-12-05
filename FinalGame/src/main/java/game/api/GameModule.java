/**
 * A가 호출하고 B가 구현하는 게임 경계. S의 내부 구조는 B만 소유한다.
 * 구현은 경기 상태를 인스턴스 필드에 두지 않는다. 불변 설정만 가질 수 있고, 무작위 값이 필요하면 시드를 S에 둔다.
 * A는 여러 방에서 한 인스턴스를 공유할 수 있으므로 서로 다른 S에 대한 동시 호출이 안전해야 한다.
 * 같은 S에 대한 호출은 A가 방 실행 순서 안에서만 한다.
 */
public interface GameModule<S> {
    // 경기 설정을 받아 게임의 초기 상태를 만든다.
    StepResult<S> start(MatchSetup setup);

    /** 다음 틱 직전 입력 반영. 거절은 원래 상태·빈 이벤트를 반환하며 상태를 변경하지 않는다. */
    StepResult<S> handle(S state, ActorContext actor, GameInput input);

    /** 모든 입력 뒤 한 번 호출한다. nextTick은 마지막 완료 틱 + 1이며, 이 틱의 종료도 여기서 반영한다. */
    StepResult<S> advance(S state, long nextTick);

    /** 이미 종료된 경기는 그대로 반환하며 종료 이벤트를 다시 만들지 않는다. */
    StepResult<S> abort(S state, AbortReason reason);

    /** 화면·전송에 공개할 불변 사본. 내부 상태 S 자체를 공개하지 않는다. */
    GameSnapshot snapshot(S state);

    /**
     * A가 진행 중 경기의 연결 끊김(away=true)과 재접속(away=false)을 알린다. 재접속 유예 동안 B는
     * 해당 참가자를 멈추고 보호할 수 있다. 연결 상태는 게임 결과가 아니므로 확정 이벤트를 만들지 않는다.
     */
    default StepResult<S> presence(S state, ActorContext actor, boolean away) {
        return StepResult.accepted(state, java.util.List.of());
    }

    /** 서버가 연결·방 소속에서 확인한 행위자. 요청 본문의 ID를 신원 근거로 쓰지 않는다. */
    record ActorContext(String playerId) {
        // 서버가 확인한 행위자의 플레이어 ID를 검사한다.
        public ActorContext {
            ContractIds.player(playerId);
        }
    }

    enum AbortReason { PLAYER_LEFT, CONNECTION_LOST, INTERNAL_ERROR }

    /**
     * 규칙상 거절 사유. 클라이언트에 응답하지 않고 서버 기록·검사에만 쓴다.
     * STALE_MATCH·STALE_STAGE·STALE_ROOM은 A가 handle 호출 전에 요청의 경기·스테이지·방 방문 회차를
     * 현재 경기·스냅샷과 비교해 판정한다. B는 나머지를 반환한다.
     */
    enum GameError { NOT_MEMBER, STALE_MATCH, STALE_STAGE, STALE_ROOM, NOT_PLAYING, PLAYER_DOWN, COOLDOWN, SHOP_UNAVAILABLE, ITEM_UNAVAILABLE }
}
