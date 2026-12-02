import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

public final class MvpSoundScreenTest {
    private static final String MATCH = "c3456789123412341234123456789abc";

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var heard = new ArrayList<MvpSound>();
            var screen = new MvpGameScreen(System::nanoTime, false, new MvpSprites(), heard::add);
            var shot = new GameSnapshot.Bullet("B1", "P1", 120, 120);
            var other = new GameSnapshot.Bullet("B2", "P2", 130, 120);
            screen.enterRoom("P1", input -> true);
            screen.showGame(frame(1, 1, GameSnapshot.Phase.RUNNING, 50, 0, List.of()));
            var pickup = frame(2, 1, GameSnapshot.Phase.RUNNING, 60, 10, List.of(shot, other));
            screen.showGame(pickup);
            screen.showGame(pickup);
            screen.showGame(frame(3, 1, GameSnapshot.Phase.RUNNING, 60, 10, List.of(other)));
            screen.showGame(frame(4, 1, GameSnapshot.Phase.TRANSITION, 60, 10, List.of()));
            screen.showGame(frame(5, 2, GameSnapshot.Phase.RUNNING, 100, 20, List.of(shot)));
            screen.leaveRoom();
            if (!heard.equals(List.of(MvpSound.COIN, MvpSound.HEAL, MvpSound.SHOT, MvpSound.STAIRS))) {
                throw new AssertionError("Wrong cues across a duplicate snapshot, remote shot or floor change: " + heard);
            }
        });
        System.out.println("PASS: verified local shots, pickups, healing and one stair cue per descent");
    }

    private static VerifiedSnapshot frame(int tick, int stage, GameSnapshot.Phase phase, int hp, int gold,
            List<GameSnapshot.Bullet> bullets) {
        var game = new GameSnapshot(tick, phase, stage, List.of(new GameSnapshot.Player("P1", 100, 100, hp, 100, gold)),
                List.of(), bullets);
        return new VerifiedSnapshot(1, "R1", MATCH, "mvp1", tick, "a".repeat(64), game);
    }
}
