/** 클라이언트가 한 번 재생하는 효과음. 전투 입력이나 서버 상태에는 영향을 주지 않는다. */
enum MvpSound {
    MENU("menu-select"), SHOT("paper-shot"), HIT("enemy-hit"), HURT("player-hurt"),
    COIN("coin"), HEAL("potion"), STAIRS("stairs");

    final String file;

    MvpSound(String file) { this.file = file; }
}
