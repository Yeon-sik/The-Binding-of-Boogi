package networkgame.game.legacy;

// v5 협동 전투가 참조하는 웨이브 수, 체력, 공격력, 회복량과 틱 제한을 모아 둔다.
public final class GameRules { // 화면 표현과 독립적인 협동 게임 규칙
    public static final int WAVES = 3; // 승리에 필요한 웨이브 수
    public static final int PLAYER_HP = 100; // 라운드 시작 체력
    public static final int MONSTER_HP = 40; // 몬스터 체력
    public static final int SHOT_DAMAGE = 20; // 총알 한 발의 피해
    public static final int SHOT_COOLDOWN = 6; // 발사 사이의 최소 서버 틱 수
    public static final int CONTACT_DAMAGE = 10; // 몬스터 접촉 피해
    public static final int HURT_COOLDOWN = 20; // 플레이어 피격 후 무적 틱 수
    public static final int ROUND_TICKS = 3600; // 라운드 제한 시간: 정상 속도에서 3분
    public static final int WAVE_PAUSE = 40; // 웨이브 사이 정비 시간: 정상 속도에서 2초
    public static final int MAX_MONSTERS = 12; // 한 웨이브의 몬스터 상한
    public static final int MAX_BULLETS = 32; // 전체 비행 중 총알 상한
    public static final int MAX_ITEMS = 18; // 한 라운드의 회복 아이템 상한
    public static final int PICKUP_DISTANCE = 40; // 아이템 획득 요청 허용 반경
    public static final int HEAL = 30; // 회복 아이템의 체력 회복량
    public static final int MAX_EVENTS = 128; // 라운드 원장과 초기 복제의 고정 상한
    public static final double BULLET_SPEED = 22; // 한 틱의 총알 이동 거리
    public static final double MONSTER_SPEED = 1.8; // 한 틱의 기본 추적 거리

    private GameRules() { } // 규칙 모음의 객체 생성 방지
}
