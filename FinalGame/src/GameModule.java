import java.util.Objects;

/** A가 호출하고 B가 구현하는 게임 경계. S의 내부 구조는 B만 소유한다. */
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

    record ActorContext(String playerId) {
        public ActorContext {
            Objects.requireNonNull(playerId);
        }
    }

    enum AbortReason { PLAYER_LEFT, CONNECTION_LOST, INTERNAL_ERROR }

    enum GameError { NOT_MEMBER, STALE_MATCH, STALE_STAGE, NOT_PLAYING, PLAYER_DOWN, COOLDOWN }
}
