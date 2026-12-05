import java.util.List;
import java.util.Objects;

/** A가 소유하는 대기방 상태. 준비 여부는 게임 상태에 넣지 않는다. */
public record LobbySnapshot(String roomId, Phase phase, List<Member> members) {
    // 대기실 상태와 중복 없는 참가자 목록을 확정한다.
    public LobbySnapshot {
        ContractIds.room(roomId);
        Objects.requireNonNull(phase);
        members = List.copyOf(members);
        ContractIds.distinct(members.stream().map(Member::playerId).toList(), "lobby member IDs");
    }

    public enum Phase { WAITING, PLAYING }

    public record Member(String playerId, boolean ready) {
        // 대기실 참가자의 플레이어 ID를 검사한다.
        public Member { ContractIds.player(playerId); }
    }
}
