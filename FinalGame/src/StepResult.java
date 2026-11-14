import java.util.List;
import java.util.Objects;

/** 거절 시 입력받은 상태를 그대로 반환하고 이벤트를 만들지 않는다. */
public record StepResult<S>(S nextState, List<GameDomainEvent> events, GameModule.GameError error,
                            List<RewardGrant> rewards) {
    public StepResult {
        Objects.requireNonNull(nextState);
        events = List.copyOf(events);
        rewards = List.copyOf(rewards);
        if (error != null && (!events.isEmpty() || !rewards.isEmpty())) {
            throw new IllegalArgumentException("Rejected input cannot produce events");
        }
    }

    public StepResult(S nextState, List<GameDomainEvent> events, GameModule.GameError error) {
        this(nextState, events, error, List.of());
    }

    public static <S> StepResult<S> accepted(S state, List<GameDomainEvent> events) {
        return new StepResult<>(state, events, null);
    }

    public static <S> StepResult<S> accepted(S state, List<GameDomainEvent> events, List<RewardGrant> rewards) {
        return new StepResult<>(state, events, null, rewards);
    }

    public static <S> StepResult<S> rejected(S unchangedState, GameModule.GameError error) {
        return new StepResult<>(unchangedState, List.of(), Objects.requireNonNull(error));
    }
}
