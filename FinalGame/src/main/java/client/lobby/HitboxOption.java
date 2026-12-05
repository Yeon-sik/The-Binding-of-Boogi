import java.util.prefs.Preferences;

/** 이 PC의 전투 피격범위 표시 선택. 최초 실행 시 꺼져 있다. */
final class HitboxOption {
    private Preferences store;
    private boolean enabled;

    // 사용자 설정에서 피격 범위 표시 여부를 복원한다.
    void restore() {
        try { restore(Preferences.userRoot().node("NetworkGame/Boogi/display")); }
        catch (SecurityException e) { System.err.println("피격범위 설정을 읽을 수 없습니다. " + e); }
    }

    // 저장소에서 표시 옵션을 읽는다.
    void restore(Preferences saved) {
        enabled = saved.getBoolean("hitboxes", false);
        store = saved;
    }

    // 피격 범위 표시가 켜져 있는지 반환한다.
    boolean enabled() { return enabled; }

    // 피격 범위 표시를 전환하고 설정에 저장한다.
    void toggle() {
        enabled = !enabled;
        if (store != null) {
            try { store.putBoolean("hitboxes", enabled); }
            catch (SecurityException e) { System.err.println("피격범위 설정을 저장할 수 없습니다. " + e); }
        }
    }
}
