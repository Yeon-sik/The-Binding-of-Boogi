import java.util.Objects;

/**
 * 팀원과 관전자에게 보이는 빠른 신호. 클라이언트는 종류만 요청하고 위치·대상은 서버가 최신 스냅샷에서 정한다.
 * 게임 상태와 원장에는 포함하지 않는 표시 정보다.
 */
public record TeamSignal(String playerId, Kind kind, int x, int y, String targetId) {
    public enum Kind {
        GATHER("여기로!"), HELP("도와줘!"), FOCUS("집중 공격!");

        public final String label;

        // 팀 신호의 화면 표시 문구를 보관한다.
        Kind(String label) { this.label = label; }
    }

    // 팀 신호를 보낸 플레이어와 공격 대상 ID를 검사한다.
    public TeamSignal {
        ContractIds.player(playerId);
        Objects.requireNonNull(kind);
        if (targetId != null) { ContractIds.monster(targetId); }
    }
}
