import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** 최종 승리가 확정되면 지하의 문을 열고 두 부기가 아침 캠퍼스로 돌아온다. */
final class MvpEndingScene {
    static final int DURATION_MS = 6_800;
    private static final int W = 320, H = 176;
    private static final Color INK = new Color(30, 24, 43), STONE = new Color(66, 54, 71),
            MORTAR = new Color(49, 42, 58), SUN = new Color(255, 221, 151),
            DAWN = new Color(236, 169, 134), HAZE = new Color(201, 149, 149),
            ROOF = new Color(123, 106, 131), WINDOW = new Color(242, 195, 150),
            TREES = new Color(79, 91, 98), LEAVES = new Color(103, 112, 106),
            WALK = new Color(189, 151, 139), JOINT = new Color(159, 129, 127),
            CREAM = new Color(255, 239, 197);
    private final Font title, hint;
    private BufferedImage film;
    private String match;
    private long starts;
    private boolean skipped;

    // 엔딩 제목과 안내에 사용할 글꼴을 준비한다.
    MvpEndingScene(MvpSprites sprites) {
        title = sprites.font(17);
        hint = sprites.font(8);
    }

    // 승리 스냅샷을 받으면 보스 처치 연출 뒤로 엔딩을 예약한다.
    void accept(VerifiedSnapshot next, long now, int bossMillis) {
        if (next.game().phase() != GameSnapshot.Phase.CLEARED) { reset(); return; }
        if (!next.matchId().equals(match)) {
            match = next.matchId();
            starts = now + bossMillis * 1_000_000L;
            skipped = false;
        }
    }

    // 이전 경기의 엔딩 상태를 초기화한다.
    void reset() { match = null; skipped = false; }
    // 엔딩이 끝나기까지 남은 밀리초를 계산한다.
    int remaining(long now) {
        if (match == null || skipped) { return 0; }
        return (int) Math.max(0, (starts + DURATION_MS * 1_000_000L - now + 999_999L) / 1_000_000L);
    }
    // 이미 시작한 엔딩을 건너뛰고 성공 여부를 반환한다.
    boolean skip(long now) {
        if (remaining(now) == 0 || now < starts) { return false; }
        skipped = true;
        return true;
    }

