import java.util.List;

/** 방을 편집했을 때 좌표·통로·잘못된 기호가 조용히 달라지지 않는지 검사한다. */
public final class MvpRoomBlueprintTest {
    private MvpRoomBlueprintTest() { }

    public static void main(String[] args) {
        String empty = (".".repeat(MvpRoomGrid.COLUMNS) + "\n").repeat(MvpRoomGrid.ROWS);
        rejects(() -> MvpRoomBlueprint.parse(empty.substring(20)), "Missing row");
        rejects(() -> MvpRoomBlueprint.parse("." + empty), "Wrong row width");
        rejects(() -> MvpRoomBlueprint.parse("?" + empty.substring(1)), "Unknown room symbol");
        rejects(() -> MvpRoomBlueprint.parse((".........#.........\n").repeat(11)), "Wall separates two floor areas");
        rejects(() -> MvpRoomBlueprint.parse(("#".repeat(19) + "\n").repeat(11)), "No walkable floor");
        var blueprint = MvpRoomTemplate.STONE_COURT.blueprint();
        check(blueprint.walls().size() == 16 && blueprint.monsterSpawns().equals(List.of(new MvpRoomGrid.Tile(12, 5))),
                "Four stone corners leave the central combat lane open");
        check(blueprint.floorAt(9, 4) == 2 && blueprint.floorAt(4, 3) == 4 && blueprint.floorAt(0, 0) == -1,
                "Authored floor variants and automatic floor use the same grid");
        var template = MvpRoomTemplate.STONE_COURT;
        var wall = blueprint.walls().getFirst();
        check(template.blocksMovement(wall.x(), wall.y(), MvpGameRules.PLAYER_SIZE)
                && Double.isFinite(template.shotContact(wall.x() - 30, wall.centerY(), 100, 0)),
                "An authored stone blocks both actors and projectiles");
        check(!template.blocksMovement(0, MvpRoomGrid.DUNGEON.centerY() - 28, 76, 56)
                && !template.blocksMovement(MvpRoomGrid.DUNGEON.centerX() - 28, 0, 56, 76),
                "Room entry lanes stay clear");
        System.out.println("ALL ROOM BLUEPRINT TESTS PASSED: grid authoring, connected floor and shared collisions");
    }

    private static void rejects(Runnable action, String message) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
