import java.awt.AlphaComposite;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.JPanel;
import javax.swing.Timer;

/** 치장 화면에서 실제 경기와 같은 앞·뒷면 스프라이트를 표시한다. */
final class CostumePreview extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int LEFT = 300, TOP = 124, WIDTH = 258, HEIGHT = 178;
    private static final int FRONT_X = 370, REAR_X = 486, REAR_START_X = 467;
    static final long ENTRANCE_NANOS = 460_000_000L;
    private static final long REAR_DELAY_NANOS = 65_000_000L;
    private static final Font LABEL_FONT = RoomMenuArt.FONT.deriveFont(10f);
    record Poses(double frontX, double rearX, float rearOpacity) { }

    private final transient GameScreen screen;
    private final transient Supplier<RoomMenuArt.Lamp> lamp;
    private final transient Timer entrance = new Timer(16, event -> advance());
    private transient PlayerOutfit shown;
    private String caption = "미리보기";
    private long openedAt;

    // 외형 미리보기 패널과 등장 타이머를 준비한다.
    CostumePreview(GameScreen screen, String name, Supplier<RoomMenuArt.Lamp> lamp) {
        this.screen = screen;
        this.lamp = lamp;
        setName(name);
        setOpaque(false);
        setVisible(screen != null);
        getAccessibleContext().setAccessibleName("치장 미리보기");
    }

    // 미리보기 제목과 접근성 이름을 갱신한다.
    void setCaption(String caption) {
        if (this.caption.equals(caption)) { return; }
        this.caption = caption;
        getAccessibleContext().setAccessibleName(caption);
        repaint();
    }

    // 미리볼 외형을 바꾸고 화면을 다시 그린다.
    void showOutfit(PlayerOutfit outfit) {
        if (screen == null || Objects.equals(shown, outfit)) { return; }
        shown = outfit;
        getAccessibleContext().setAccessibleDescription(outfit == null ? null : outfit.hoodie().label
                + " 상의 · " + outfit.body().shell().label + " · 앞면과 뒷면");
        repaint();
    }

    // 옷장 화면의 지정된 영역에 미리보기를 배치한다.
    void placeOn(RoomMenuArt.PaperPage page) { page.place(this, LEFT, TOP, WIDTH, HEIGHT); }

    // 외형이 나타나는 입장 애니메이션을 시작한다.
    void playEntrance() {
        if (screen == null) { return; }
        openedAt = System.nanoTime();
        entrance.restart();
        repaint();
    }

    // 미리보기 입장 애니메이션의 타이머를 멈춘다.
    void stopEntrance() {
        entrance.stop();
    }

    // 패널이 화면에서 빠지면 입장 애니메이션을 멈춘다.
    @Override public void removeNotify() {
        stopEntrance();
        super.removeNotify();
    }

    // 경과 시간에 맞춰 입장 연출을 갱신하거나 종료한다.
    private void advance() {
        if (System.nanoTime() - openedAt >= ENTRANCE_NANOS) { stopEntrance(); }
        repaint();
    }

    // 경과 시간에서 앞모습과 뒷모습의 등장 위치를 계산한다.
    static Poses entrancePoses(long elapsed) {
        double slide = Math.clamp(elapsed / (double) ENTRANCE_NANOS, 0, 1);
        double reveal = Math.clamp((elapsed - REAR_DELAY_NANOS) / (double) (ENTRANCE_NANOS - REAR_DELAY_NANOS), 0, 1);
        double frontX = FRONT_X + (BoogiMenuArt.CENTER_X - FRONT_X) * Math.pow(1 - slide, 3);
        double rearX = REAR_X - (REAR_X - REAR_START_X) * Math.pow(1 - reveal, 3);
        return new Poses(frontX, rearX, (float) (reveal * reveal * (3 - 2 * reveal)));
    }

    // 조명과 외형의 앞뒤 모습, 제목을 그린다.
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (shown == null) { return; }
        Graphics2D g = RoomMenuArt.pixelGraphics(graphics);
        try {
            g.scale(getWidth() / (double) WIDTH, getHeight() / (double) HEIGHT);
            g.translate(-LEFT, -TOP);
            var poses = entrancePoses(entrance.isRunning() ? System.nanoTime() - openedAt : ENTRANCE_NANOS);
            int front = (int) Math.round(poses.frontX()), rear = (int) Math.round(poses.rearX());
            int feet = BoogiMenuArt.FEET_Y;
            var light = lamp.get();
            RoomMenuArt.paintOutfitShadow(g, light, front, 1f);
            RoomMenuArt.paintOutfitShadow(g, light, rear, poses.rearOpacity());

            g.setFont(LABEL_FONT);
            caption(g, caption, BoogiMenuArt.CENTER_X, TOP + 13);
            screen.paintOutfitPreview(g, shown, false, front, feet, BoogiMenuArt.SCALE);
            caption(g, "앞면", front, feet + 25);
            if (poses.rearOpacity() > 0f) {
                g.setComposite(AlphaComposite.SrcOver.derive(poses.rearOpacity()));
                screen.paintOutfitPreview(g, shown, true, rear, feet, BoogiMenuArt.SCALE);
                caption(g, "뒷면", rear, feet + 25);
            }
        } finally { g.dispose(); }
    }

    // 미리보기 제목을 그림자와 함께 가운데 정렬해 그린다.
    private static void caption(Graphics2D g, String text, int center, int baseline) {
        int left = center - g.getFontMetrics().stringWidth(text) / 2;
        g.setColor(RoomMenuArt.BACKGROUND);
        g.drawString(text, left + 1, baseline + 1);
        g.setColor(RoomMenuArt.CREAM);
        g.drawString(text, left, baseline);
    }
}
