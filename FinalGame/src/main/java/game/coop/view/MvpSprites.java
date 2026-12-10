import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** 소스 또는 패키지에 포함된 게임 에셋을 읽는다. */
final class MvpSprites {
    record BossFrame(BufferedImage image, int footY) { }

    // Native boss sprite sheets share the same 144px canvas and foot anchor.
    private static final int BOSS_FRAME_SIZE = 144;
    private static final int BOSS_FOOT_Y = 132;
    private static final int BOSS_HIT_FRAME_MS = 60;
    private static final int[] BOSS_DEATH_FRAME_END_MS = {90, 200, 310, 420, 510, 630, 770};
    static final long BOSS_DEATH_DURATION_NANOS = BOSS_DEATH_FRAME_END_MS[BOSS_DEATH_FRAME_END_MS.length - 1] * 1_000_000L;

    private final Map<String, BufferedImage> images = new HashMap<>();
    private final Font font;
    private final MvpRoomArt roomArt;
    private final MvpPitArt pitArt;
    private final MvpHudArt hudArt;
    private final MvpChatArt chatArt;
    private final MvpDoorArt doorArt;
    private final MvpMapArt mapArt;
    private final MvpVscodeBossArt vscodeArt;
    private final MvpClaudeBossArt claudeArt;
    private final MvpBoogiSprites playerSprites;
    private final Map<PlayerOutfit.Body, MvpBoogiSprites.IdlePreview> idlePreviews;
    private final Map<PlayerOutfit.Body, MvpBoogiSprites> outfitFrames = new ConcurrentHashMap<>();
    private final Map<PlayerOutfit.Body, CompletableFuture<Void>> preparations = new HashMap<>();
    private final BufferedImage[] crowns = new BufferedImage[4];
    private final BufferedImage[] goldenPaper = new BufferedImage[4];
    private final BossFrame bossIdle;
    private final BossFrame[] bossWalk;
    private final BossFrame[] bossHit;
    private final BossFrame[] bossDeath;
    private final BossFrame[] defeatSparks;

