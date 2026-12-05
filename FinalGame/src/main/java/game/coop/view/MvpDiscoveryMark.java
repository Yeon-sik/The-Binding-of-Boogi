import java.awt.Color;
import java.awt.Graphics2D;

/** 왕관과 겹치지 않도록 캐릭터의 어깨 옆에 떠 있는 도트 장식. */
final class MvpDiscoveryMark {
    private static final String[] LEAF = {
        "       ### ", "      #+++#", " ### #++o+#", "#+++#++oo# ", "#+oo+#oo#  ",
        " #ooo#o#   ", "  ###o#    ", "    #o#    ", "    #o#    ", "     #     "};
    private static final String[] MOON = {
        "    ####   ", "  ##++#    ", " #++o#   + ", " #+oo#     ", "#++oo#     ",
        "#+ooo#     ", "#+oooo#    ", " #ooooo####", " #oooooooo#", "  ##oooo## ", "    ####   "};
    private static final String[] SUN = {
        "     +     ", " +   +   + ", "    ###    ", "   #+++#   ", "  #++ooo#  ",
        "++#+oooo#++", "  #ooooo#  ", "   #ooo#   ", "    ###    ", " +   +   + ", "     +     "};
    private static final Color EDGE = new Color(49, 30, 40);
    private static final Color LIGHT = new Color(255, 248, 177);
    private static final Color GREEN = new Color(116, 212, 82), BLUE = new Color(128, 198, 255), GOLD = new Color(255, 154, 39);
    private MvpDiscoveryMark() { }

    // 장착한 도감 표식을 지정한 위치와 배율로 그린다.
    static void paint(Graphics2D g, PlayerOutfit.Mark mark, int x, int y, double scale) {
        if (mark == PlayerOutfit.Mark.NONE) { return; }
        var rows = switch (mark) { case LEAF -> LEAF; case MOON -> MOON; default -> SUN; };
        Color fill = switch (mark) { case LEAF -> GREEN; case MOON -> BLUE; default -> GOLD; };
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                char c = rows[row].charAt(col);
                if (c == ' ') { continue; }
                g.setColor(c == '#' ? EDGE : c == '+' ? LIGHT : fill);
                int l = (int) Math.round((col-5)*scale), t = (int) Math.round((row-5)*scale);
                g.fillRect(x+l, y+t, (int) Math.round((col-4)*scale)-l, (int) Math.round((row-4)*scale)-t);
            }
        }
    }
}
