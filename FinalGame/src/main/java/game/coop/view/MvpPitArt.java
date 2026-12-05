import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** pit-tiles.json의 47개 연결 모양을 원본 42px 크기로 이어 그린다. */
final class MvpPitArt {
    // 시트의 왼쪽 위부터 행 순서다. 대각선은 인접한 두 직선 방향이 있을 때만 연결한다.
    private static final int[] MASKS = {0,1,2,19,4,5,38,55,8,137,10,155,76,205,110,255,
        3,6,7,23,39,9,11,27,139,12,13,77,141,14,46,78,15,31,47,63,79,95,111,127,143,159,175,191,207,223,239};
    private final BufferedImage[] tiles = new BufferedImage[256];
    private final Map<MvpRoomTemplate, BufferedImage> layers = new EnumMap<>(MvpRoomTemplate.class);

    MvpPitArt(BufferedImage sheet) {
        int size = MvpRoomGrid.TILE_SIZE;
        if (sheet == null || sheet.getWidth() != 8*size || sheet.getHeight() != 6*size) { return; }
        for (int index = 0; index < MASKS.length; index++) {
            tiles[MASKS[index]] = sheet.getSubimage(index%8*size, index/8*size, size, size);
        }
    }

    // 각 방의 구멍 레이어는 한 번 만들고 재방문해도 재사용한다.
    void paint(Graphics2D graphics, MvpRoomTemplate template) {
        if (template.blueprint().pits().isEmpty()) { return; }
        graphics.drawImage(layers.computeIfAbsent(template, key -> layer(key.blueprint().pits())), 0, 0, null);
    }

    BufferedImage frame(Set<MvpRoomGrid.Tile> pits, MvpRoomGrid.Tile center) {
        int col = center.column(), row = center.row();
        boolean north = has(pits,col,row-1), east = has(pits,col+1,row), south = has(pits,col,row+1), west = has(pits,col-1,row);
        int mask = (north?1:0) | (east?2:0) | (south?4:0) | (west?8:0);
        if (north && east && has(pits,col+1,row-1)) { mask |= 16; }
        if (south && east && has(pits,col+1,row+1)) { mask |= 32; }
        if (south && west && has(pits,col-1,row+1)) { mask |= 64; }
        if (north && west && has(pits,col-1,row-1)) { mask |= 128; }
        return tiles[mask];
    }

    private BufferedImage layer(List<MvpRoomGrid.Tile> positions) {
        var room = MvpRoomGrid.DUNGEON;
        var image = new BufferedImage(room.width(), room.height(), BufferedImage.TYPE_INT_ARGB);
        var pits = Set.copyOf(positions);
        Graphics2D g = image.createGraphics();
        try {
            for (var tile : positions) {
                var frame = frame(pits, tile);
                if (frame != null) { g.drawImage(frame, tile.x(), tile.y(), null); }
                else {
                    g.setColor(new Color(17,15,24)); g.fillRect(tile.x(),tile.y(),42,42);
                    g.setColor(new Color(69,55,66)); g.drawRect(tile.x(),tile.y(),41,41);
                }
            }
        } finally { g.dispose(); }
        return image;
    }

    private static boolean has(Set<MvpRoomGrid.Tile> tiles, int column, int row) {
        return column >= 0 && column < MvpRoomGrid.COLUMNS && row >= 0 && row < MvpRoomGrid.ROWS
                && tiles.contains(new MvpRoomGrid.Tile(column,row));
    }
}
