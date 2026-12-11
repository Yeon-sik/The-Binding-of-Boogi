import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Function;

/** 투명한 4×2 효과 시트를 종류별 논리 크기로 캐시한다. 원본 PNG는 그대로 보관한다. */
final class MvpPaperArt {
    static final String ROOT = "sprites/pixel-grid-v2/paper-effects-v1/";
    static final String STATUS_ROOT = "sprites/pixel-grid-v2/status-effects-v1/";
    static final String ENEMY_ROOT = "sprites/pixel-grid-v2/enemy-projectile-effects-v1/";
    private final EnumMap<MvpPaperEffects.Kind, BufferedImage[]> frames = new EnumMap<>(MvpPaperEffects.Kind.class);

    MvpPaperArt(Function<String, BufferedImage> load) {
        for (var kind : MvpPaperEffects.Kind.values()) {
            String root = kind.enemyProjectile() ? ENEMY_ROOT
                    : kind.followsPlayer() && kind != MvpPaperEffects.Kind.PLAYER_HIT ? STATUS_ROOT : ROOT;
            BufferedImage sheet = load.apply(root + kind.asset + "-sheet.png");
            if (sheet == null || sheet.getWidth() < 4 || sheet.getHeight() < 2) { continue; }
            BufferedImage[] animation = new BufferedImage[MvpPaperEffects.FRAME_COUNT];
            boolean fullCell = kind == MvpPaperEffects.Kind.ENEMY_DEATH || kind.followsPlayer() || kind.enemyProjectile();
            int radius = fullCell ? 0 : contentRadius(sheet);
            for (int i = 0; i < animation.length; i++) {
                int frameSize = kind.frameSize;
                BufferedImage image = new BufferedImage(frameSize, frameSize, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = image.createGraphics();
                try {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    int left = (int) Math.round(i % 4 * sheet.getWidth() / 4.0);
                    int right = (int) Math.round((i % 4 + 1) * sheet.getWidth() / 4.0);
                    int top = (int) Math.round(i / 4 * sheet.getHeight() / 2.0);
                    int bottom = (int) Math.round((i / 4 + 1) * sheet.getHeight() / 2.0);
                    int cell = Math.min(right - left, bottom - top);
                    // 사망·캐릭터 효과는 몸과 발밑의 기준점 및 투명 여백을 유지한다.
                    if (!fullCell) { cell = Math.min(2 * radius, cell); }
                    int x = left + (right - left - cell) / 2;
                    int y = top + (bottom - top - cell) / 2;
                    g.drawImage(sheet, 0, 0, frameSize, frameSize, x, y, x + cell, y + cell, null);
                } finally { g.dispose(); }
                // 생성 원본은 유지하고 표시 캐시에서만 거의 투명한 가장자리 노이즈를 없앤다.
                if (kind.followsPlayer() || kind.enemyProjectile()) {
                    for (int y = 0; y < frameSize; y++) { for (int x = 0; x < frameSize; x++) {
                        if ((image.getRGB(x, y) >>> 24) <= 8) { image.setRGB(x, y, 0); }
                    } }
                }
                animation[i] = image;
            }
            frames.put(kind, animation);
        }
    }

    // 모든 프레임에 같은 중심과 배율을 써서 낙하·파편 이동을 유지하고 빈 여백만 덜어낸다.
    private static int contentRadius(BufferedImage sheet) {
        double radius = 1;
        for (int frame = 0; frame < MvpPaperEffects.FRAME_COUNT; frame++) {
            int left = (int) Math.round(frame % 4 * sheet.getWidth() / 4.0);
            int right = (int) Math.round((frame % 4 + 1) * sheet.getWidth() / 4.0);
            int top = (int) Math.round(frame / 4 * sheet.getHeight() / 2.0);
            int bottom = (int) Math.round((frame / 4 + 1) * sheet.getHeight() / 2.0);
            double cx = (left + right) / 2.0, cy = (top + bottom) / 2.0;
            for (int y = top; y < bottom; y++) { for (int x = left; x < right; x++) {
                if ((sheet.getRGB(x, y) >>> 24) >= 128) {
                    radius = Math.max(radius, Math.max(Math.abs(x - cx), Math.abs(y - cy)));
                }
            } }
        }
        return (int) Math.ceil(radius) + 4;
    }

    BufferedImage frame(MvpPaperEffects.Kind kind, long age) {
        BufferedImage[] animation = frames.get(kind);
        if (animation == null || age < 0 || age >= kind.duration()) { return null; }
        return animation[Math.min(animation.length - 1, (int) (age / kind.frameNanos))];
    }

    void paint(Graphics2D graphics, List<MvpPaperEffects.Mark> marks, long now, boolean behindActors) {
        paint(graphics, marks, now, behindActors, List.of());
    }

    void paint(Graphics2D graphics, List<MvpPaperEffects.Mark> marks, long now, boolean behindActors,
            List<GameSnapshot.Player> players) {
        for (var mark : marks) {
            long age = now - mark.startedAt();
            if (mark.kind().behindActors(age) != behindActors) { continue; }
            BufferedImage image = frame(mark.kind(), age);
            if (image == null) { continue; }
            double x = mark.x(), y = mark.y();
            if (mark.playerId() != null) {
                var owner = players.stream().filter(player -> player.playerId().equals(mark.playerId())
                                && (player.hp() > 0 || mark.kind() == MvpPaperEffects.Kind.PLAYER_HIT))
                        .findFirst().orElse(null);
                if (owner == null) { continue; }
                x += owner.x() + MvpGameRules.PLAYER_SIZE / 2.0;
                y += owner.y() + MvpGameRules.PLAYER_SIZE;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                if (mark.kind() == MvpPaperEffects.Kind.ENEMY_DEATH) {
                    float fade = (float) Math.clamp((double) (mark.kind().duration() - age) / 500_000_000L, 0, 1);
                    g.setComposite(AlphaComposite.SrcOver.derive(fade));
                }
                g.translate(x, y);
                if (mark.kind().directional()) { g.rotate(mark.angle()); }
                int size = mark.kind().size;
                g.drawImage(image, -size / 2, -size / 2, size, size, null);
            } finally { g.dispose(); }
        }
    }
}
