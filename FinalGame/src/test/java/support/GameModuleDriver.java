import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * M0의 단일 경기 검사 도구. 실제 방·통신·Thread·원장·예외 격리는 M1 이후 A의 책임이다.
 * 모듈의 결과마다 {@link GameModuleChecker}로 계약을 검사하고, 위반하면 ContractViolation을 던진다.
 */
public final class GameModuleDriver<S> {
    private record Pending(GameModule.ActorContext actor, GameInput input) { }

    private final GameModule<S> module;
    private final MatchSetup setup;
    private final GameModuleChecker checker;
    private final Set<String> ready = new HashSet<>();
    private final ArrayDeque<Pending> inputs = new ArrayDeque<>();
    private List<GameModule.GameError> lastRejections = List.of();
    private final List<RewardGrant> rewards = new ArrayList<>();
    List<RewardGrant> rewards() { return List.copyOf(rewards); }
    private S state;
    private long tick;

    public GameModuleDriver(GameModule<S> module, MatchSetup setup) {
        this.module = Objects.requireNonNull(module);
        this.setup = Objects.requireNonNull(setup);
        this.checker = new GameModuleChecker(setup);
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
        StepResult<S> result = module.start(setup);
        checker.afterStart(result, module.snapshot(result.nextState()));
        state = result.nextState();
        return result.events();
    }

    /**
     * 다음 step까지 입력을 보관한다. 전환 중 입력도 보관해 B의 handle이 NOT_PLAYING으로 거절하게 한다(CONTRACT 5절).
     * 시작 전·종료 후 입력은 버린다.
     */
    public void submit(String playerId, GameInput input) {
        requireMember(playerId);
        Objects.requireNonNull(input);
        if (state != null && !module.snapshot(state).phase().terminal()) {
            inputs.addLast(new Pending(new GameModule.ActorContext(playerId), input));
        }
    }

    /** 수신 순서대로 입력을 적용하고 한 틱 진행한 뒤 결과 전체를 반환한다. sleep은 없다. */
    public List<GameDomainEvent> step() {
        requireStarted();
        lastRejections = List.of();
        if (module.snapshot(state).phase().terminal()) {
            inputs.clear();
            return List.of();
        }
        List<GameDomainEvent> events = new ArrayList<>();
        List<GameModule.GameError> rejections = new ArrayList<>();
        while (!inputs.isEmpty()) {
            Pending pending = inputs.removeFirst();
            GameSnapshot before = module.snapshot(state);
            StepResult<S> result = module.handle(state, pending.actor(), pending.input());
            checker.afterHandle(state, before, pending.actor().playerId(), result,
                    module.snapshot(result.nextState()));
            state = result.nextState();
            events.addAll(result.events());
            if (result.error() != null) { rejections.add(result.error()); }
        }
        StepResult<S> result = module.advance(state, ++tick);
        rewards.addAll(result.rewards());
        checker.afterAdvance(tick, result, module.snapshot(result.nextState()));
        state = result.nextState();
        events.addAll(result.events());
        lastRejections = List.copyOf(rejections);
        return List.copyOf(events);
    }

    public List<GameDomainEvent> abort(GameModule.AbortReason reason) {
        Objects.requireNonNull(reason);
        requireStarted();
        inputs.clear();
        GameSnapshot before = module.snapshot(state);
        StepResult<S> result = module.abort(state, reason);
        checker.afterAbort(before, reason, result, module.snapshot(result.nextState()));
        state = result.nextState();
        return result.events();
    }

    public Optional<GameSnapshot> snapshot() {
        return state == null ? Optional.empty() : Optional.of(module.snapshot(state));
    }

    /** B의 로컬 확장 사본도 같은 상태에서 읽는다. 기존 GameSnapshot·전송 계약은 바꾸지 않는다. */
    public <V> Optional<V> snapshot(java.util.function.Function<? super S, ? extends V> reader) {
        Objects.requireNonNull(reader);
        return state == null ? Optional.empty() : Optional.of(reader.apply(state));
    }

    /** 마지막 step에서 B가 거절한 입력의 사유를 처리 순서대로 반환한다. 서버 기록·검사용이며 클라이언트에 응답하지 않는다. */
    public List<GameModule.GameError> lastRejections() {
        return lastRejections;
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
