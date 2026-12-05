import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** 방 소유 실행 순서에서만 호출한다. 상태 변경과 발행 콜백도 그 순서 안에서 처리한다. */
public final class RoomRuntime<S> {
    static final int MAX_PENDING_INPUTS = 256;
    private static final int CAPACITY = 2;
    private static final System.Logger LOG = System.getLogger(RoomRuntime.class.getName());

    public enum Status { OK, BAD_FORMAT, NOT_MEMBER, ROOM_FULL, ROOM_PLAYING, OVERLOADED, INTERNAL_ERROR }

    public record JoinResult(Status status, String playerId) { }

    public record MatchUpdate(String matchId, GameSnapshot snapshot, List<GameDomainEvent> events,
                              List<RewardGrant> rewards) {
        // 한 번의 경기 갱신에서 나온 이벤트와 보상을 복사한다.
        public MatchUpdate { events = List.copyOf(events); rewards = List.copyOf(rewards); }
    }

    /** 확정 이벤트와 스냅샷을 같은 처리 결과로 전달한다. 송신부는 이 방의 세션에만 배포한다. */
    public record Update(List<String> sessionIds, LobbySnapshot lobby, Optional<MatchUpdate> match) {
        // 갱신을 받을 세션 목록을 복사한다.
        public Update { sessionIds = List.copyOf(sessionIds); }
    }

    private static final class Member {
        private final GameModule.ActorContext actor;
        private Long lastRequestId;
        private boolean ready;
        /** 진행 중 경기에서 연결이 끊겨 재접속을 기다리는 자리. 새 세션이 같은 playerId를 이어받는다. */
        private boolean away;

        // 방 참가자의 플레이어 ID를 게임 모듈에 전달할 행위자로 만든다.
        private Member(String playerId) {
            actor = new GameModule.ActorContext(playerId);
        }
    }

    private record Pending(GameModule.ActorContext actor, String matchId, int stageId,
            GameSnapshot.RoomVisit visit, GameInput input) { }

    private final String roomId;
    private final GameModule<S> module;
    private final MatchPlan plan;
    private final Consumer<Update> publish;
    private final LinkedHashMap<String, Member> members = new LinkedHashMap<>();
    private final ArrayDeque<Pending> inputs = new ArrayDeque<>();
    private String matchId;
    private S state;
    private GameSnapshot snapshot;

    // 방의 게임 모듈, 경기 계획, 화면 갱신 콜백을 설정한다.
    public RoomRuntime(String roomId, GameModule<S> module, MatchPlan plan, Consumer<Update> publish) {
        this.roomId = ContractIds.room(roomId);
        this.module = Objects.requireNonNull(module);
        this.plan = Objects.requireNonNull(plan);
        this.publish = Objects.requireNonNull(publish);
    }

    /** 빈 번호만 재사용한다. 이미 앉은 사람과 재접속 유예 중인 사람은 이동하지 않는다. */
    static String firstVacant(String prefix, int capacity, List<String> occupied) {
        for (int i = 1; i <= capacity; i++) {
            String seat = prefix + i;
            if (!occupied.contains(seat)) { return seat; }
        }
        return null;
    }

    // 세션에 방 자리를 배정하고 참가 결과를 반환한다.
    public JoinResult join(String sessionId) {
        ContractIds.uuid(sessionId, "session ID");
        Member existing = members.get(sessionId);
        if (existing != null) { return new JoinResult(Status.OK, existing.actor.playerId()); }
        if (state != null) { return new JoinResult(Status.ROOM_PLAYING, null); }
        String seat = firstVacant("P", CAPACITY, members.values().stream().map(m -> m.actor.playerId()).toList());
        if (seat == null) { return new JoinResult(Status.ROOM_FULL, null); }

        Member member = new Member(seat);
        // 대기실과 경기 시작 시 플레이어 순서도 항상 P1, P2로 유지한다.
        if (seat.equals("P1")) { members.putFirst(sessionId, member); }
        else { members.putLast(sessionId, member); }
        publish(Optional.empty());
        return new JoinResult(Status.OK, member.actor.playerId());
    }

