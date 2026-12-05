import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.JLabel;

/** 닉네임을 생략하지 않는다. 할당 폭을 넘을 때만 글자 크기와 가로 폭을 조절한다. */
final class MvpNameText {
    private MvpNameText() { }

    // 주어진 너비를 넘는 이름을 가로로 줄여 한 줄에 그린다.
    static int draw(Graphics2D g, String text, int x, int baseline, int width) {
        if (width <= 0 || text.isEmpty()) { return 0; }
        int natural = g.getFontMetrics().stringWidth(text);
        if (natural <= width) {
            g.drawString(text, x, baseline);
            return natural;
        }
        Graphics2D line = (Graphics2D) g.create();
        try {
            Font font = g.getFont();
            line.setFont(font.deriveFont(font.getSize2D() * Math.max(0.84f, width / (float) natural)));
            int measured = Math.max(1, line.getFontMetrics().stringWidth(text));
            line.translate(x, baseline);
            line.scale((double) width / measured, 1);
            line.drawString(text, 0, 0);
            return width;
        } finally { line.dispose(); }
    }

    static final class Label extends JLabel {
        private static final long serialVersionUID = 1L;
        // 이름 표시와 접근에 사용할 라벨을 만든다.
        Label(String name, String text) {
            super(text);
            setName(name);
        }
        // 라벨의 전체 이름을 텍스트와 툴팁에 저장한다.
        @Override public void setText(String text) {
            super.setText(text);
            setToolTipText(text);
        }
        // 현재 컴포넌트 폭 안에 이름이 한 줄로 들어오게 그린다.
        @Override protected void paintComponent(Graphics graphics) {
            var g = (Graphics2D) graphics.create();
            try {
                g.setFont(getFont());
                g.setColor(getForeground());
                var metrics = g.getFontMetrics();
                String line = getText();
                // 좁은 체력창에서는 칭호만 툴팁과 캐릭터 위에 남겨 닉네임을 우선한다.
                int titleEnd = line.indexOf("] ");
                if (line.startsWith("[") && titleEnd > 0 && metrics.stringWidth(line) >= getWidth()) {
                    line = line.substring(titleEnd + 2);
                }
                draw(g, line, 0, (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent(), getWidth() - 1);
            } finally { g.dispose(); }
        }
    }
}
