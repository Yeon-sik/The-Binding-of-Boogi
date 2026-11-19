package networkgame.server;

// 접속별 요청에 쓸 수 있는 토큰 수를 관리해 한꺼번에 몰리는 요청과 지속 요청 속도를 제한한다.
public final class RateLimiter { // 순간 요청과 지속 요청을 함께 제한하는 토큰 버킷
    private final int capacity; // 한꺼번에 허용하는 최대 요청 수
    private final double perSecond; // 초당 다시 허용하는 요청 수
    private double tokens; // 현재 남은 요청 허용량
    private long updated = System.nanoTime(); // 마지막 허용량 계산 시각

    public RateLimiter(int capacity, double perSecond) { // 버스트와 지속 속도 제한 설정
        if (capacity < 1 || !Double.isFinite(perSecond) || perSecond <= 0) {
            throw new IllegalArgumentException("요청 제한은 양수여야 합니다.");
        }
        this.capacity = capacity;
        this.perSecond = perSecond;
        tokens = capacity;
    }

    // 경과 시간만큼 토큰을 보충하고, 요청을 허용하면 토큰 하나를 동기화된 구간에서 사용한다.
    public synchronized boolean allow() { // 시간이 지난 만큼 회복한 뒤 요청 하나 허용
        long now = System.nanoTime(); // 이번 요청 시각
        tokens = Math.min(capacity, tokens + (now - updated) / 1_000_000_000.0 * perSecond);
        updated = now;
        if (tokens < 1) {
            return false;
        }
        tokens -= 1;
        return true;
    }
}