    // 대기실 참가자의 준비 상태를 바꾸고 모두 준비되면 경기를 시작한다.
    public Status setReady(String sessionId, long requestId, String targetRoomId, boolean ready) {
        Status status = checkRequest(sessionId, requestId, targetRoomId);
        if (status != Status.OK) { return status; }
        if (state != null) { return Status.ROOM_PLAYING; }

        Member member = members.get(sessionId);
        if (member.ready == ready) { return Status.OK; }
        member.ready = ready;
        if (members.size() == CAPACITY && members.values().stream().allMatch(value -> value.ready)) {
            return startMatch();
        }
        publish(Optional.empty());
        return Status.OK;
    }

    /** 검증된 게임 입력은 다음 틱까지 보관한다. OVERLOADED는 연결 종료를 요청하는 결과다. */
    public Status submit(String sessionId, long requestId, String targetRoomId,
            String targetMatchId, int stageId, GameInput input) {
        return submit(sessionId, requestId, targetRoomId, targetMatchId, stageId, null, input);
    }

    // 방, 경기, 스테이지를 확인해 게임 입력을 대기열에 넣는다.
    public Status submit(String sessionId, long requestId, String targetRoomId,
            String targetMatchId, int stageId, GameSnapshot.RoomVisit visit, GameInput input) {
        Status status = checkRequest(sessionId, requestId, targetRoomId);
        if (status != Status.OK) { return status; }
        if (state == null) { return Status.OK; }
        if (inputs.size() == MAX_PENDING_INPUTS) { return Status.OVERLOADED; }

        inputs.addLast(new Pending(members.get(sessionId).actor, targetMatchId, stageId, visit,
                Objects.requireNonNull(input)));
        return Status.OK;
    }

    // 퇴장 요청을 검사하고 참가자를 제거한다.
    public Status leave(String sessionId, long requestId, String targetRoomId) {
        Status status = checkRequest(sessionId, requestId, targetRoomId);
        if (status == Status.OK) { remove(sessionId, GameModule.AbortReason.PLAYER_LEFT); }
        return status;
    }

    // 연결이 끊긴 세션을 방에서 제거한다.
    public void disconnect(String sessionId) {
        if (members.containsKey(sessionId)) { remove(sessionId, GameModule.AbortReason.CONNECTION_LOST); }
    }

    /**
     * 진행 중 경기의 연결 끊김은 자리를 유지하고 B에 away를 알린다. 경기가 없으면 기존 연결 종료와 같이 제거한다.
     * 자리를 유지했으면 true이며, 호출자는 유예 시간이 지나면 disconnect로 경기를 취소한다.
     */
    public boolean suspend(String sessionId) {
        Member member = members.get(sessionId);
        if (member == null) { return false; }
        if (state == null) {
            remove(sessionId, GameModule.AbortReason.CONNECTION_LOST);
            return false;
        }
        if (member.away) { return true; }
        member.away = true;
        inputs.removeIf(pending -> pending.actor().equals(member.actor));
        applyPresence(member, true);
        return true;
    }

    /** 유예 중인 자리를 새 세션에 넘긴다. 새 연결의 requestId는 1부터 다시 시작한다. */
    public boolean resume(String previousSessionId, String sessionId) {
        ContractIds.uuid(sessionId, "session ID");
        Member member = members.get(previousSessionId);
        if (member == null || !member.away || members.containsKey(sessionId)) { return false; }
        // 경기 참가자 순서가 문 진입 우선순위이므로 자리 순서를 그대로 둔 채 세션만 바꾼다.
        Map<String, Member> ordered = new LinkedHashMap<>();
        members.forEach((id, value) -> ordered.put(id.equals(previousSessionId) ? sessionId : id, value));
        members.clear();
        members.putAll(ordered);
        member.away = false;
        member.lastRequestId = null;
        if (state != null) { applyPresence(member, false); }
        publish(Optional.empty());
        return true;
    }

