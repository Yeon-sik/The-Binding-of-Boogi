import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** 검은 시작 화면과 메뉴가 한 장의 타이틀 시트와 같은 프레임 시계를 공유한다. */
final class RoomTitleArt {
    static final int X = 32, Y = 5, WIDTH = 236, HEIGHT = 98;
    private static final BufferedImage SHEET = RoomMenuAssets.image("ui/concepts/scene-layers-v1/title/title-sheet.png");

    private RoomTitleArt() { }

    // 경과 시간에 맞는 타이틀 프레임을 지정한 위치에 그린다.
    static void paint(Graphics2D graphics, double x, double y, double width, double height, long millis) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.scale(width / WIDTH, height / HEIGHT);
            if (SHEET != null) {
                long phase = Math.floorMod(millis, 730);
                int frame = phase < 290 ? 0 : phase < 480 ? 1 : 2;
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(SHEET, 0, 0, WIDTH, HEIGHT, frame * WIDTH, 0, (frame + 1) * WIDTH, HEIGHT, null);
            } else {
                g.setColor(new Color(0xffedd8));
                g.setFont(new Font(Font.DIALOG, Font.BOLD, 21));
                String name = "The Binding of Boogi";
                g.drawString(name, (WIDTH - g.getFontMetrics().stringWidth(name)) / 2, 58);
            }
        } finally { g.dispose(); }
    }
}
