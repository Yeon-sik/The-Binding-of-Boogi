/**
 * A가 호출하고 B가 구현하는 게임 경계. S의 내부 구조는 B만 소유한다.
 * 구현은 경기 상태를 인스턴스 필드에 두지 않는다. 불변 설정만 가질 수 있고, 무작위 값이 필요하면 시드를 S에 둔다.
 * A는 여러 방에서 한 인스턴스를 공유할 수 있으므로 서로 다른 S에 대한 동시 호출이 안전해야 한다.
 * 같은 S에 대한 호출은 A가 방 실행 순서 안에서만 한다.
 */
public interface GameModule<S> {
    StepResult<S> start(MatchSetup setup);

    /** 다음 틱 직전 입력 반영. 거절은 원래 상태·빈 이벤트를 반환하며 상태를 변경하지 않는다. */
    StepResult<S> handle(S state, ActorContext actor, GameInput input);

    /** 모든 입력 뒤 한 번 호출한다. nextTick은 마지막 완료 틱 + 1이며, 이 틱의 종료도 여기서 반영한다. */
    StepResult<S> advance(S state, long nextTick);

    /** 이미 종료된 경기는 그대로 반환하며 종료 이벤트를 다시 만들지 않는다. */
    StepResult<S> abort(S state, AbortReason reason);

    /** 화면·전송에 공개할 불변 사본. 내부 상태 S 자체를 공개하지 않는다. */
    GameSnapshot snapshot(S state);

    /** 서버가 연결·방 소속에서 확인한 행위자. 요청 본문의 ID를 신원 근거로 쓰지 않는다. */
    record ActorContext(String playerId) {
        public ActorContext {
            ContractIds.player(playerId);
        }
    }

    enum AbortReason { PLAYER_LEFT, CONNECTION_LOST, INTERNAL_ERROR }

    /**
     * 규칙상 거절 사유. 클라이언트에 응답하지 않고 서버 기록·검사에만 쓴다.
     * STALE_MATCH·STALE_STAGE는 GameInput에 경기·스테이지 ID가 없으므로 A가 handle 호출 전에
     * 요청의 matchId·stageId를 현재 경기·snapshot(state).stageId()와 비교해 판정한다. B는 나머지를 반환한다.
     */
    enum GameError { NOT_MEMBER, STALE_MATCH, STALE_STAGE, NOT_PLAYING, PLAYER_DOWN, COOLDOWN }
}
