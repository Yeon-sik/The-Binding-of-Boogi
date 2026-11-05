import java.util.Objects;

/** A가 원장 검증을 마친 뒤 B의 화면에 전달하는 봉투. 생성 자체가 검증은 아니다. */
public record VerifiedSnapshot(int schemaVersion, String roomId, String matchId,
        String rulesVersion, long sequence, String headHash, GameSnapshot game) {
    public VerifiedSnapshot {
        Objects.requireNonNull(roomId);
        Objects.requireNonNull(matchId);
        Objects.requireNonNull(rulesVersion);
        Objects.requireNonNull(headHash);
        Objects.requireNonNull(game);
    }
}
