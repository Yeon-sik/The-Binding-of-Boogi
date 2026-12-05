import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 던전 타일 원점에 맞춰 바닥과 외벽을 미리 합성한다. */
final class MvpRoomArt {
    static final int BORDER = 10;
    private static final int NORTH_FACE_HEIGHT = 24;
    private static final int ATLAS_COLUMNS = 6;
    private static final int BASE_ATLAS_ROWS = 2;
    private static final int VARIANT_ATLAS_ROWS = 3;
    private static final int VERTICAL_ATLAS_ROWS = 6;
    private static final int CONNECTED_ATLAS_ROWS = 18;
    private static final int BLOCK_VARIANTS = 4;
    // The atlas connection bits are above, below, left and right.
    private static final int[][] NEIGHBORS = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
    private static final int[] FLOOR_VARIANTS = {0, 0, 0, 1, 1, 1, 2, 2, 3, 3, 4, 5};
    private static final Color BLOCK_SHADOW = new Color(19, 15, 22, 105);

    private final BufferedImage sheet;
    private final Map<MvpRoomTemplate, BufferedImage> backgrounds = new EnumMap<>(MvpRoomTemplate.class);
    private final Map<MvpRoomTemplate, BufferedImage> floors = new EnumMap<>(MvpRoomTemplate.class);
    private final BufferedImage[][] blockTiles;

    // 타일 시트의 크기를 검사하고 방 그리기에 사용할 이미지를 준비한다.
    static MvpRoomArt fromSheet(BufferedImage sheet) {
        int tile = MvpRoomGrid.TILE_SIZE;
        if (sheet == null || sheet.getWidth() != tile * ATLAS_COLUMNS) { return null; }
        int height = sheet.getHeight();
        if (height != tile * BASE_ATLAS_ROWS && height != tile * VARIANT_ATLAS_ROWS
                && height != tile * VERTICAL_ATLAS_ROWS && height != tile * CONNECTED_ATLAS_ROWS) {
            return null;
        }
        return new MvpRoomArt(sheet);
    }

    // 타일 시트에서 바닥과 벽의 변형 이미지를 준비한다.
    private MvpRoomArt(BufferedImage sheet) {
        this.sheet = sheet;
        int tile = MvpRoomGrid.TILE_SIZE;
        int styles = sheet.getHeight() >= tile * VARIANT_ATLAS_ROWS ? BLOCK_VARIANTS : 1;
        int connections = switch (sheet.getHeight() / tile) {
            case CONNECTED_ATLAS_ROWS -> 16;
            case VERTICAL_ATLAS_ROWS -> 4;
            default -> 1;
        };
        blockTiles = new BufferedImage[connections][styles];
        blockTiles[0][0] = sheet.getSubimage(0, tile, tile, tile);
        for (int index = 1; index < styles; index++) {
            blockTiles[0][index] = sheet.getSubimage((index - 1) * tile, BASE_ATLAS_ROWS * tile, tile, tile);
        }
        for (int joined = 1; joined < connections; joined++) {
            int row = VARIANT_ATLAS_ROWS + joined - 1;
            for (int index = 0; index < styles; index++) {
                blockTiles[joined][index] = sheet.getSubimage(index * tile, row * tile, tile, tile);
            }
        }
    }