    // 캠퍼스로 돌아오는 부기와 컷씬의 배경을 그린다.
    void paint(Graphics2D g, int x, int y, int width, int height, long now, GameSnapshot world, MvpArenaRenderer renderer) {
        if (match == null || skipped || now < starts || world == null) { return; }
        double t = Math.min(DURATION_MS / 1000.0, (now - starts) / 1.0e9);
        if (film == null) { film = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); }
        Graphics2D shot = film.createGraphics();
        try {
            campus(shot, t);
            double walk = ease((t - 1.12) / 2.7);
            int party = world.players().size();
            for (int i = 0; i < party; i++) {
                double pos = i - (party - 1) / 2.0;
                int cx = W / 2 + (int) (pos * (28 + 42 * walk)), feet = 120 + (int) (41 * walk);
                shot.setColor(JOINT); shot.fillOval(cx - 13, feet - 3, 26, 5);
                int step = walk > 0 && walk < 1 ? ((int) (t * 6) + i) % 4 : -1;
                renderer.paintEndingPlayer(shot, world.players().get(i).playerId(), cx, feet, 0.48 + 0.30 * walk, step, now);
            }
            gate(shot, (int) Math.round(W / 2.0 * ease((t - .25) / 1.65)));
            if (t > 2.1 && t < 4.9) {
                double flight = (t - 2.1) / 2.8;
                int px = (int) (110 + 220 * flight), py = (int) (119 - 75 * flight - 38 * Math.sin(Math.PI * flight));
                shot.setColor(CREAM); shot.fillPolygon(new int[]{px-10, px+9, px-3}, new int[]{py, py-5, py+4}, 3);
                shot.setColor(ROOF); shot.drawLine(px-3, py+3, px+6, py-4);
            }
            if (t > 3.85) {
                shot.setComposite(AlphaComposite.SrcOver.derive((float) ease((t - 3.85) / .72)));
                shot.setFont(title);
                String line = "과제 제출 완료";
                int left = (W - shot.getFontMetrics().stringWidth(line)) / 2;
                shot.setColor(INK); shot.drawString(line, left + 1, 37);
                shot.setColor(CREAM); shot.drawString(line, left, 36);
                shot.setComposite(AlphaComposite.SrcOver);
            }
            shot.setColor(INK); shot.fillRect(0, 0, W, 7); shot.fillRect(0, H-12, W, 12);
            shot.setFont(hint); shot.setColor(CREAM);
            String skip = "Esc  건너뛰기";
            shot.drawString(skip, W-6-shot.getFontMetrics().stringWidth(skip), H-3);
        } finally { shot.dispose(); }
        Graphics2D out = (Graphics2D) g.create();
        try {
            out.clipRect(x, y, width, height);
            out.setComposite(AlphaComposite.SrcOver.derive((float) ease(t / .34)));
            out.setColor(INK); out.fillRect(x, y, width, height);
            double scale = Math.min(width / (double) W, height / (double) H);
            int w = (int) Math.round(W * scale), h = (int) Math.round(H * scale);
            out.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            out.drawImage(film, x+(width-w)/2, y+(height-h)/2, w, h, null);
        } finally { out.dispose(); }
    }

    // 컷씬의 이동 진행률을 부드럽게 보정한다.
    private static double ease(double value) {
        double s = Math.clamp(value, 0, 1);
        return s * s * (3 - 2 * s);
    }

    // 컷씬 시간에 따라 캠퍼스와 새벽 배경을 그린다.
    private static void campus(Graphics2D g, double t) {
        g.setColor(HAZE); g.fillRect(0, 0, W, H);
        g.setColor(DAWN); g.fillRect(0, 47, W, 65);
        g.setColor(SUN); g.fillOval(232, 48 - (int)(9 * ease(t / 4)), 34, 34);
        g.setColor(WINDOW);
        for (int i = 0; i < 6; i++) {
            int x = (int)(i * 61 + t * (1 + i % 2)) % (W + 44) - 40, y = 23 + i * 13 % 38;
            g.fillRect(x, y, 34, 2); g.fillRect(x+7, y-2, 19, 2);
        }
        g.setColor(ROOF); g.fillRect(0, 91, W, 24);
        for (int i = 0; i < 8; i++) {
            int x = i*45-8, y = 75 + i*7%18;
            g.fillRect(x, y, 38, 24);
            g.setColor(WINDOW);
            for (int j = 0; j < 5; j++) { g.fillRect(x+4+j*6, y+5, 2, 4); }
            g.setColor(ROOF);
        }
        g.setColor(STONE); g.fillRect(84, 53, 17, 50); g.fillRect(81, 53, 23, 3);
        g.fillPolygon(new int[]{80, 93, 105}, new int[]{53, 38, 53}, 3);
        g.setColor(CREAM); g.fillOval(87, 59, 11, 11);
        g.setColor(INK); g.drawLine(92, 64, 92, 61); g.drawLine(92, 64, 96, 64);
        g.setColor(TREES); g.fillRect(0, 107, W, 14);
        for (int i = 0; i < 12; i++) {
            int x = i*31-12, y = 101 + i*7%9;
            g.setColor(TREES); g.fillRect(x, y, 26, 14); g.fillRect(x+5, y-5, 15, 6);
            g.setColor(LEAVES); g.fillRect(x+5, y-5, 11, 2);
        }
        g.setColor(WALK); g.fillRect(0, 121, W, H-121);
        g.setColor(JOINT);
        for (int row : new int[]{123, 128, 137, 152, 173}) { g.drawLine(0, row, W, row); }
        for (int i = -4; i <= 4; i++) { g.drawLine(W/2+i*20, 121, W/2+i*94, H); }
    }

    // 캠퍼스 입구 양쪽의 문을 이동량에 맞춰 그린다.
    private static void gate(Graphics2D g, int travel) {
        for (int side : new int[]{-1, 1}) {
            int x = side < 0 ? -travel : W/2+travel;
            g.setColor(STONE); g.fillRect(x, 0, W/2, H);
            g.setColor(MORTAR);
            for (int row = 0; row < 8; row++) {
                int y = row*23; g.fillRect(x, y, W/2, 2);
                for (int block = row%2*20; block < W/2; block += 44) { g.fillRect(x+block, y, 2, 23); }
            }
            int edge = side < 0 ? x+W/2-4 : x;
            g.setColor(INK); g.fillRect(edge, 0, 4, H);
            g.setColor(SUN); g.fillRect(edge+1, 21, 1, H-34);
            int hinge = side < 0 ? edge-11 : edge+5;
            g.fillRect(hinge, 82, 9, 2); g.fillRect(hinge+2, 84, 5, 5);
        }
    }
}
