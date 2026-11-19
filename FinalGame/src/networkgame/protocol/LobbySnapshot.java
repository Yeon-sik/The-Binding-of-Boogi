package networkgame.protocol;

import java.util.List;
import java.util.Objects;

import networkgame.game.api.ContractIds;

// 대기실 참가자와 준비 표시를 화면에 전달하는 읽기 전용 상태다.
/** A가 소유하는 대기방 상태. 준비 여부는 게임 상태에 넣지 않는다. */
public record LobbySnapshot(String roomId, Phase phase, List<Member> members) {
    // 방 ID와 참가자 목록을 검사한 뒤 외부에서 목록을 수정할 수 없게 보관한다.
    public LobbySnapshot {
        ContractIds.room(roomId);
        Objects.requireNonNull(phase);
        members = List.copyOf(members);
        ContractIds.distinct(members.stream().map(Member::playerId).toList(), "lobby member IDs");
    }

    public enum Phase { WAITING, PLAYING }

    public record Member(String playerId, boolean ready) {
        public Member { ContractIds.player(playerId); }
    }
}
