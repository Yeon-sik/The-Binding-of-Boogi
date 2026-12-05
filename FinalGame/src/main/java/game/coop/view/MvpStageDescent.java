import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;

/** 서버의 층 이동 시간에 맞춰 계단으로 내려가고, 새 방의 실제 입장 위치에서 시야를 연다. */
final class MvpStageDescent {
    static final long CLOSE_NANOS = 560_000_000L, OPEN_NANOS = 510_000_000L;
    private static final int WIDTH = 256, HEIGHT = 144, CX = WIDTH / 2, HORIZON = 50;
    private static final Color VOID = new Color(22, 15, 26), WALL = new Color(39, 28, 42),
            GROUT = new Color(43, 30, 42), BRICK = new Color(65, 44, 53), EDGE = new Color(94, 62, 63),
            STEP = new Color(73, 51, 58), LIP = new Color(125, 83, 76), BEVEL = new Color(158, 110, 88),
            BRASS = new Color(196, 134, 78), FLAME = new Color(255, 214, 133), LIGHT = new Color(255, 229, 178),
            LAMP_GLOW = new Color(200, 106, 54, 23), RISER = new Color(55, 39, 47);
    private BufferedImage shaft;
    private int floor, anchorX, anchorY;
    private long departAt, arriveAt;
    private boolean arriving;

    // 다음 층으로 내려가는 애니메이션 상태를 초기화한다.
    void reset() { floor = 0; arriving = false; }

    // 스냅샷 전환을 감지해 계단 하강 및 도착 연출을 시작한다.
    void accept(GameSnapshot previous, GameSnapshot next, String self, long now) {
        if (previous == null) { reset(); }
        MvpRoomGrid.Size room = MvpRoomGrid.sizeOf(next);
        if (next.phase() == GameSnapshot.Phase.TRANSITION) {
            if (floor != next.stageId() + 1 || arriving) {
                floor = next.stageId() + 1;
                arriving = false;
                departAt = now;
                anchorX = next.dungeon() == null ? room.centerX() : MvpStageExit.centerX(room);
                anchorY = next.dungeon() == null ? room.centerY() : MvpStageExit.centerY(room);
            }
        } else if (next.phase() != GameSnapshot.Phase.RUNNING) {
            reset();
        } else if (previous != null && next.stageId() > previous.stageId()) {
            if (floor != next.stageId()) { departAt = now - CLOSE_NANOS; }
            floor = next.stageId();
            arriveAt = now;
            arriving = true;
            anchorX = room.centerX();
            anchorY = room.centerY();
            for (var player : next.players()) {
                if (player.playerId().equals(self)) {
                    anchorX = player.x() + MvpGameRules.PLAYER_SIZE / 2;
                    anchorY = player.y() + MvpGameRules.PLAYER_SIZE / 2;
                    break;
                }
            }
        }
    }

    // 현재 계단을 내려가거나 새 층이 드러나는 연출 중인지 확인한다.
    boolean active(long now) { return floor != 0 && (!arriving || now - arriveAt < OPEN_NANOS); }