    // 해당 세션이 재접속 대기 중인지 확인한다.
    public boolean away(String sessionId) {
        Member member = members.get(sessionId);
        return member != null && member.away;
    }

    // 연결 상태를 게임 모듈에 반영하고 결과를 검사한다.
    private void applyPresence(Member member, boolean away) {
        try {
            StepResult<S> result = module.presence(state, member.actor, away);
            if (result.error() != null || !result.events().isEmpty() || !result.rewards().isEmpty()) {
                throw new IllegalStateException("Presence changes cannot publish game results");
            }
            state = result.nextState();
        } catch (RuntimeException failure) {
            publish(Optional.of(abortAfterFailure(failure)));
        }
    }

    /** 수신 순서대로 입력을 반영하고 advance까지 마친 결과만 공개한다. */
    public void step() {
        if (state == null) { return; }
        long nextTick = snapshot.tick() + 1;
        List<GameDomainEvent> events = new ArrayList<>();
        List<RewardGrant> rewards = new ArrayList<>();
        MatchUpdate update;
        try {
            S nextState = state;
            while (!inputs.isEmpty()) {
                Pending pending = inputs.removeFirst();
                if (!matchId.equals(pending.matchId())) {
                    logRejectedInput(GameModule.GameError.STALE_MATCH);
                    continue;
                }
                GameSnapshot inputView = module.snapshot(nextState);
                if (inputView.stageId() != pending.stageId()) {
                    logRejectedInput(GameModule.GameError.STALE_STAGE);
                    continue;
                }
                if (!Objects.equals(inputView.roomVisit(), pending.visit())) {
                    logRejectedInput(GameModule.GameError.STALE_ROOM);
                    continue;
                }
                StepResult<S> result = module.handle(nextState, pending.actor(), pending.input());
                nextState = result.nextState();
                events.addAll(result.events());
                rewards.addAll(result.rewards());
                if (result.error() != null) { logRejectedInput(result.error()); }
            }
            StepResult<S> result = module.advance(nextState, nextTick);
            events.addAll(result.events());
            rewards.addAll(result.rewards());
            update = commit(result.nextState(), checkedSnapshot(result, nextTick), events, rewards);
        } catch (RuntimeException failure) {
            update = abortAfterFailure(failure);
        }
        publish(Optional.of(update));
    }

    // 참가 자격, 방 ID, 요청 번호의 유효성을 검사한다.
    private Status checkRequest(String sessionId, long requestId, String targetRoomId) {
        Member member = members.get(sessionId);
        // 유예 중인 자리는 새 세션이 이어받기 전까지 이전 세션의 요청을 받지 않는다.
        if (member == null || member.away) { return Status.NOT_MEMBER; }
        if (member.lastRequestId != null && requestId <= member.lastRequestId) { return Status.BAD_FORMAT; }
        member.lastRequestId = requestId;
        return roomId.equals(targetRoomId) ? Status.OK : Status.NOT_MEMBER;
    }

    // 게임 규칙이 거절한 입력의 이유를 기록한다.
    private void logRejectedInput(GameModule.GameError reason) {
        LOG.log(System.Logger.Level.DEBUG, "Game input rejected in room {0}, match {1}: {2}", roomId, matchId, reason);
    }

    // 참가자와 스테이지 계획을 바탕으로 새 경기를 시작한다.
    private Status startMatch() {
        String newMatchId = UUID.randomUUID().toString().replace("-", "");
        List<String> playerIds = members.values().stream().map(member -> member.actor.playerId()).toList();
        StepResult<S> result;
        GameSnapshot started;
        try {
            result = module.start(plan.setup(roomId, newMatchId, playerIds, 0));
            started = checkedSnapshot(result, 0);
            if (started.phase() != GameSnapshot.Phase.RUNNING || started.stageId() != 1
                    || result.events().isEmpty() || !(result.events().getFirst() instanceof GameDomainEvent.MatchStarted)) {
                throw new IllegalStateException("Invalid match start");
            }
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.ERROR, "Game module failed to start in room " + roomId, failure);
            resetReady();
            publish(Optional.empty());
            return Status.INTERNAL_ERROR;
        }

