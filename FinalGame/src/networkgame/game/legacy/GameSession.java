package networkgame.game.legacy;

// v5 클라이언트가 초기 원장을 받은 뒤 검증된 월드 상태를 유지하는 접속별 세션이다.
public final class GameSession { // GUI와 콘솔 모두가 통과하는 수신 상태·원장 검증기
    private final LedgerReplica ledger = new LedgerReplica(); // 이 연결의 검증된 원장
    private boolean initialHead; // 최초 원장 전체 복제 완료 여부
    private WorldSnapshot world; // 마지막으로 검증한 서버 상태

    // 원장 시작·이벤트·체크포인트와 월드 메시지를 순서대로 처리한다.
    public void receive(String message) { // 한 수신 Thread에서 서버 메시지 순서대로 검사
        String[] f = message.split("\\|", -1); // 명령과 필드
        switch (f[0]) {
            case "LEDGER" -> {
                if (f.length != 2) { throw new IllegalArgumentException("원장 시작 형식 오류"); }
                ledger.begin(f[1]);
            }
            case "EVENT" -> ledger.accept(LedgerEntry.parse(message));
            case "HEAD" -> {
                if (f.length != 4) { throw new IllegalArgumentException("체크포인트 형식 오류"); }
                ledger.verifyHead(f[1], Integer.parseInt(f[2]), f[3]);
                initialHead = true;
            }
            case "WORLD" -> {
                WorldSnapshot next = WorldSnapshot.parse(message); // 검증할 다음 서버 상태
                if (!initialHead || (world != null && next.tick() < world.tick())) {
                    throw new IllegalArgumentException("초기 복제 누락 또는 오래된 상태");
                }
                ledger.verifyWorld(next);
                world = next;
            }
            case "READY" -> {
                if (!initialHead || world == null) { throw new IllegalArgumentException("초기 상태 누락"); }
            }
            default -> { }
        }
    }

    public LedgerReplica ledger() { return ledger; } // 수신 Thread 또는 오프라인 검증용 원장
}
