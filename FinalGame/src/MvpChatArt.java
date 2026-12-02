import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** 글자와 입력기는 분리하고, 승인된 채팅 도트 부품만 원본 픽셀로 그린다. */
final class MvpChatArt {
    private static final String ROOT = "ui/concepts/ingame-chat-v1/parts/";
    private final Map<String, BufferedImage> parts = new HashMap<>();

    MvpChatArt(Function<String, BufferedImage> loader) {
        for (String id : new String[] {"panel-open", "panel-passive", "header-label", "input-idle", "input-focused",
                "scroll-track", "scroll-thumb", "chat-drawing-0", "chat-drawing-1", "chat-drawing-2"}) {
            parts.put(id, loader.apply(ROOT + id + ".png"));
        }
        for (String control : new String[] {"toggle", "collapse", "send"}) {
            for (String state : new String[] {"idle", "hover", "pressed", "disabled"}) {
                String id = control + "-" + state;
                parts.put(id, loader.apply(ROOT + id + ".png"));
            }
        }
    }

    static int frame(long now) {
        long millis = Math.floorMod(now / 1_000_000L, 840);
        return millis < 360 ? 0 : millis < 480 ? 1 : 2;
    }

    void paint(Graphics2D g, String id, int x, int y) {
        BufferedImage image = parts.get(id);
        if (image != null) { g.drawImage(image, x, y, null); }
    }

    boolean available() { return parts.values().stream().allMatch(java.util.Objects::nonNull); }
}