    // 계단 하강과 다음 층이 드러나는 장면을 화면에 그린다.
    void paint(Graphics2D graphics, int w, int h, AffineTransform roomToScreen, Font font, long now) {
        if (!active(now) || w <= 0 || h <= 0) { return; }
        double opening = arriving ? ease((now - arriveAt) / (double) OPEN_NANOS)
                : 1 - ease((now - departAt) / (double) CLOSE_NANOS);
        if (opening >= 1) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(0, 0, w, h);
            if (opening > 0) {
                Point2D anchor = roomToScreen.transform(new Point2D.Double(anchorX, anchorY), null);
                int x = (int) Math.round(anchor.getX()), y = (int) Math.round(anchor.getY());
                int dx = Math.max(x, w - x);
                int dy = Math.max(y, h - y);
                int radius = (int) Math.ceil((dx + dy + 4) * opening);
                Path2D mask = new Path2D.Double(Path2D.WIND_EVEN_ODD);
                mask.append(new java.awt.Rectangle(0, 0, w, h), false);
                int bevel = radius / 2;
                mask.moveTo(x - bevel, y - radius); mask.lineTo(x + bevel, y - radius);
                mask.lineTo(x + radius, y - bevel); mask.lineTo(x + radius, y + bevel);
                mask.lineTo(x + bevel, y + radius); mask.lineTo(x - bevel, y + radius);
                mask.lineTo(x - radius, y + bevel); mask.lineTo(x - radius, y - bevel);
                mask.closePath();
                g.clip(mask);
            }
            if (shaft == null) { shaft = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB); }
            double seconds = Math.max(0, now - departAt) / 1.0e9;
            Graphics2D scene = shaft.createGraphics();
            try { paintShaft(scene, seconds); } finally { scene.dispose(); }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(shaft, 0, 0, w, h, null);
            if (seconds > 0.32) {
                String title = "지하 " + floor + "층";
                g.setFont(font);
                var metrics = g.getFontMetrics();
                int cx = w / 2, baseline = h * 40 / 100;
                int half = metrics.stringWidth(title) / 2;
                g.setColor(VOID); g.drawString(title, cx - half + 2, baseline + 2);
                g.setColor(LIGHT); g.drawString(title, cx - half, baseline);
                g.setColor(BRASS);
                g.fillRect(cx - half - 20, baseline - metrics.getAscent() / 3, 11, 2);
                g.fillRect(cx + half + 9, baseline - metrics.getAscent() / 3, 11, 2);
            }
        } finally { g.dispose(); }
    }

    // 계단 연출의 진행률을 부드럽게 보정한다.
    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    // 경과 시간에 맞춰 층 사이의 통로를 그린다.
    private static void paintShaft(Graphics2D g, double seconds) {
        g.setColor(WALL); g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(VOID); g.fillRect(CX - 23, HORIZON - 14, 46, 24);
        // 석조 아치와 등잔은 계단보다 천천히 시야를 지나간다.
        double travel = seconds * 1.7;
        double arches = travel / 3.0;
        int archIndex = (int) arches;
        for (int i = 0; i < 6; i++) {
            double z = (i + arches - archIndex) / 5.0;
            double depth = z * z;
            int span = 20 + (int) (depth * 166);
            int crown = HORIZON - 13 - (int) (depth * 79);
            int foot = HORIZON + 10 + (int) (depth * 106);
            int cut = span / 3, thickness = Math.max(1, span / 16);
            g.setColor(BRICK);
            int l = CX - span, r = CX + span;
            g.fillPolygon(new int[]{l, l, l + cut, r - cut, r, r, r - thickness, r - thickness,
                            r - cut, l + cut, l + thickness, l + thickness},
                    new int[]{foot, crown + cut, crown, crown, crown + cut, foot, foot, crown + cut + 1,
                            crown + thickness, crown + thickness, crown + cut + 1, foot}, 12);
            g.setColor(EDGE);
            g.drawLine(CX - span, crown + cut, CX - span, foot);
            g.drawLine(CX - span + cut, crown, CX + span - cut, crown);
            g.setColor(GROUT);
            for (int j = 1; j <= 3; j++) {
                int course = crown + cut + j * (foot - crown - cut) / 4;
                g.drawLine(CX - span, course, CX - span + thickness, course);
                g.drawLine(CX + span - thickness, course, CX + span, course);
            }
            if (i > 1) {
                int side = ((i - archIndex) & 1) == 0 ? -1 : 1;
                int lx = CX + side * (span - thickness - 2), ly = HORIZON - (int) (depth * 12);
                int size = Math.max(1, span / 29);
                g.setColor(LAMP_GLOW);
                g.fillOval(lx - size * 4, ly - size * 5, size * 8, size * 8);
                g.fillOval(lx - 2 * size, ly - 3 * size, size * 5, size * 5);
                g.setColor(VOID); g.fillRect(lx - size, ly, 2 * size + 1, 2 * size + 1);
                g.setColor(BRASS); g.fillRect(lx - size, ly - size, 2 * size + 1, size + 1);
                int flicker = (int) (seconds * 8 + i) & 1;
                g.setColor(FLAME); g.fillRect(lx, ly - 2 * size - flicker, size, size * 2);
            }
        }
        double stride = travel - Math.floor(travel);
        for (int i = 0; i < 13; i++) {
            double z = (i + stride) / 11.0;
            double depth = z * z;
            int edge = HORIZON + 10 + (int) (depth * 98), span = 19 + (int) (depth * 142);
            int riser = Math.max(1, (int) (z * 11));
            int left = CX - span;
            int nextEdge = HORIZON + 10 + (int) (Math.pow(z + 1 / 11.0, 2) * 98);
            g.setColor(RISER); g.fillRect(left, edge, span * 2, nextEdge - edge);
            g.setColor(STEP); g.fillRect(left, edge, span * 2, riser + 2);
            g.setColor(LIP); g.fillRect(left, edge, span * 2, Math.max(1, riser / 4));
            g.setColor(BEVEL); g.fillRect(left + 1, edge, Math.max(2, span / 5), 1);
            g.setColor(GROUT);
            int joint = CX + ((((i - (int) travel) & 1) == 0) ? -span / 3 : span / 4);
            g.drawLine(joint, edge + 1, joint - 2, edge + riser);
            if (span > 36) {
                int nick = CX - span / 2;
                g.setColor(LIP); g.drawLine(nick, edge + riser / 2, nick + span / 12, edge + riser / 2);
                g.setColor(WALL); g.fillRect(left, nextEdge - 1, span * 2, 1);
            }
        }
    }
}
