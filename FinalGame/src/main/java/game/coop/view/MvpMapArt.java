import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** 실제 방 연결과 탐험 상태를 종이 미니맵·확대 지도에 조립한다. */
final class MvpMapArt {
    static final int COMPACT_WIDTH = 140;
    static final int COMPACT_HEIGHT = 129;
    static final int EXPANDED_WIDTH = 320;
    static final int EXPANDED_HEIGHT = 272;
    private static final String ROOT = "ui/concepts/dungeon-map-v1/parts/";
    private static final Color TEXT = new Color(226, 209, 178);
    private static final Color MUTED = new Color(172, 148, 136);
    private final Map<String, BufferedImage> parts;
    private final Font font;

    // 지도 스프라이트와 표시용 글꼴을 보관한다.
    private MvpMapArt(Map<String, BufferedImage> parts, Font font) { this.parts = Map.copyOf(parts); this.font = font; }

    // 던전 지도 배경과 방별 아이콘을 불러온다.
    static MvpMapArt load(Function<String, BufferedImage> loader, Font font) {
        var parts = new HashMap<String, BufferedImage>();
        for (String id : new String[] {"paper-compact", "paper-expanded", "room-cleared", "room-visited", "room-unvisited",
                "room-current-0", "room-current-1", "room-current-2", "link-horizontal", "link-vertical",
                "marker-entrance", "marker-normal", "marker-gold", "marker-shop", "marker-boss", "marker-check", "marker-unknown"}) {
            BufferedImage image = loader.apply(ROOT + id + ".png");
            if (image == null) { return null; }
            parts.put(id, image);
        }
        return new MvpMapArt(parts, font);
    }

    // 시간에 따라 현재 방 표식의 애니메이션 프레임을 고른다.
    static int currentFrame(long now) {
        long millis = Math.floorMod(now / 1_000_000L, 960);
        return millis < 360 ? 0 : millis < 540 ? 1 : 2;
    }

    // 방 연결과 방문 여부를 작은 지도 또는 확장 지도로 그린다.
    void paint(Graphics2D graphics, MvpDungeonView dungeon, int stage, long now, int left, int top, boolean expanded) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(left, top);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            g.setFont(font);
            g.drawImage(parts.get(expanded ? "paper-expanded" : "paper-compact"), 0, 0, null);
            int scale = expanded ? 2 : 1;
            int minX = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapX).min().orElseThrow();
            int minY = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapY).min().orElseThrow();
            int maxX = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapX).max().orElseThrow();
            int maxY = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapY).max().orElseThrow();
            int originX = (expanded ? 48 : 14) + (4 - maxX + minX) * 23 * scale / 2;
            int originY = (expanded ? 43 : 30) + (4 - maxY + minY) * 18 * scale / 2;
            for (var room : dungeon.rooms()) {
                for (String target : room.exits().values()) {
                    if (room.id().compareTo(target) >= 0) { continue; }
                    var next = dungeon.room(target);
                    if (next.mapX() != room.mapX()) {
                        part(g, "link-horizontal", originX + ((Math.min(room.mapX(), next.mapX()) - minX) * 23 + 17) * scale,
                                originY + ((room.mapY() - minY) * 18 + 6) * scale, scale);
                    } else {
                        part(g, "link-vertical", originX + ((room.mapX() - minX) * 23 + 8) * scale,
                                originY + ((Math.min(room.mapY(), next.mapY()) - minY) * 18 + 13) * scale, scale);
                    }
                }
            }
            for (var room : dungeon.rooms()) {
                int x = originX + (room.mapX() - minX) * 23 * scale;
                int y = originY + (room.mapY() - minY) * 18 * scale;
                String state = room.id().equals(dungeon.currentRoomId()) ? "current-" + currentFrame(now)
                        : room.cleared() ? "cleared" : room.visited() ? "visited" : "unvisited";
                part(g, "room-" + state, x, y, scale);
                String marker = !room.visited() ? "unknown" : switch (room.kind()) {
                    case START -> "entrance"; case NORMAL -> "normal"; case GOLD -> "gold"; case SHOP -> "shop"; case BOSS -> "boss";
                };
                part(g, "marker-" + marker, x + 5 * scale, y + 4 * scale, scale);
            }
            g.setColor(TEXT);
            g.drawString(expanded ? "탐험 지도" : "지하 " + stage + "층", 14, expanded ? 23 : 19);
            if (expanded) {
                g.setColor(MUTED);
                String floor = "지하 " + stage + "층";
                g.drawString(floor, 305 - g.getFontMetrics().stringWidth(floor), 23);
                String hint = "Tab  기본 지도 · M  숨기기";
                g.drawString(hint, (EXPANDED_WIDTH - g.getFontMetrics().stringWidth(hint)) / 2, 237);
                String[] markers = {"entrance", "gold", "shop", "boss"};
                String[] labels = {"입구", "황금방", "상점", "보스"};
                for (int i = 0; i < markers.length; i++) {
                    int x = 21 + i * 74;
                    part(g, "marker-" + markers[i], x, 244, 1);
                    g.setColor(TEXT); g.drawString(labels[i], x + 13, 253);
                }
            }
        } finally { g.dispose(); }
    }

    // 지도에서 지정한 스프라이트를 배율에 맞춰 그린다.
    private void part(Graphics2D g, String id, int x, int y, int scale) {
        BufferedImage image = parts.get(id);
        g.drawImage(image, x, y, image.getWidth() * scale, image.getHeight() * scale, null);
    }
}
