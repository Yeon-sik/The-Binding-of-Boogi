import java.awt.Color;
import java.awt.Graphics2D;
import java.util.List;

/** 대기실과 게임 안에서 같은 순서와 한 줄 높이로 표시하는 방 명단. */
final class MvpMemberTable {
    private static final Color MUTED = new Color(196, 176, 152);
    private static final Color LIGHT = new Color(255, 235, 209);
    private static final Color SELF = new Color(158, 204, 178);
    private static final Color ROW = new Color(46, 39, 47);

    private MvpMemberTable() { }

    // 참가자 이름, 태그와 기록을 명단의 한 행에 그린다.
    static void paint(Graphics2D g, List<GameScreen.Member> rows, String self, int x, int y, int width, int height) {
        int pad = Math.max(2, height / 3);
        int name = x + width * 16 / 100, tag = x + width * 56 / 100, clears = x + width * 79 / 100;
        var metrics = g.getFontMetrics();
        int baseline = (height - metrics.getHeight()) / 2 + metrics.getAscent();
        g.setColor(MUTED);
        g.drawString("자리", x+pad, y+baseline);
        g.drawString("닉네임", name, y+baseline);
        g.drawString("고유 태그", tag, y+baseline);
        MvpNameText.draw(g, "스테이지 클리어", clears, y+baseline, x+width-clears-pad);
        for (var row : rows) {
            y += height;
            g.setColor(ROW);
            g.fillRect(x,y,width,height-1);
            g.setColor(new Color(73, 61, 65));
            for (int column : new int[] {name, tag, clears}) {
                g.drawLine(column - pad / 2, y + 3, column - pad / 2, y + height - 4);
            }
            g.setColor(row.seat().equals(self) ? SELF : LIGHT);
            MvpNameText.draw(g, row.seat() + (row.seat().startsWith("S") ? " 관전" : " 참가"),
                    x+pad, y+baseline, name-x-2*pad);
            MvpNameText.draw(g, row.nickname(), name, y+baseline, tag-name-pad);
            MvpNameText.draw(g, row.tag(), tag, y+baseline, clears-tag-pad);
            MvpNameText.draw(g, row.clears()+"회", clears, y+baseline, x+width-clears-pad);
        }
    }
}
