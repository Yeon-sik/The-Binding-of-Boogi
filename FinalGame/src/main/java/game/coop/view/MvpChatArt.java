import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** 글자와 입력기는 분리하고, 승인된 채팅 도트 부품만 원본 픽셀로 그린다. */
final class MvpChatArt {
    private static final String ROOT = "ui/concepts/ingame-chat-v1/parts/";
    private final Map<String, BufferedImage> parts = new HashMap<>();

    // 팀 대화 패널과 말풍선의 에셋을 불러온다.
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

    // 경과 시간에 맞는 채팅 애니메이션 프레임을 고른다.
    static int frame(long now) {
        long millis = Math.floorMod(now / 1_000_000L, 840);
        return millis < 360 ? 0 : millis < 480 ? 1 : 2;
    }

    // ID에 해당하는 채팅 화면 조각을 그린다.
    void paint(Graphics2D g, String id, int x, int y) {
        BufferedImage image = parts.get(id);
        if (image != null) { g.drawImage(image, x, y, null); }
    }

    // 필요한 채팅 에셋이 모두 로드됐는지 확인한다.
    boolean available() { return parts.values().stream().allMatch(java.util.Objects::nonNull); }

    // 닫힌 입력창 대신 표시하는 채팅 미리보기 바탕을 그린다.
    void paintPassive(Graphics2D g, int y, int height) {
        var image = parts.get("panel-passive");
        if (image == null) { return; }
        int w = image.getWidth(), h = image.getHeight(), edge = 10;
        g.drawImage(image, 0, y, w, y + edge, 0, 0, w, edge, null);
        g.drawImage(image, 0, y + edge, w, y + height - edge, 0, edge, w, h - edge, null);
        g.drawImage(image, 0, y + height - edge, w, y + height, 0, h - edge, w, h, null);
    }
}
