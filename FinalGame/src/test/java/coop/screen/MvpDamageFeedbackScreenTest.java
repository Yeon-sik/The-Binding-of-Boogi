import java.awt.Font;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class MvpDamageFeedbackScreenTest {
    private static final long MS = 1_000_000;
    private static GameSnapshot world(int me, int partner, int monster) {
        return new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 100, 120, me, 100), new GameSnapshot.Player("P2", 250, 120, partner, 100)),
                monster == 0 ? List.of() : List.of(new GameSnapshot.Monster("M1", "chaser", 430, 120, monster, 40)), List.of());
    }
    private static BufferedImage paint(MvpDamageFeedback damage, long time, boolean corners) {
        return paint(damage, time, corners, world(100, 100, 40));
    }
    private static BufferedImage paint(MvpDamageFeedback damage, long time, boolean corners, GameSnapshot frame) {
        var image = new BufferedImage(600, 300, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        if (corners) { damage.paintCorners(g, 600, 300, time); }
        else { damage.paintNumbers(g, new Font(Font.DIALOG, Font.BOLD, 16), frame, time); }
        g.dispose(); return image;
    }
    private static int ink(BufferedImage image, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y=top; y<bottom; y++) { for (int x=left; x<right; x++) { if ((image.getRGB(x,y) >>> 24) > 0) { count++; } } }
        return count;
    }
    private static void check(boolean ok, String message) { if (!ok) { throw new AssertionError(message); } }
    public static void main(String[] args) {
        var events = new AtomicInteger();
        var sounds = new java.util.ArrayList<MvpSound>();
        var damage = new MvpDamageFeedback(() -> events.incrementAndGet() % 2 == 0);
        var full = world(100, 100, 40);
        var other = world(100, 90, 20);
        damage.accept(null, full, "P1", 0, sounds::add);
        damage.accept(full, other, "P1", MS, sounds::add);
        check(sounds.equals(List.of(MvpSound.HIT)), "monster impact is audible, partner damage does not play local hurt");
        var numbers = paint(damage, MS, false);
        check(events.get()==2 && ink(numbers, 202, 90, 231, 114)>0 && ink(numbers, 463, 90, 489, 114)>0,
                "teammate and monster damage appear on selected opposite sides");
        check(ink(numbers, 238, 90, 290, 114)==0 && ink(numbers, 405, 90, 456, 114)==0, "numbers clear character silhouettes");
        var moved = new GameSnapshot(2, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P2", 320, 155, 90, 100)),
                List.of(new GameSnapshot.Monster("M1", "chaser", 360, 145, 20, 40)), List.of());
        var movingNumbers = paint(damage, MS, false, moved);
        check(ink(movingNumbers, 275, 122, 301, 150)>0 && ink(movingNumbers, 393, 118, 423, 140)>0
                && ink(movingNumbers, 202, 90, 231, 114)==0, "number anchors follow the positions actually rendered");
        check(damage.vignetteMillis(MS)==0, "other damage never flashes my screen");
        damage.accept(other, other, "P1", 3*MS, sounds::add);
        var hit = world(60, 100, 0);
        damage.accept(other, hit, "P1", 5*MS, sounds::add);
        check(sounds.equals(List.of(MvpSound.HIT, MvpSound.HURT, MvpSound.HIT)), "lethal impact and local hurt each play once");
        check(events.get()==4, "local hit and lethal monster hit counted, no healing/duplicate events");
        var corners = paint(damage, 5*MS, true);
        for(int x:new int[]{0,599}) { for(int y:new int[]{0,299}) {
            int color = corners.getRGB(x,y); check((color>>>24)>150 && ((color>>16)&255)>180, "red corner");
        } }
        check(corners.getRGB(300,150)==0 && corners.getRGB(300,0)==0, "center stays clear");
        check((paint(damage, 205*MS, true).getRGB(0,0)>>>24)<(corners.getRGB(0,0)>>>24), "vignette fades");
        check(ink(paint(damage, 500*MS, false), 45, 73, 86, 96)>0, "numbers rise and outlive vignette");
        check(damage.vignetteMillis(430*MS)==0 && ink(paint(damage, 730*MS, false),0,0,600,300)==0, "effects expire");
        damage.accept(full, hit, "P1", 900*MS, sounds::add); damage.reset();
        check(events.get()==7, "two simultaneous lethal shots keep separate numbers");
        check(damage.vignetteMillis(900*MS)==0 && ink(paint(damage,900*MS,false),0,0,600,300)==0, "room reset");
        System.out.println("PASS: four-corner damage flash, both sides, lethal damage, healing, duplicate frames, fade and reset");
    }
}
