/** 보스방 바닥 계단의 위치와 상호작용 범위. 표시와 서버 판정이 같은 좌표를 쓴다. */
final class MvpStageExit {
    static final int SIZE = 56;
    private static final int INTERACTION_RADIUS = (SIZE + MvpGameRules.PLAYER_SIZE) / 2;

    private MvpStageExit() { }

    static int centerX(MvpRoomGrid.Size room) { return room.centerX() + MvpRoomGrid.TILE_SIZE * 3; }
    static int centerY(MvpRoomGrid.Size room) { return room.centerY() + MvpRoomGrid.TILE_SIZE * 2; }

    static boolean available(GameSnapshot.Phase phase, DungeonLayout.Kind kind, boolean cleared) {
        return phase == GameSnapshot.Phase.RUNNING && kind == DungeonLayout.Kind.BOSS && cleared;
    }

    static boolean inRange(MvpRoomGrid.Size room, int playerX, int playerY) {
        int half = MvpGameRules.PLAYER_SIZE / 2;
        return Math.hypot(playerX + half - centerX(room), playerY + half - centerY(room)) <= INTERACTION_RADIUS;
    }

    static String label(int stageId) {
        return stageId < MvpGameModule.DUNGEON_PLAN.stageDefinitionIds().size() ? "[E] 다음 스테이지" : "[E] 탐험 완료";
    }
}