    // 게임 화면에 쓸 스프라이트 시트와 글꼴을 불러온다.
    MvpSprites() {
        Path assets = assetRoot();
        String monsters = "sprites/pixel-grid-v2/friends-monsters-v1/";
        for (var item : MvpItemCatalog.Item.values()) { load("item-" + item.id, assets, item.assetPath()); }
        MvpBoogiSprites composed;
        try { composed = new MvpBoogiSprites(); }
        catch (IOException ignored) { composed = null; }
        playerSprites = composed;
        Map<PlayerOutfit.Body, MvpBoogiSprites.IdlePreview> previews = Map.of();
        if (playerSprites != null) {
            try { previews = playerSprites.idlePreviews(); }
            catch (IOException e) { logCostumeError(e); }
        }
        idlePreviews = previews;
        if (playerSprites != null) {
            for (int i = 0; i < goldenPaper.length; i++) {
                BufferedImage original = paper(i * 80_000_000L);
                BufferedImage coloured = new BufferedImage(original.getWidth(), original.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < original.getHeight(); y++) {
                    for (int x = 0; x < original.getWidth(); x++) {
                        int pixel = original.getRGB(x, y);
                        coloured.setRGB(x, y, switch (pixel) {
                            case 0xffffedd8 -> 0xffffb14b;
                            case 0xff8b8996 -> 0xffcf7430;
                            case 0xff545265, 0xff404d76 -> 0xff884521;
                            default -> pixel;
                        });
                    }
                }
                goldenPaper[i] = coloured;
            }
        }
        try {
            BufferedImage sheet = MvpBoogiSprites.read("costumes/crown.png", 60, 9);
            for (int d = 0; d < crowns.length; d++) { crowns[d] = sheet.getSubimage(d * 15, 0, 15, 9); }
        } catch (IOException e) { logCostumeError(e); }
        String spit = monsters + "hansung-nyang-spit-v1/";
        load("cat-spit-front", assets, spit + "spit-front.png");
        load("cat-spit-up", assets, spit + "spit-up.png");
        for (String direction : new String[] {"down", "left", "right", "up"}) {
            String assetDirection = direction.equals("down") ? "front" : direction;
            String nyangIdle = direction.equals("down") ? "01-hansung-nyang.png"
                    : "hansung-nyang-walk-v1/idle-" + assetDirection + ".png";
            load("cat-idle-" + direction, assets, monsters + nyangIdle);
            for (int i = 0; i < 4; i++) {
                load("cat-" + direction + i, assets, monsters + "hansung-nyang-walk-v1/"
                        + assetDirection + "-" + i + ".png");
                load("cat-attack-" + direction + i, assets, spit + assetDirection + "-" + i + ".png");
                load("chicken-" + direction + i, assets, monsters + "white-chicken-walk-v2/"
                        + assetDirection + "-" + i + ".png");
                load("sangchi-" + direction + i, assets, monsters + "sangchi-run-v5/run-"
                        + assetDirection + "-" + i + ".png");
            }
        }
        String boss = "sprites/pixel-grid-v2/bosses/vscode-v1/";
        BufferedImage idle = loadImage(assets, boss + "idle-front-128.png");
        bossIdle = idle == null ? null : new BossFrame(idle, 124);
        bossWalk = bossFrames(loadImage(assets, boss + "walk/walk-front-sheet.png"), 4, 4);
        bossHit = bossFrames(loadImage(assets, boss + "hit/hit-front-sheet.png"), 3, 1);
        bossDeath = bossFrames(loadImage(assets, boss + "death/death-front-sheet.png"), BOSS_DEATH_FRAME_END_MS.length, 1);
        load("combat-impact", assets, boss + "slam/slam-impact.png");
        load("combat-muzzle", assets, boss + "sweep/sweep-flash.png");
        defeatSparks = bossFrames(loadImage(assets, boss + "death/death-sparks-sheet.png"), BOSS_DEATH_FRAME_END_MS.length, 1);
        BossFrame[] sparks = defeatSparks;
        if (sparks.length == bossDeath.length) {
            for (int i = 0; i < bossDeath.length; i++) {
                BufferedImage combined = new BufferedImage(BOSS_FRAME_SIZE, BOSS_FRAME_SIZE, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = combined.createGraphics();
                try {
                    g.drawImage(bossDeath[i].image(), 0, 0, null);
                    g.drawImage(sparks[i].image(), 0, 0, null);
                } finally { g.dispose(); }
                bossDeath[i] = new BossFrame(combined, BOSS_FOOT_Y);
            }
        }
        roomArt = MvpRoomArt.fromSheet(loadImage(assets, "sprites/pixel-grid-v2/dungeon-room-v1/room-tiles.png"));
        pitArt = new MvpPitArt(loadImage(assets, "sprites/pixel-grid-v2/dungeon-room-v1/pit-tiles.png"));
        hudArt = new MvpHudArt(loadImage(assets, "ui/concepts/game-hud-v1/hud-sheet.png"));
        chatArt = new MvpChatArt(path -> loadImage(assets, path));
        font = loadFont(assets);
        doorArt = MvpDoorArt.load(path -> loadImage(assets, path));
        mapArt = MvpMapArt.load(path -> loadImage(assets, path), font.deriveFont(11f));
        vscodeArt = MvpVscodeBossArt.load(path -> loadImage(assets, path));
        claudeArt = MvpClaudeBossArt.load(path -> loadImage(assets, path));
    }

    // 게임 픽셀 글꼴을 지정한 크기로 반환한다.
    Font font(float size) { return font.deriveFont(size); }
    // 던전 방의 바닥과 벽 그림 묶음을 반환한다.
    MvpRoomArt roomArt() { return roomArt; }
    MvpPitArt pitArt() { return pitArt; }
    // 체력과 골드를 그릴 HUD 에셋을 반환한다.
    MvpHudArt hudArt() { return hudArt; }
    // 팀 대화 패널과 말풍선 에셋을 반환한다.
    MvpChatArt chatArt() { return chatArt; }
    // 방 출입문과 벽 그림 묶음을 반환한다.
    MvpDoorArt doorArt() { return doorArt; }
    // 던전 지도를 그릴 에셋을 반환한다.
    MvpMapArt mapArt() { return mapArt; }
    // VS Code 보스 그림과 공격 에셋을 반환한다.
    MvpVscodeBossArt vscodeArt() { return vscodeArt; }
    // 클로드 보스 그림과 공격 에셋을 반환한다.
    MvpClaudeBossArt claudeArt() { return claudeArt; }
    // 기존 보스 효과 에셋을 일반 전투의 짧은 타격·발사 효과에도 사용한다.
    BufferedImage combatImpact() { return images.get("combat-impact"); }
    BufferedImage combatMuzzle() { return images.get("combat-muzzle"); }
    BossFrame defeatSparks(long ageNanos) {
        if (defeatSparks.length == 0 || ageNanos < 0 || ageNanos >= BOSS_DEATH_DURATION_NANOS) { return null; }
        long ageMs = ageNanos / 1_000_000L;
        for (int i = 0; i < defeatSparks.length - 1; i++) {
            if (ageMs < BOSS_DEATH_FRAME_END_MS[i]) { return defeatSparks[i]; }
        }
        return defeatSparks[defeatSparks.length - 1];
    }
    // 아이템 ID에 해당하는 이미지를 반환한다.
    BufferedImage item(String id) { return images.get("item-" + id); }

    // 기본 외형의 부기에서 현재 자세에 맞는 프레임을 반환한다.
    BufferedImage player(MvpPlayerAnimation.Pose pose) {
        return playerSprites == null ? null : playerSprites.frame(pose);
    }

    // 선택한 몸 외형의 자세별 이미지를 백그라운드에서 준비한다.
    synchronized CompletableFuture<Void> prepare(PlayerOutfit outfit) {
        var body = outfit.body();
        if (body.equals(PlayerOutfit.DEFAULT.body())) { return CompletableFuture.completedFuture(null); }
        return preparations.computeIfAbsent(body, style -> CompletableFuture.runAsync(() -> {
            try { outfitFrames.put(style, new MvpBoogiSprites(style)); }
            catch (IOException e) { logCostumeError(e); }
        }));
    }

    // 외형 에셋을 준비하지 못한 오류를 로그에 남긴다.
    private static void logCostumeError(IOException error) {
        System.getLogger(MvpSprites.class.getName()).log(System.Logger.Level.WARNING, "Costume asset unavailable", error);
    }

    // 선택한 외형과 현재 자세에 맞는 부기 프레임을 반환한다.
    BufferedImage player(MvpPlayerAnimation.Pose pose, PlayerOutfit outfit) {
        MvpBoogiSprites prepared = outfitFrames.get(outfit.body());
        return prepared == null ? player(pose) : prepared.frame(pose);
    }

    // 실제 피격 순간에는 준비된 장착 외형의 움찔 프레임을 반환한다.
    MvpFlinchSprites.Frame playerHit(MvpPlayerAnimation.Pose pose, PlayerOutfit outfit, long ageNanos) {
        MvpBoogiSprites prepared = outfitFrames.getOrDefault(outfit.body(), playerSprites);
        return prepared == null ? null : prepared.hitFrame(pose, ageNanos);
    }

    // 외형 미리보기에 쓸 현재 방향의 정지 프레임을 구한다.
    BufferedImage preview(MvpPlayerAnimation.Pose pose, PlayerOutfit outfit) {
        var idle = idlePreviews.get(outfit.body());
        if (idle == null) { return player(pose, outfit); }
        return pose.facing() == MvpPlayerAnimation.Facing.UP ? idle.rear() : idle.front();
    }

    // 지정한 방향에서 보일 왕관 스프라이트를 반환한다.
    BufferedImage crown(MvpPlayerAnimation.Facing facing) { return crowns[facing.ordinal()]; }

    // 기본 외형에서 합성한 플레이어 프레임 수를 반환한다.
    int composedPlayerFrames() {
        return (playerSprites == null ? 0 : playerSprites.composedFrames())
                + outfitFrames.values().stream().mapToInt(MvpBoogiSprites::composedFrames).sum();
    }

    // 발사체 경과 시간에 맞는 일반 종이 뭉치 그림을 반환한다.
    BufferedImage paper(long ageNanos) { return playerSprites == null ? null : playerSprites.projectileFrame(ageNanos); }

    // 황금 상태와 경과 시간에 맞는 종이 뭉치 그림을 반환한다.
    BufferedImage paper(long ageNanos, boolean golden) {
        return golden ? goldenPaper[(int) (Math.max(0, ageNanos) / 80_000_000L % goldenPaper.length)] : paper(ageNanos);
    }

    // 바라보는 방향을 스프라이트 이름에 사용할 소문자로 바꾼다.
    static String facingKey(GameSnapshot.Facing facing) { return facing.name().toLowerCase(Locale.ROOT); }

    // 한성냥의 지정한 방향 대기 프레임을 반환한다.
    BufferedImage nyangIdle(String direction) { return images.get("cat-idle-" + direction); }

    // 한성냥의 방향과 공격 자세에 맞는 그림을 반환한다.
    BufferedImage nyangAttack(GameSnapshot.MonsterAttack pose) {
        return images.get("cat-attack-" + facingKey(pose.facing()) + pose.frame());
    }

    // 한성냥 투사체의 발사 방향에 맞는 침 그림을 반환한다.
    BufferedImage nyangSpit(GameSnapshot.Facing facing) {
        return images.get(facing == GameSnapshot.Facing.UP ? "cat-spit-up" : "cat-spit-front");
    }

    // 종류, 방향과 경과 시간에 맞는 몬스터 그림을 반환한다.
    BufferedImage monster(String appearance, String direction, long ageNanos) {
        long elapsed = Math.max(0, ageNanos);
        int frame;
        if (appearance.equals(MvpNyangAttack.KIND_ID)) {
            frame = nyangWalkFrame(elapsed);
        } else {
            long frameNanos = switch (appearance) { case "chicken" -> 130_000_000L; case "sangchi" -> 80_000_000L; default -> 160_000_000L; };
            frame = (int) (elapsed / frameNanos % 4);
        }
        return images.get(appearance + "-" + direction + frame);
    }

    // 한성냥 걷기 루프의 경과 시간으로 프레임을 고른다.
    private static int nyangWalkFrame(long ageNanos) {
        // 걷기 아틀라스의 프레임 지속 시간은 180·140·180·140ms이다.
        long cycleMs = ageNanos / 1_000_000L % 640;
        if (cycleMs < 180) { return 0; }
        if (cycleMs < 320) { return 1; }
        return cycleMs < 500 ? 2 : 3;
    }

    // VS Code 보스의 이동 여부와 경과 시간에 맞는 모습을 고른다.
    BossFrame boss(boolean moving, long walkAgeNanos) {
        if (!moving || bossWalk.length == 0) { return bossIdle; }
        int frame = (int) (Math.max(0, walkAgeNanos) / 75_000_000L % bossWalk.length);
        return bossWalk[frame];
    }

    // 피격 후 경과 시간에 맞는 VS Code 보스 프레임을 반환한다.
    BossFrame bossHit(long ageNanos) {
        long frame = ageNanos / (BOSS_HIT_FRAME_MS * 1_000_000L);
        return ageNanos >= 0 && frame < bossHit.length ? bossHit[(int) frame] : null;
    }

    // 처치 후 경과 시간에 맞는 VS Code 보스 프레임을 반환한다.
    BossFrame bossDeath(long ageNanos) {
        if (bossDeath.length == 0) { return null; }
        long ageMs = ageNanos / 1_000_000L;
        for (int i = 0; i < bossDeath.length - 1; i++) {
            if (ageMs < BOSS_DEATH_FRAME_END_MS[i]) { return bossDeath[i]; }
        }
        return bossDeath[bossDeath.length - 1];
    }

    // VS Code 보스 스프라이트 시트를 프레임 배열로 자른다.
    private static BossFrame[] bossFrames(BufferedImage sheet, int columns, int rows) {
        int size = BOSS_FRAME_SIZE;
        if (sheet == null || sheet.getWidth() != size * columns || sheet.getHeight() != size * rows) {
            return new BossFrame[0];
        }
        BossFrame[] frames = new BossFrame[columns * rows];
        for (int i = 0; i < frames.length; i++) {
            frames[i] = new BossFrame(sheet.getSubimage(i % columns * size, i / columns * size, size, size), BOSS_FOOT_Y);
        }
        return frames;
    }

    // 현재 전장에 어울리는 기본 몬스터 종류를 구한다.
    static String appearance(MvpDungeonView dungeon) {
        return dungeon == null ? MvpNyangAttack.KIND_ID : MvpDungeonMap.normalMonsterKind(dungeon.currentRoomId());
    }

    // 이미지를 읽어 조회할 키에 연결한다.
    private void load(String key, Path assets, String relativePath) {
        BufferedImage image = loadImage(assets, relativePath);
        if (image != null) { images.put(key, image); }
    }

    // 게임 에셋을 불러올 로컬 기준 폴더를 정한다.
    static Path assetRoot() {
        return Path.of(System.getProperty("mvp.assets",
                Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
    }

    // 로컬 또는 클래스패스의 에셋에서 이미지를 읽는다.
    static BufferedImage loadImage(Path assets, String relativePath) {
        try (InputStream stream = openAsset(assets, relativePath)) {
            return stream == null ? null : ImageIO.read(stream);
        } catch (IOException ignored) { return null; }
    }

    // 게임 UI에 사용할 한글 픽셀 글꼴을 읽는다.
    private static Font loadFont(Path assets) {
        try (InputStream stream = openAsset(assets, "fonts/galmuri/Galmuri11-Bold.ttf")) {
            if (stream != null) { return Font.createFont(Font.TRUETYPE_FONT, stream); }
        } catch (IOException | FontFormatException ignored) { /* 시스템 글꼴로 표시한다. */ }
        return new Font("Malgun Gothic", Font.PLAIN, 12);
    }

    // 로컬 파일을 우선 열고 클래스패스의 에셋도 찾는다.
    private static InputStream openAsset(Path assets, String relativePath) throws IOException {
        Path file = assets.resolve(relativePath);
        if (Files.isRegularFile(file)) { return Files.newInputStream(file); }
        return MvpSprites.class.getResourceAsStream("/assets/" + relativePath);
    }
}
