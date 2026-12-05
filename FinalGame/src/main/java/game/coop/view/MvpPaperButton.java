import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.AbstractButton;

/** 방 참가 원본의 평상시, 마우스 진입, 눌림 프레임을 모든 화면에서 공유한다. */
final class MvpPaperButton {
    enum Icon {
        NONE, CREATE(0), ROOMS(1), SETTINGS(2), EXIT(3), LOGIN(4), SIGNUP(5),
        BOOK("000 7df 421 421 421 421 421 421 7df 020 000"),
        SHIRT("000 18c 272 401 401 505 104 104 104 1fc 000"),
        STAR("020 020 050 050 78f 202 104 088 154 222 000"),
        CHAT("000 7ff 401 401 555 401 401 7bf 040 080 000"),
        SOUND("010 030 051 392 492 494 492 392 051 030 010"),
        CHECK("000 001 003 006 00c 418 630 360 1c0 080 000"),
        BACK("000 040 0c0 180 3fe 7ff 302 182 082 002 000"),
        LIST("000 000 5ff 000 000 5ff 000 000 5ff 000 000"),
        EYE("000 000 0f8 104 272 471 272 104 0f8 000 000"),
        EDIT("003 005 00a 014 028 050 0a0 140 280 300 7ff"),
        REFRESH("000 0fa 106 20e 400 401 001 382 304 2f8 000"),
        BOX("000 3fe 202 202 222 272 222 202 202 3fe 000"),
        SEND("000 600 780 1e0 078 7ff 078 1e0 780 600 000"),
        MINUS("000 000 000 000 000 3fe 3fe 000 000 000 000");

        final int row;
        final int[] pixels;
        // 별도 그림이 없는 버튼 아이콘 설정을 만든다.
        Icon() { row = -1; pixels = null; }
        // 스프라이트 시트의 행 번호로 버튼 아이콘을 설정한다.
        Icon(int row) { this.row = row; pixels = null; }
        // 문자 그림을 픽셀 마스크 버튼 아이콘으로 바꾼다.
        Icon(String mask) {
            row = -1;
            pixels = java.util.Arrays.stream(mask.split(" ")).mapToInt(s -> Integer.parseInt(s,16)).toArray();
        }
    }

    private static final String PATH = "ui/concepts/buttons-v1/icon-motion/";
    private static final BufferedImage SHEET = MvpSprites.loadImage(MvpSprites.assetRoot(), PATH + "button-base-sheet.png");
    private static final BufferedImage ICONS = MvpSprites.loadImage(MvpSprites.assetRoot(), PATH + "icon-sheet.png");
    private static final Color[] INK = {new Color(0x252B3F), new Color(0xFFEDD8), new Color(0xF2D7BB)};
    private static final Color[] FILL = {new Color(0xC9A989), new Color(0x873B50), new Color(0x552839)};

    private MvpPaperButton() { }

    // 버튼의 입력 상태에 맞춰 종이 바탕, 아이콘과 글자를 그린다.
    static void paint(AbstractButton button, Graphics2D g, Icon icon, Font font, int frame) {
        int w = button.getWidth(), h = button.getHeight();
        if (w < 3 || h < 3) { return; }
        var model = button.getModel();
        int state = !button.isEnabled() ? 0 : model.isPressed() && model.isArmed() ? 2 : model.isRollover() ? 1 : 0;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        if (!button.isEnabled()) { g.setComposite(AlphaComposite.SrcOver.derive(0.55f)); }
        String text = button.getText();
        boolean symbol = text.isEmpty() && icon != Icon.NONE;
        boolean original = SHEET != null && (icon == Icon.ROOMS && text.equals("방 참가")
                || icon == Icon.CREATE && text.equals("방 만들기"));
        int sx = 2 + state * 140;
        if (original) {
            int sy = 2 + icon.row * 28;
            g.drawImage(SHEET, 0,0,w,h, sx,sy,sx+134,sy+23,null);
        } else {
            paper(g, sx, state, w, h);
        }

        int shift = state == 2 ? Math.max(1, Math.round(h / 23f)) : 0;
        int unit = Math.max(1, Math.round(h / 23f));
        int side = Math.max(1, Math.round(11*h/23f));
        int padding = Math.max(2, Math.round(h*0.18f));
        int iconMargin = Math.round(20*h/23f);
        g.setFont(font.deriveFont(Math.max(1f, Math.round(h * 0.5f))));
        boolean withIcon = icon != Icon.NONE && (symbol || original
                || w - 2*iconMargin >= g.getFontMetrics().stringWidth(text));
        g.setColor(INK[state]);
        if (withIcon) {
            int x = symbol ? (w-side)/2 : Math.round(7*h/23f);
            int y = Math.round(5*h/23f) + shift;
            paintIcon(g, icon, frame, x, y, side);
        }
        if (!original && !symbol) {
            int margin = withIcon ? iconMargin : w >= 3*h ? Math.round(14*h/23f) : padding;
            int available = Math.max(1, w - 2*margin);
            float size = Math.max(1, Math.round(h * 0.54f));
            g.setFont(font.deriveFont(size));
            while (size > 1 && g.getFontMetrics().stringWidth(text) > available) {
                g.setFont(font.deriveFont(--size));
            }
            var metrics = g.getFontMetrics();
            g.drawString(text, (w-metrics.stringWidth(text))/2,
                    (h-metrics.getHeight())/2 + metrics.getAscent() - unit + shift);
        }
        if (state == 0 && (button.isFocusOwner() || button.isSelected())) {
            g.setColor(new Color(0x76384C));
            g.drawRect(3*unit, 3*unit, w-6*unit-1, h-8*unit-1);
        }
    }

    // 버튼 상태에 맞는 종이 스프라이트나 기본 바탕을 그린다.
    private static void paper(Graphics2D g, int sx, int state, int w, int h) {
        if (SHEET == null) {
            g.setColor(FILL[state]); g.fillRect(1,1,w-2,h-2);
            g.setColor(INK[state]); g.drawRect(0,0,w-1,h-1);
            return;
        }
        // 원본 글자가 없는 좌우를 높이에 맞춰 보존하고 가운데 종이만 늘린다.
        // 좁은 조작 버튼은 오른쪽 화살표와 글자가 충돌하지 않도록 끝 테두리만 쓴다.
        int edge = w >= 3*h ? 36 : 6;
        int cap = Math.min((w-1)/2, Math.max(1, Math.round(edge*h/23f)));
        g.drawImage(SHEET, 0,0,cap,h, sx,30,sx+edge,53,null);
        g.drawImage(SHEET, cap,0,w-cap,h, sx+37,30,sx+38,53,null);
        g.drawImage(SHEET, w-cap,0,w,h, sx+134-edge,30,sx+134,53,null);
    }

    // 에셋이나 픽셀 마스크에서 버튼 아이콘을 그린다.
    private static void paintIcon(Graphics2D g, Icon icon, int frame, int x, int y, int size) {
        if (icon.pixels == null && ICONS == null) { return; }
        int sx = 1 + Math.floorMod(frame,3)*13, sy = 1 + icon.row*13;
        for (int j = 0; j < 11; j++) {
            for (int i = 0; i < 11; i++) {
                boolean on = icon.pixels == null ? (ICONS.getRGB(sx+i,sy+j) >>> 24) != 0
                        : (icon.pixels[j] & (1 << (10-i))) != 0;
                if (!on) { continue; }
                int l = Math.round(i*size/11f), t = Math.round(j*size/11f);
                g.fillRect(x+l, y+t, Math.round((i+1)*size/11f)-l, Math.round((j+1)*size/11f)-t);
            }
        }
    }
}
