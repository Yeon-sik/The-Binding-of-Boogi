package networkgame.game.legacy;

import java.util.UUID;
import java.util.function.Consumer;

// v5 서버가 확정한 라운드 이벤트를 순서대로 쌓아 재접속한 클라이언트도 결과를 재현하게 한다.
public final class EventLedger { // 서버 잠금 안에서 승인·추가·배포 순서를 유지하는 라운드 원장
    private final LedgerReplica replica = new LedgerReplica(); // 서버도 같은 결정적 규칙으로 기록 검증
    private final Consumer<String> publish; // 연결별 송신 큐에 순서대로 등록하는 함수

    public EventLedger(Consumer<String> publish) { // 빈 로비 원장과 배포 함수 준비
        this.publish = publish;
        replica.begin(UUID.randomUUID().toString().replace("-", ""));
    }

    public void startRound() { // 이전 라운드 종료 후 새 원장 경계 방송
        replica.begin(UUID.randomUUID().toString().replace("-", ""));
        publish.accept("LEDGER|" + replica.epoch());
    }

    // 서버도 클라이언트와 같은 복제 규칙으로 항목을 검증한 뒤 해당 줄을 방송한다.
    public void append(String type, String payload) { // 승인 이벤트의 연속 순번·해시 확정 후 배포
        LedgerEntry entry = LedgerEntry.create(replica.epoch(), replica.size() + 1, type, payload, replica.head()); // 추가할 불변 기록
        replica.accept(entry);
        publish.accept(entry.message());
    }

    public void replay(Consumer<String> send) { // 동일 잠금 안에서 새 접속자에게 전체 기록과 기준점 전달
        send.accept("LEDGER|" + replica.epoch());
        for (LedgerEntry entry : replica.entries()) { send.accept(entry.message()); }
        send.accept("HEAD|" + replica.epoch() + "|" + replica.size() + "|" + replica.head());
    }

    public LedgerReplica state() { return replica; } // 서버 내부의 현재 기록 조회
}
