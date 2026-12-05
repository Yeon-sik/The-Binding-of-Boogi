import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** 바닥 경계에 문지방을 맞추고 문과 외벽의 본체를 바닥 밖에 그린다. */
final class MvpDoorArt {
    static final int WALL_THICKNESS = 34;
    static final int VIEW_MARGIN = 96;
    enum State { CLOSED, OPENING, OPEN }

    private static final String ROOT = "sprites/pixel-grid-v2/room-doors-v1/parts/";
    private final Map<String, BufferedImage> parts;

    // 문 스프라이트를 읽기 전용 맵에 보관한다.
    private MvpDoorArt(Map<String, BufferedImage> parts) { this.parts = Map.copyOf(parts); }

    // 방 종류, 방향과 열림 상태에 해당하는 문 에셋을 읽는다.
    static MvpDoorArt load(Function<String, BufferedImage> loader) {
        var parts = new HashMap<String, BufferedImage>();
        for (String kind : new String[] {"entrance", "gold", "shop", "boss"}) {
            for (String direction : new String[] {"north", "east", "south", "west"}) {
                for (State state : State.values()) {
                    String id = kind + "-" + direction + "-" + state.name().toLowerCase(Locale.ROOT);
                    BufferedImage image = loader.apply(ROOT + id + ".png");
                    if (image == null || image.getWidth() != 96 || image.getHeight() != 96) { return null; }
                    parts.put(id, image);
                }
            }
        }
        for (String id : new String[] {"wall-face-north", "wall-face-east", "wall-face-south", "wall-face-west",
                "wall-corner-northwest", "wall-corner-northeast", "wall-corner-southeast", "wall-corner-southwest"}) {
            BufferedImage image = loader.apply(ROOT + id + ".png");
            if (image == null) { return null; }
            parts.put(id, image);
        }
        return new MvpDoorArt(parts);
    }

    // 현재 방과 연결된 방의 종류로 문 스타일을 정한다.
    static DungeonLayout.Kind kind(MvpDungeonView.Room current, MvpDungeonView.Room target) {
        return current.kind() == DungeonLayout.Kind.NORMAL || current.kind() == DungeonLayout.Kind.START
                ? target.kind() : current.kind();
    }

    // 방 종류, 방향, 열림 상태에 맞는 문 이미지를 구한다.
    BufferedImage frame(DungeonLayout.Kind kind, MvpDungeonMap.Direction direction, State state) {
        String prefix = switch (kind) {
            case START, NORMAL -> "entrance";
            case GOLD -> "gold";
            case SHOP -> "shop";
            case BOSS -> "boss";
        };
        String facing = switch (direction) { case UP -> "north"; case RIGHT -> "east"; case DOWN -> "south"; case LEFT -> "west"; };
        return parts.get(prefix + "-" + facing + "-" + state.name().toLowerCase(Locale.ROOT));
    }

    // 방 크기에서 방향별 문 스프라이트의 시작 좌표를 계산한다.
    static Point origin(MvpRoomGrid.Size room, MvpDungeonMap.Direction direction) {
        return switch (direction) {
            case UP -> new Point(room.centerX() - 48, -91);
            case RIGHT -> new Point(room.width() - 1 - 4, room.centerY() - 48);
            case DOWN -> new Point(room.centerX() - 47, room.height() - 1 - 4);
            case LEFT -> new Point(-91, room.centerY() - 47);
        };
    }

    // 문이 열린 뒤 경과 시간에 맞는 애니메이션 상태를 반환한다.
    static State openingFrame(long elapsedNanos) {
        if (elapsedNanos < 180_000_000L) { return State.CLOSED; }
        return elapsedNanos < 290_000_000L ? State.OPENING : State.OPEN;
    }

    // 현재 상태의 문 스프라이트를 방 가장자리에 그린다.
    void paintDoor(Graphics2D g, MvpRoomGrid.Size room, DungeonLayout.Kind kind,
            MvpDungeonMap.Direction direction, State state) {
        Point at = origin(room, direction);
        g.drawImage(frame(kind, direction, state), at.x, at.y, null);
    }

    // 방의 네 가장자리에 타일과 벽면을 그린다.
    void paintWalls(Graphics2D g, MvpRoomGrid.Size room) {
        int tile = MvpRoomGrid.TILE_SIZE;
        int thickness = WALL_THICKNESS;
        for (int x = 0; x < room.width(); x += tile) {
            int span = Math.min(tile, room.width() - x);
            g.drawImage(parts.get("wall-face-north"), x, -thickness, x + span, 0, 0, 0, span, thickness, null);
            g.drawImage(parts.get("wall-face-south"), x, room.height(), x + span, room.height() + thickness,
                    0, 0, span, thickness, null);
        }
        for (int y = 0; y < room.height(); y += tile) {
            int span = Math.min(tile, room.height() - y);
            g.drawImage(parts.get("wall-face-west"), -thickness, y, 0, y + span, 0, 0, thickness, span, null);
            g.drawImage(parts.get("wall-face-east"), room.width(), y, room.width() + thickness, y + span,
                    0, 0, thickness, span, null);
        }
        g.drawImage(parts.get("wall-corner-northwest"), -thickness, -thickness, null);
        g.drawImage(parts.get("wall-corner-northeast"), room.width(), -thickness, null);
        g.drawImage(parts.get("wall-corner-southeast"), room.width(), room.height(), null);
        g.drawImage(parts.get("wall-corner-southwest"), -thickness, room.height(), null);
    }
}
