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

    void restore() {
        try { restore(Preferences.userRoot().node("NetworkGame/Boogi/audio")); }
        catch (SecurityException e) { System.err.println("음량 설정을 읽을 수 없습니다. " + e); }
    }

    void restore(Preferences saved) {
        music = Math.clamp(saved.getInt("music", DEFAULT_MUSIC), 0, 100);
        effects = Math.clamp(saved.getInt("effects", DEFAULT_EFFECTS), 0, 100);
        store = saved;
    }

    int get(Channel channel) { return channel == Channel.MUSIC ? music : effects; }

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

    @Override public void close() { writer.shutdown(); }
}
