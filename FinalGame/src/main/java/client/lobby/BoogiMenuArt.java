import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** 메뉴 아틀라스의 64×64 부기에서 두 눈의 반짝임을 따로 그린다. */
final class BoogiMenuArt {
    // entrance/atlas.json에 표시된 캐릭터 위치와 배율이다.
    private static final int SCENE_X = 364;
    private static final int SCENE_Y = 148;
    static final int SCALE = 2;
    static final int CENTER_X = SCENE_X + 32 * SCALE;
    static final int FEET_Y = SCENE_Y + 60 * SCALE;
    private static final int LEFT_EYE_X = 27;
    private static final int RIGHT_EYE_X = 41;
    private static final int EYE_Y = 27;
    private static final int ORIGINAL_GLINT_OFFSET = -1;

    record Gaze(int x, int y) { }
    static final Gaze FORWARD = new Gaze(0, 0);

    private final BufferedImage face;
    private final Color leftGlint;
    private final Color rightGlint;

    // 부기 스프라이트에서 움직일 눈빛 레이어를 분리한다.
    BoogiMenuArt(BufferedImage sprite) {
        int width = sprite.getWidth();
        int height = sprite.getHeight();
        face = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        face.setRGB(0, 0, width, height, sprite.getRGB(0, 0, width, height, null, 0, width), 0, width);
        leftGlint = separateGlint(LEFT_EYE_X);
        rightGlint = separateGlint(RIGHT_EYE_X);
    }

    // 메뉴 안의 목표 위치를 향하도록 양쪽 눈빛의 이동량을 계산한다.
    static Gaze lookAt(double sceneX, double sceneY) {
        double dx = sceneX - (SCENE_X + (LEFT_EYE_X + RIGHT_EYE_X) / 2 * SCALE);
        double dy = sceneY - (SCENE_Y + EYE_Y * SCALE);
        double distance = Math.max(42, Math.hypot(dx, dy));
        // 눈의 대각선 모서리까지 한 픽셀을 남기는 위치는 중앙과 십자 방향 안쪽이다.
        if (Math.abs(dx) >= Math.abs(dy)) { return new Gaze((int) Math.round(dx / distance), 0); }
        return new Gaze(0, (int) Math.round(dy / distance));
    }

    // 부기 얼굴과 방향이 적용된 눈빛을 그린다.
    void paint(Graphics2D g, Gaze gaze) {
        g.drawImage(face, SCENE_X, SCENE_Y, face.getWidth() * SCALE, face.getHeight() * SCALE, null);
        paintGlint(g, leftGlint, LEFT_EYE_X, gaze);
        paintGlint(g, rightGlint, RIGHT_EYE_X, gaze);
    }

    // 현재 외형을 메뉴 캐릭터 위치에 그린다.
    static void paintOutfit(Graphics2D graphics, GameScreen screen, PlayerOutfit outfit) {
        screen.paintOutfitPreview(graphics, outfit, false, CENTER_X, FEET_Y, SCALE);
    }

    // 스프라이트에서 눈빛 색을 빼고 원래 자리를 채운다.
    private Color separateGlint(int eyeX) {
        int x = eyeX + ORIGINAL_GLINT_OFFSET;
        int y = EYE_Y + ORIGINAL_GLINT_OFFSET;
        Color glint = new Color(face.getRGB(x, y), true);
        face.setRGB(x, y, face.getRGB(eyeX, EYE_Y));
        return glint;
    }

    // 시선 위치에 눈빛 픽셀 하나를 그린다.
    private static void paintGlint(Graphics2D g, Color color, int eyeX, Gaze gaze) {
        g.setColor(color);
        g.fillRect(SCENE_X + (eyeX + gaze.x()) * SCALE, SCENE_Y + (EYE_Y + gaze.y()) * SCALE, SCALE, SCALE);
    }
}
