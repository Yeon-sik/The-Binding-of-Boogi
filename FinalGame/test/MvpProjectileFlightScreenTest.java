import java.util.List;

public final class MvpProjectileFlightScreenTest {
    private static final long TICK = MvpGameRules.TICK_NANOS;
    private static GameSnapshot snap(long tick, GameSnapshot.Bullet... shots) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 100, 100, 100)), List.of(), List.of(shots));
    }
    private static GameSnapshot.Bullet shot(int x) { return new GameSnapshot.Bullet("B1", "P1", x, 114); }
    private static void check(boolean ok, String reason) { if (!ok) { throw new AssertionError(reason); } }

    public static void main(String[] args) {
        var game = new MvpGamePresentation();
        game.accept(snap(0), 0);
        game.accept(snap(1, shot(136)), TICK);
        int last = 135;
        for (long now = TICK; now <= 5 * TICK; now += TICK / 4) {
            int x = game.frame(now).bullets().getFirst().x();
            check(x > last && x - last <= 6, "continuous cardinal flight before late snapshot");
            last = x;
        }
        check(game.frame(15*TICK).bullets().getFirst().x() == last, "bounded prediction");
        game.accept(snap(6, shot(246)), 5*TICK);
        game.accept(snap(7, shot(268)), 5*TICK);
        check(game.frame(5*TICK).bullets().getFirst().x() == last, "batched updates do not teleport");
        check(game.frame(5*TICK+TICK/2).bullets().getFirst().x() > last, "continuous after batch");
        game.accept(snap(8), 6*TICK);
        check(game.frame(6*TICK).bullets().isEmpty(), "authoritative impact removes shot");

        var facing = GameSnapshot.Facing.RIGHT;
        var first = new GameSnapshot.Bullet("B2", "M1", 180, 82, facing);
        var second = new GameSnapshot.Bullet("B2", "M1", 188, 88, facing);
        game.reset();
        game.accept(snap(60, first), 0, MvpRoomTemplate.TWO_PILLARS);
        check(game.frame(TICK).bullets().getFirst().equals(first), "unknown hostile heading");
        game.accept(snap(61, second), TICK, MvpRoomTemplate.TWO_PILLARS);
        var diagonal = game.frame(3*TICK).bullets().getFirst();
        check(diagonal.x() == 196 && diagonal.y() == 94 && diagonal.facing() == facing, "observed diagonal flight");
        var blocked = game.frame(12*TICK).bullets().getFirst();
        check(blocked.x() == 210 && blocked.y() <= 105, "stops at first pillar edge");
        game.reset();
        check(game.frame(0) == null, "room reset clears trajectories");
        System.out.println("PASS: shot release, delayed and batched frames, diagonal flight, wall contact and removal");
    }
}
