import java.util.List;
import java.util.Objects;

/** 거절 시 입력받은 상태를 그대로 반환하고 이벤트를 만들지 않는다. */
public record StepResult<S>(S nextState, List<GameDomainEvent> events, GameModule.GameError error,
                            List<RewardGrant> rewards) {
    // 처리 결과를 복사하고 거절 결과에 이벤트나 보상이 섞였는지 확인한다.
    public StepResult {
        Objects.requireNonNull(nextState);
        events = List.copyOf(events);
        rewards = List.copyOf(rewards);
        if (error != null && (!events.isEmpty() || !rewards.isEmpty())) {
            throw new IllegalArgumentException("Rejected input cannot produce events");
        }
    }

    // 별도 보상 없이 처리 결과를 만든다.
    public StepResult(S nextState, List<GameDomainEvent> events, GameModule.GameError error) {
        this(nextState, events, error, List.of());
    }

    // 새 상태와 확정 이벤트로 입력 성공 결과를 만든다.
    public static <S> StepResult<S> accepted(S state, List<GameDomainEvent> events) {
        return new StepResult<>(state, events, null);
    }

    // 새 상태, 이벤트, 보상으로 입력 성공 결과를 만든다.
    public static <S> StepResult<S> accepted(S state, List<GameDomainEvent> events, List<RewardGrant> rewards) {
        return new StepResult<>(state, events, null, rewards);
    }

    // 기존 상태와 거절 사유로 결과를 만든다.
    public static <S> StepResult<S> rejected(S unchangedState, GameModule.GameError error) {
        return new StepResult<>(unchangedState, List.of(), Objects.requireNonNull(error));
    }
}