        matchId = newMatchId;
        publish(Optional.of(commit(result.nextState(), started, result.events(), result.rewards())));
        return Status.OK;
    }

    // 방에서 참가자를 제거하고 진행 중 경기를 정리한다.
    private void remove(String sessionId, GameModule.AbortReason reason) {
        MatchUpdate update = null;
        if (state != null) {
            try {
                StepResult<S> result = module.abort(state, reason);
                GameSnapshot aborted = checkedSnapshot(result, snapshot.tick());
                if (aborted.phase() != GameSnapshot.Phase.ABORTED) {
                    throw new IllegalStateException("Abort must end the match");
                }
                update = commit(result.nextState(), aborted, result.events(), result.rewards());
            } catch (RuntimeException failure) {
                update = abortAfterFailure(failure);
            }
        }
        members.remove(sessionId);
        // A replacement teammate may require different appearance frames before the next start.
        resetReady();
        publish(Optional.ofNullable(update));
    }

    // 게임 모듈의 처리 결과가 예상 틱의 공개 상태인지 확인한다.
    private GameSnapshot checkedSnapshot(StepResult<S> result, long tick) {
        GameSnapshot view = module.snapshot(result.nextState());
        if (result.error() != null || view.tick() != tick) {
            throw new IllegalStateException("Invalid game module result for tick " + tick);
        }
        return view;
    }

    // 게임 모듈 오류를 기록하고 진행 중 경기를 중단한다.
    private MatchUpdate abortAfterFailure(RuntimeException failure) {
        LOG.log(System.Logger.Level.ERROR, "Game module failed in room " + roomId + ", match " + matchId, failure);
        // 실패한 처리의 상태·이벤트 대신 마지막 공개 상태에서 취소를 확정한다.
        var players = snapshot.players().stream().map(player ->
                new GameSnapshot.Player(player.playerId(), player.x(), player.y(), player.hp(), player.maxHp(), 0,
                        player.potions(), player.items(), player.shield())).toList();
        GameSnapshot aborted = new GameSnapshot(snapshot.tick(), GameSnapshot.Phase.ABORTED,
                snapshot.stageId(), players, snapshot.monsters(), List.of(), List.of(), snapshot.dungeon(), snapshot.itemOffers());
        return commit(null, aborted, List.of(new GameDomainEvent.MatchAborted(
                aborted.stageId(), GameModule.AbortReason.INTERNAL_ERROR)));
    }

    // 별도 보상 없이 경기 갱신을 확정한다.
    private MatchUpdate commit(S nextState, GameSnapshot view, List<GameDomainEvent> events) {
        return commit(nextState, view, events, List.of());
    }

    // 게임 상태를 갱신하고 종료된 경기의 입력과 준비 상태를 비운다.
    private MatchUpdate commit(S nextState, GameSnapshot view, List<GameDomainEvent> events, List<RewardGrant> rewards) {
        snapshot = view;
        if (view.phase().terminal()) {
            state = null;
            inputs.clear();
            resetReady();
        } else {
            state = nextState;
        }
        return new MatchUpdate(matchId, view, events, rewards);
    }

    // 모든 방 참가자의 준비 상태를 해제한다.
    private void resetReady() {
        members.values().forEach(member -> member.ready = false);
    }

    // 참가자 목록과 경기 갱신을 방 서비스에 전달한다.
    private void publish(Optional<MatchUpdate> update) {
        List<LobbySnapshot.Member> participants = members.values().stream()
                .map(member -> new LobbySnapshot.Member(member.actor.playerId(), member.ready)).toList();
        LobbySnapshot.Phase phase = state == null ? LobbySnapshot.Phase.WAITING : LobbySnapshot.Phase.PLAYING;
        publish.accept(new Update(List.copyOf(members.keySet()), new LobbySnapshot(roomId, phase, participants), update));
    }
}
