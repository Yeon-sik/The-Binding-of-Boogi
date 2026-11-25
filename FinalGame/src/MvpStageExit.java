/** 보스방 바닥 계단의 위치와 진입 판정. 표시와 서버 판정이 같은 좌표를 쓴다. */
final class MvpStageExit {
    static final int SIZE = 56;
    private static final int ENTRY_HALF_SIZE = 17;

    private MvpStageExit() { }

    static int centerX(MvpRoomGrid.Size room) { return room.centerX() + MvpRoomGrid.TILE_SIZE * 3; }
    static int centerY(MvpRoomGrid.Size room) { return room.centerY() + MvpRoomGrid.TILE_SIZE * 2; }

    static boolean available(GameSnapshot.Phase phase, DungeonLayout.Kind kind, boolean cleared) {
        return phase == GameSnapshot.Phase.RUNNING && kind == DungeonLayout.Kind.BOSS && cleared;
    }

    static boolean contains(MvpRoomGrid.Size room, int playerX, int playerY) {
        int half = MvpGameRules.PLAYER_SIZE / 2;
        return Math.abs(playerX + half - centerX(room)) <= ENTRY_HALF_SIZE
                && Math.abs(playerY + half - centerY(room)) <= ENTRY_HALF_SIZE;
    }

    static boolean entered(MvpRoomGrid.Size room, int oldX, int oldY, int newX, int newY) {
        return !contains(room, oldX, oldY) && contains(room, newX, newY);
    }

    static String label(int stageId) {
        return stageId < MvpGameModule.DUNGEON_PLAN.stageDefinitionIds().size() ? "다음 스테이지" : "탐험 완료";
    }
}
