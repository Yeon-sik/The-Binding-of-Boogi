/** 클라이언트가 한 번 재생하는 효과음. 전투 입력이나 서버 상태에는 영향을 주지 않는다. */
enum MvpSound {
    MENU("menu-select"), SHOT("paper-shot"), HIT("enemy-hit"), HURT("player-hurt"),
    COIN("coin"), HEAL("potion"), STAIRS("stairs"),
    BOSS_WAKE("boss-wake"), BOSS_CHARGE("boss-charge"), BOSS_VOLLEY("boss-volley"),
    BOSS_SLAM("boss-slam"), BOSS_SWEEP("boss-sweep"), BOSS_DEFEAT("boss-defeat"),
    BOSS_BEAM("boss-beam"), BOSS_SHIFT("boss-shift");

    final String file;

    // 효과음에 사용할 오디오 파일 이름을 보관한다.
    MvpSound(String file) { this.file = file; }
}
