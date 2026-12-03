import java.util.prefs.Preferences;

/** 이 PC의 전투 피격범위 표시 선택. 최초 실행 시 꺼져 있다. */
final class HitboxOption {
    private Preferences store;
    private boolean enabled;

    void restore() {
        try { restore(Preferences.userRoot().node("NetworkGame/Boogi/display")); }
        catch (SecurityException e) { System.err.println("피격범위 설정을 읽을 수 없습니다. " + e); }
    }

    void restore(Preferences saved) {
        enabled = saved.getBoolean("hitboxes", false);
        store = saved;
    }

    boolean enabled() { return enabled; }

    void toggle() {
        enabled = !enabled;
        if (store != null) {
            try { store.putBoolean("hitboxes", enabled); }
            catch (SecurityException e) { System.err.println("피격범위 설정을 저장할 수 없습니다. " + e); }
        }
    }
}
