import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** M0의 단일 경기 검사 도구. 실제 방·통신·Thread·원장·예외 격리는 M1 이후 A의 책임이다. */
public final class GameModuleDriver<S> {
    private record Pending(GameModule.ActorContext actor, GameInput input) { }

    private final GameModule<S> module;
    private final MatchSetup setup;
    private final Set<String> ready = new HashSet<>();
    private final ArrayDeque<Pending> inputs = new ArrayDeque<>();
    private S state;
    private long tick;

    public GameModuleDriver(GameModule<S> module, MatchSetup setup) {
        this.module = Objects.requireNonNull(module);
        this.setup = Objects.requireNonNull(setup);
        this.tick = setup.startTick();
    }

    public List<GameDomainEvent> setReady(String playerId, boolean value) {
        requireMember(playerId);
        if (state != null) {
            return List.of();
        }
        if (value) { ready.add(playerId); } else { ready.remove(playerId); }
        if (ready.size() != setup.playerIds().size()) {
            return List.of();
        }
        return apply(module.start(setup));
    }

    public void submit(String playerId, GameInput input) {
        requireMember(playerId);
        Objects.requireNonNull(input);
        if (state != null && module.snapshot(state).phase() == GameSnapshot.Phase.RUNNING) {
            inputs.addLast(new Pending(new GameModule.ActorContext(playerId), input));
        }
    }

    /** 수신 순서대로 입력을 적용하고 한 틱 진행한 뒤 결과 전체를 반환한다. sleep은 없다. */
    public List<GameDomainEvent> step() {
        requireStarted();
        if (module.snapshot(state).phase().terminal()) {
            inputs.clear();
            return List.of();
        }
        List<GameDomainEvent> events = new ArrayList<>();
        while (!inputs.isEmpty()) {
            Pending pending = inputs.removeFirst();
            events.addAll(apply(module.handle(state, pending.actor(), pending.input())));
        }
        events.addAll(apply(module.advance(state, ++tick)));
        return List.copyOf(events);
    }

    public List<GameDomainEvent> abort(GameModule.AbortReason reason) {
        requireStarted();
        inputs.clear();
        return apply(module.abort(state, reason));
    }

    public Optional<GameSnapshot> snapshot() {
        return state == null ? Optional.empty() : Optional.of(module.snapshot(state));
    }

    private List<GameDomainEvent> apply(StepResult<S> result) {
        state = result.nextState();
        return result.events();
    }

    private void requireStarted() {
        if (state == null) { throw new IllegalStateException("All participants must be ready"); }
    }

    private void requireMember(String playerId) {
        if (!setup.playerIds().contains(playerId)) {
            throw new IllegalArgumentException("Unknown participant: " + playerId);
        }
    }
}
