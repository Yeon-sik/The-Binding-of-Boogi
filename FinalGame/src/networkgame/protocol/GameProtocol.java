package networkgame.protocol;

// v5 메시지에 쓰는 버전과 좌표 규칙, 여러 모드에서 쓰는 연결 및 틱 제한을 정의한다.
public final class GameProtocol { // 서버와 클라이언트가 공유하는 접속·이동 기준
    public static final String VERSION = "5"; // ATTACK 좌표 대신 상하좌우 방향을 전달
    public static final int DEFAULT_PORT = 5000; // 기본 서버 포트
    public static final int WIDTH = 720; // 게임 영역의 가로 크기(px)
    public static final int HEIGHT = 420; // 게임 영역의 세로 크기(px)
    public static final int PLAYER_SIZE = 28; // 캐릭터의 가로·세로 크기(px)
    public static final int STEP = 16; // 한 번 요청할 이동 거리(px)
    public static final int TICK_INTERVAL_MS = 50; // 서버 게임 상태의 최소 갱신 간격(ms)
    public static final int MAX_MOVE_PER_TICK = 16; // 한 틱에 서버가 허용하는 최대 이동 거리(px)
    public static final int MAX_FRAME_BYTES = 4096; // 줄바꿈을 제외한 메시지 최대 바이트 수
    public static final int MAX_CHAT_CHARS = 200; // 채팅 한 번의 최대 글자 수
    public static final int MAX_CLIENTS = 16; // 서버가 허용하는 접속 상한
    public static final int HANDSHAKE_TIMEOUT_MS = 5000; // 암호화 연결과 프로토콜 handshake 제한 시간
    public static final int READ_TIMEOUT_MS = 30000; // 응답 없는 연결의 최대 대기 시간
    public static final int HEARTBEAT_INTERVAL_MS = 10000; // 유휴 연결 확인 메시지 간격

    private GameProtocol() { } // 상수 모음 클래스의 객체 생성 방지

    // 입력에서 전달된 점이 게임 좌표 범위 안에 있는지 확인한다.
    public static boolean inBounds(int x, int y) { // 캐릭터 전체가 게임 영역 안에 있는지 검사
        return x >= 0 && x <= WIDTH - PLAYER_SIZE
                && y >= 0 && y <= HEIGHT - PLAYER_SIZE;
    }
}
