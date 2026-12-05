import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/** PC 사용자별 음량. 변경은 즉시 재생에 반영하고 설정 저장은 선택 순서대로 처리한다. */
final class ClientVolume implements AutoCloseable {
    enum Channel { MUSIC, EFFECTS }
    static final int DEFAULT_MUSIC = 60, DEFAULT_EFFECTS = 80;
    private volatile int music = DEFAULT_MUSIC, effects = DEFAULT_EFFECTS;
    private Preferences store;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon(false).name("boogi-volume-save").factory());

    // 사용자 설정에서 마지막 볼륨을 복원한다.
    void restore() {
        try { restore(Preferences.userRoot().node("NetworkGame/Boogi/audio")); }
        catch (SecurityException e) { System.err.println("음량 설정을 읽을 수 없습니다. " + e); }
    }

    // 저장된 음악과 효과음 볼륨을 읽어 범위 안으로 맞춘다.
    void restore(Preferences saved) {
        music = Math.clamp(saved.getInt("music", DEFAULT_MUSIC), 0, 100);
        effects = Math.clamp(saved.getInt("effects", DEFAULT_EFFECTS), 0, 100);
        store = saved;
    }

    // 지정한 채널의 현재 볼륨을 반환한다.
    int get(Channel channel) { return channel == Channel.MUSIC ? music : effects; }

    // 볼륨을 조절하고 설정 저장을 백그라운드에 맡긴다.
    void change(Channel channel, int delta) {
        int level = Math.clamp(get(channel) + delta, 0, 100);
        if (channel == Channel.MUSIC) { music = level; } else { effects = level; }
        if (store != null) {
            writer.execute(() -> {
                try {
                    store.putInt(channel == Channel.MUSIC ? "music" : "effects", level);
                    store.flush();
                } catch (BackingStoreException | SecurityException e) { System.err.println("음량 설정을 저장할 수 없습니다. " + e); }
            });
        }
    }

    // 볼륨 저장 작업의 실행기를 종료한다.
    @Override public void close() { writer.shutdown(); }
}