    // 방 템플릿에 맞는 바닥과 벽을 배경 이미지로 만든다.
    private BufferedImage background(MvpRoomTemplate template) {
        int tile = MvpRoomGrid.TILE_SIZE;
        var room = MvpRoomGrid.DUNGEON;
        var background = new BufferedImage(room.width(), room.height() + NORTH_FACE_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = background.createGraphics();
        try {
            g.translate(0, NORTH_FACE_HEIGHT);
            paintTiles(g, sheet, tile, template.blueprint());
            paintWallShadow(g, room.width(), room.height(), 11, 45);
            paintWallShadow(g, room.width(), room.height(), 5, 53);
            paintWalls(g, sheet, tile, room.width(), room.height());
        } finally { g.dispose(); }
        return background;
    }

    // 방 템플릿의 배경 이미지를 재사용해 그린다.
    void paintBackground(Graphics2D g, MvpRoomTemplate template) {
        g.drawImage(backgrounds.computeIfAbsent(template, this::background), 0, -NORTH_FACE_HEIGHT, null);
    }

    // 방 바닥의 타일 배치를 그린다.
    void paintFloor(Graphics2D g, MvpRoomTemplate template) {
        BufferedImage floor = floors.computeIfAbsent(template, key -> {
            var room = MvpRoomGrid.DUNGEON;
            var image = new BufferedImage(room.width(), room.height(), BufferedImage.TYPE_INT_RGB);
            Graphics2D target = image.createGraphics();
            try {
                paintTiles(target, sheet, MvpRoomGrid.TILE_SIZE, key.blueprint());
                paintWallShadow(target, room.width(), room.height(), 11, 45);
                paintWallShadow(target, room.width(), room.height(), 5, 53);
            } finally { target.dispose(); }
            return image;
        });
        g.drawImage(floor, 0, 0, null);
    }

    // 방 장애물의 그림자와 블록을 그린다.
    void paintBlocks(Graphics2D g, List<MvpRoomTemplate.Block> blocks) {
        g.setColor(BLOCK_SHADOW);
        for (var block : blocks) {
            g.fillRect(block.x() + 3, block.y() + 4, block.width(), block.height());
        }
        int tile = MvpRoomGrid.TILE_SIZE;
        int sides = switch (blockTiles.length) {
            case 16 -> NEIGHBORS.length;
            case 4 -> 2;
            default -> 0;
        };
        boolean[] visited = new boolean[blocks.size()];
        int[] joins = new int[blocks.size()];
        for (int index = 0; index < blocks.size(); index++) {
            if (visited[index]) { continue; }
            List<Integer> group = new ArrayList<>();
            group.add(index);
            visited[index] = true;
            int left = blocks.get(index).x();
            for (int next = 0; next < group.size(); next++) {
                int member = group.get(next);
                var block = blocks.get(member);
                left = Math.min(left, block.x());
                for (int direction = 0; direction < sides; direction++) {
                    int[] offset = NEIGHBORS[direction];
                    int neighbor = blockAt(blocks, block.x() + offset[0] * tile, block.y() + offset[1] * tile);
                    if (neighbor < 0) { continue; }
                    joins[member] |= 1 << direction;
                    if (visited[neighbor]) { continue; }
                    visited[neighbor] = true;
                    group.add(neighbor);
                }
            }
            // Use one stone style for the full connected shape, including bends.
            int style = group.size() == 1 ? index : left / tile;
            for (int member : group) {
                var block = blocks.get(member);
                BufferedImage[] variants = blockTiles[joins[member]];
                g.drawImage(variants[style % variants.length], block.x(), block.y(),
                        block.width(), block.height(), null);
            }
        }
    }

    // 낮은 철제 울타리는 몸체를 막고 탄환은 통과한다. 격자 칸의 아래쪽을 따라 난간을 그린다.
    static void paintFences(Graphics2D graphics, List<MvpRoomTemplate.Block> fences) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_OFF);
            for (var fence : fences) {
                int x = fence.x(), y = fence.y();
                g.setColor(new Color(16, 15, 24, 125)); g.fillRect(x+3, y+32, 38, 8);
                g.setColor(new Color(35, 32, 45, 60)); g.fillRect(x+1, y+8, 40, 29);
                g.setColor(new Color(100, 89, 103)); g.fillRect(x+2, y+9, 38, 3); g.fillRect(x+2, y+31, 38, 4);
                for (int bar = 5; bar <= 35; bar += 10) {
                    g.setColor(new Color(128, 112, 123)); g.fillRect(x+bar, y+10, 3, 24);
                    g.setColor(new Color(66, 57, 75)); g.fillRect(x+bar+3, y+10, 2, 24);
                }
                g.setColor(new Color(174, 143, 133)); g.fillRect(x+1, y+8, 3, 29); g.fillRect(x+38, y+8, 3, 29);
                g.setColor(new Color(72, 61, 77)); g.fillRect(x+1, y+35, 40, 3);
            }
        } finally { g.dispose(); }
    }

    // 지정한 타일 위치에 해당하는 장애물의 인덱스를 찾는다.
    private static int blockAt(List<MvpRoomTemplate.Block> blocks, int x, int y) {
        for (int index = 0; index < blocks.size(); index++) {
            var block = blocks.get(index);
            if (block.x() == x && block.y() == y) { return index; }
        }
        return -1;
    }

    // 북쪽 벽 문이 놓일 입구 부분을 그린다.
    void paintNorthDoorway(Graphics2D g, int x, int width) {
        int top = -NORTH_FACE_HEIGHT;
        g.setColor(new Color(28, 23, 31));
        g.fillRect(x, top, width, NORTH_FACE_HEIGHT);
        // Stone jambs frame the opening above the gate, entirely outside the floor grid.
        g.setColor(new Color(89, 77, 83));
        g.fillRect(x, top, width, 4);
        g.fillRect(x, top + 4, 5, NORTH_FACE_HEIGHT - 4);
        g.fillRect(x + width - 5, top + 4, 5, NORTH_FACE_HEIGHT - 4);
        g.setColor(new Color(109, 97, 100));
        g.fillRect(x + 1, top + 1, width - 2, 1);
        g.fillRect(x + 1, top + 4, 1, NORTH_FACE_HEIGHT - 4);
        g.setColor(new Color(53, 43, 52));
        g.fillRect(x + 5, -3, width - 10, 3);
    }

    // 청사진의 타일 번호에 맞춰 방 전체의 바닥을 채운다.
    private static void paintTiles(Graphics2D g, BufferedImage sheet, int tile, MvpRoomBlueprint blueprint) {
        BufferedImage[] floor = new BufferedImage[ATLAS_COLUMNS];
        for (int i = 0; i < floor.length; i++) {
            floor[i] = sheet.getSubimage(i * tile, 0, tile, tile);
        }
        Random variation = new Random(42);
        for (int row = 0; row < MvpRoomGrid.ROWS; row++) {
            for (int column = 0; column < MvpRoomGrid.COLUMNS; column++) {
                int automatic = FLOOR_VARIANTS[variation.nextInt(FLOOR_VARIANTS.length)];
                int specified = blueprint.floorAt(column, row);
                int index = specified < 0 ? automatic : specified;
                g.drawImage(floor[index], column * tile, row * tile, null);
            }
        }
    }

    // 방 벽 안쪽에 지정한 깊이와 투명도로 그림자를 그린다.
    private static void paintWallShadow(Graphics2D g, int width, int height, int depth, int alpha) {
        g.setColor(new Color(19, 15, 22, alpha));
        int innerWidth = width - 2 * BORDER;
        int innerHeight = height - 2 * BORDER;
        g.fillRect(BORDER, BORDER, innerWidth, depth);
        g.fillRect(BORDER, height - BORDER - depth, innerWidth, depth);
        g.fillRect(BORDER, BORDER + depth, depth, innerHeight - 2 * depth);
        g.fillRect(width - BORDER - depth, BORDER + depth, depth, innerHeight - 2 * depth);
    }

    // 벽 타일을 배치해 방의 테두리를 그린다.
    private static void paintWalls(Graphics2D g, BufferedImage sheet, int tile, int width, int height) {
        BufferedImage north = sheet.getSubimage(tile, tile, tile, BORDER);
        BufferedImage northFace = sheet.getSubimage(tile, tile + BORDER, tile, NORTH_FACE_HEIGHT);
        BufferedImage east = sheet.getSubimage(2 * tile, tile, BORDER, tile);
        BufferedImage south = sheet.getSubimage(3 * tile, tile, tile, BORDER);
        BufferedImage west = sheet.getSubimage(4 * tile, tile, BORDER, tile);
        for (int x = 0; x < width; x += tile) {
            g.drawImage(northFace, x, -NORTH_FACE_HEIGHT, null);
            g.drawImage(north, x, 0, null);
            g.drawImage(south, x, height - BORDER, null);
        }
        for (int y = 0; y < height; y += tile) {
            g.drawImage(west, 0, y, null);
            g.drawImage(east, width - BORDER, y, null);
        }
        for (int row = 0; row < 2; row++) {
            for (int column = 0; column < 2; column++) {
                BufferedImage corner = sheet.getSubimage(5 * tile + column * BORDER, tile + row * BORDER, BORDER, BORDER);
                g.drawImage(corner, column * (width - BORDER), row * (height - BORDER), null);
            }
        }
    }
}
