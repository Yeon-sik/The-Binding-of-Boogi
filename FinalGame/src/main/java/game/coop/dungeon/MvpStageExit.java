/** 보스방 바닥 계단의 위치와 상호작용 범위. 표시와 서버 판정이 같은 좌표를 쓴다. */
final class MvpStageExit {
    static final int SIZE = 56;
    private static final int INTERACTION_RADIUS = (SIZE + MvpGameRules.PLAYER_SIZE) / 2;

    private MvpStageExit() { }

    // 방 크기를 기준으로 계단 중심의 가로 위치를 구한다.
    static int centerX(MvpRoomGrid.Size room) { return room.centerX() + MvpRoomGrid.TILE_SIZE * 3; }
    // 방 크기를 기준으로 계단 중심의 세로 위치를 구한다.
    static int centerY(MvpRoomGrid.Size room) { return room.centerY() + MvpRoomGrid.TILE_SIZE * 2; }

    // 전투 상태와 방 종류를 보고 계단을 이용할 수 있는지 확인한다.
    static boolean available(GameSnapshot.Phase phase, DungeonLayout.Kind kind, boolean cleared) {
        return phase == GameSnapshot.Phase.RUNNING && kind == DungeonLayout.Kind.BOSS && cleared;
    }

    // 플레이어 중심이 계단의 상호작용 범위에 있는지 확인한다.
    static boolean inRange(MvpRoomGrid.Size room, int playerX, int playerY) {
        int half = MvpGameRules.PLAYER_SIZE / 2;
        return Math.hypot(playerX + half - centerX(room), playerY + half - centerY(room)) <= INTERACTION_RADIUS;
    }

    // 현재 층에 따라 내려가기 또는 경기 종료 안내를 반환한다.
    static String label(int stageId) {
        return stageId < MvpGameModule.DUNGEON_PLAN.stageDefinitionIds().size() ? "[E] 다음 스테이지" : "[E] 탐험 완료";
    }
}
