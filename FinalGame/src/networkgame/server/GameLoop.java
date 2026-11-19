package networkgame.server;

import java.util.concurrent.TimeUnit;

import networkgame.protocol.GameProtocol;

// 서버가 등록한 갱신 작업을 일정 틱 간격으로 호출하는 스레드다.
public final class GameLoop implements Runnable, AutoCloseable { // 일정 간격으로 게임 상태를 갱신하는 서버 전용 Thread
    private final Runnable update; // 한 틱의 상태 갱신 작업
    private final Runnable onFailure; // 게임 갱신 실패 시 서버를 정리할 작업
    private final Thread thread; // 네트워크 수신과 독립적인 게임 Thread
    private volatile boolean closed; // 대기와 다음 갱신을 중단할 종료 상태
    private boolean started; // 같은 게임 루프의 중복 시작 방지

    public GameLoop(Runnable update, Runnable onFailure) { // 서버의 갱신·실패 처리를 전용 Thread에 연결
        this.update = update;
        this.onFailure = onFailure;
        thread = new Thread(this, "ServerGameLoop");
    }

    public synchronized void start() { // 서버 수신 시작 시 게임 루프를 한 번만 시작
        if (closed) {
            return;
        }
        if (started) {
            throw new IllegalStateException("게임 루프는 한 번만 시작할 수 있습니다.");
        }
        started = true;
        thread.start();
    }

    @Override
    public void run() { // 정상 계산 시간은 50ms 주기에 포함하고, 과부하 뒤 몰아 실행하지 않는다.
        try {
            long interval = TimeUnit.MILLISECONDS.toNanos(GameProtocol.TICK_INTERVAL_MS);
            long next = System.nanoTime() + interval;
            while (!closed) {
                long wait = next - System.nanoTime();
                if (wait > 0) { TimeUnit.NANOSECONDS.sleep(wait); }
                if (!closed) {
                    long startedAt = System.nanoTime();
                    update.run();
                    next = nextTick(startedAt, System.nanoTime(), interval);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (!closed) {
                onFailure.run();
            }
        } catch (RuntimeException e) {
            System.err.println("게임 루프 오류로 서버를 종료합니다: " + e.getClass().getSimpleName());
            onFailure.run();
        } finally {
            closed = true;
        }
    }

    // 계산이 예정 간격을 넘겼으면 완료 시점부터 다음 간격을 다시 잡는다.
    static long nextTick(long startedAt, long finishedAt, long interval) {
        long planned = startedAt + interval;
        return finishedAt >= planned ? finishedAt + interval : planned;
    }

    public boolean isRunning() { // 종료 검증에 사용할 실제 Thread 생존 상태
        return thread.isAlive();
    }

    @Override
    public void close() { // 틱 대기를 해제하고 다른 Thread에서 호출하면 종료까지 대기
        synchronized (this) {
            closed = true;
            thread.interrupt();
        }
        if (Thread.currentThread() != thread) {
            try {
                thread.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
