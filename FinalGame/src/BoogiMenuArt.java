import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** 부기의 검은 눈 위에 원본의 작은 흰 반짝임을 따로 그린다. */
final class BoogiMenuArt {
    private static final int LEFT_GLINT_X = 413;
    private static final int RIGHT_GLINT_X = 449;
    private static final int GLINT_Y = 181;
    private static final int LEFT_GLINT_WIDTH = 2;
    private static final int RIGHT_GLINT_WIDTH = 3;
    private static final int GLINT_HEIGHT = 2;

    record Gaze(int x, int y) { }
    static final Gaze FORWARD = new Gaze(0, 0);

    private final Layer ambient;
    private final Layer lit;

    BoogiMenuArt(BufferedImage ambient, BufferedImage lit) {
        this.ambient = separateGlints(ambient);
        this.lit = separateGlints(lit);
    }

    static Gaze lookAt(double sceneX, double sceneY) {
        double dx = sceneX - 435;
        double dy = sceneY - 184;
        double distance = Math.max(42, Math.hypot(dx, dy));
        // 왼쪽 위에 있는 원본 반짝임을 눈 중앙으로 옮긴 뒤 검은 영역 안에서 움직인다.
        int x = 3 + (int) Math.round(3 * dx / distance);
        int y = 2 + (int) Math.round(2 * dy / distance);
        return new Gaze(x, y);
    }

    void paint(Graphics2D g, Graphics2D illumination, Gaze gaze) {
        g.drawImage(ambient.face(), 0, 0, null);
        if (illumination != null) { illumination.drawImage(lit.face(), 0, 0, null); }
        int x = LEFT_GLINT_X + gaze.x();
        int y = GLINT_Y + gaze.y();
        g.drawImage(ambient.glints(), x, y, null);
        if (illumination != null) { illumination.drawImage(lit.glints(), x, y, null); }
    }

    private static Layer separateGlints(BufferedImage original) {
        int width = original.getWidth();
        int height = original.getHeight();
        BufferedImage face = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        face.setRGB(0, 0, width, height, original.getRGB(0, 0, width, height, null, 0, width), 0, width);
        BufferedImage glints = new BufferedImage(RIGHT_GLINT_X - LEFT_GLINT_X + RIGHT_GLINT_WIDTH, GLINT_HEIGHT,
                BufferedImage.TYPE_INT_ARGB);
        copyGlint(face, glints, LEFT_GLINT_X, LEFT_GLINT_WIDTH);
        copyGlint(face, glints, RIGHT_GLINT_X, RIGHT_GLINT_WIDTH);
        return new Layer(face, glints);
    }

    private static void copyGlint(BufferedImage face, BufferedImage glints, int left, int width) {
        for (int row = 0; row < GLINT_HEIGHT; row++) {
            int y = GLINT_Y + row;
            int eyeColor = face.getRGB(left + width, y);
            for (int x = left; x < left + width; x++) {
                glints.setRGB(x - LEFT_GLINT_X, row, face.getRGB(x, y));
                face.setRGB(x, y, eyeColor);
            }
        }
    }

    private record Layer(BufferedImage face, BufferedImage glints) { }
}
