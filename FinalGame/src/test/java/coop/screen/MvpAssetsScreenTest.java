import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** B 화면에서 최신 합성·종이 탄환·몬스터 이미지를 실제로 사용하는지 검사한다. */
public final class MvpAssetsScreenTest {
    private MvpAssetsScreenTest() { }
    private static long ms(long value) { return value * 1_000_000L; }

    public static void main(String[] args) throws Exception {
        Path artifacts = Files.createTempDirectory(Files.createDirectories(Path.of("build/mvp-assets")), "screens-");
        SwingUtilities.invokeAndWait(() -> {
            try {
                clocks();
                MvpSprites sprites = new MvpSprites();
                compositions(sprites, artifacts);
                costumes(sprites, artifacts);
                shellLayers(sprites);
                achievementRewards(sprites, artifacts);
                paperAndDedupe(sprites);
                monsters(sprites);
                keyboard();
                actualRenderer(sprites, artifacts);
                boss(sprites, artifacts);
                nyangSpit(sprites, artifacts);
                nyangWalkingDirection(sprites);
            } catch (java.io.IOException error) { throw new AssertionError(error); }
        });
        System.out.println("ALL MVP ASSET TESTS PASSED: 12 groups, including two moving, attacking players with cached outfits");
        System.out.println("ASSET_ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void clocks() {
        MvpPlayerAnimation animation = new MvpPlayerAnimation();
        animation.movement(1, 0, 0);
        check(animation.pose(ms(120)).walkFrame() == 1, "Walking starts at its own clock");
        animation.attack(MvpPlayerAnimation.Facing.DOWN, ms(160));
        check(animation.pose(ms(180)).walkFrame() == 1 && animation.pose(ms(180)).attackFrame() == 0,
                "Starting attack does not reset walking");
        animation.attack(MvpPlayerAnimation.Facing.LEFT, ms(200));
        check(animation.pose(ms(260)).walkFrame() == 2 && animation.pose(ms(260)).attackFrame() == 1,
                "Repeated attacks do not rewind gait");
        animation.movement(0, 0, ms(280));
        check(animation.pose(ms(300)).walkFrame() == -1 && animation.pose(ms(300)).attackFrame() == 2,
                "Stopping legs does not cancel the arm animation");
        animation.movement(0, -1, ms(310));
        check(animation.pose(ms(330)).walkFrame() == 0 && animation.pose(ms(330)).attackFrame() == 2,
                "Walking can begin during an attack");
        animation.aim(MvpPlayerAnimation.Facing.RIGHT);
        check(animation.pose(ms(600)).facing() == MvpPlayerAnimation.Facing.RIGHT, "Aim persists between shots");
        animation.aim(null);
        animation.movement(0, -1, ms(610));
        check(animation.pose(ms(610)).facing() == MvpPlayerAnimation.Facing.RIGHT, "Release keeps the attack direction during unchanged movement");
        animation.movement(-1, 0, ms(620));
        check(animation.pose(ms(620)).facing() == MvpPlayerAnimation.Facing.LEFT, "Changing movement direction turns the player again");
        pass("independent walking and attack clocks, stop/start and persistent facing");
    }

    private static void compositions(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        BufferedImage contact = new BufferedImage(640, 320, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = contact.createGraphics();
        int count = 0;
        try {
            for (var direction : MvpPlayerAnimation.Facing.values()) {
                for (int walk = -1; walk < 4; walk++) {
                    BufferedImage motion = sprites.player(new MvpPlayerAnimation.Pose(direction, walk, -1));
                    check(motion != null, "B player compositor must load real assets, not silently fall back");
                    for (int attack = 0; attack < 4; attack++) {
                        BufferedImage composed = sprites.player(new MvpPlayerAnimation.Pose(direction, walk, attack));
                        check(composed.getWidth() == 64 && composed.getHeight() == 64, "Native 64px composition");
                        for (int y = 0; y < 37 + (walk < 0 ? 0 : walk % 2); y++) {
                            for (int x = 0; x < 64; x++) {
                                if ((motion.getRGB(x, y) >>> 24) != 0) {
                                    check(composed.getRGB(x, y) == motion.getRGB(x, y), "Attack cannot redraw the shared hood");
                                }
                            }
                        }
                        for (int y = 57; y < 64; y++) {
                            for (int x = 0; x < 64; x++) { check(composed.getRGB(x, y) == motion.getRGB(x, y), "Attack keeps the moving feet"); }
                        }
                        count++;
                    }
                    g.drawImage(sprites.player(new MvpPlayerAnimation.Pose(direction, walk, 1)),
                            (walk + 1) * 128, direction.ordinal() * 80, null);
                }
            }
        } finally { g.dispose(); }
        check(count == 80, "All gait/attack combinations checked");
        ImageIO.write(contact, "png", artifacts.resolve("moving-attacks.png").toFile());
        pass("all eighty composed poses preserve hood and walking feet");
    }

    private static void costumes(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        var mint = new PlayerOutfit(false, true);
        var crown = new PlayerOutfit(true, false);
        var both = new PlayerOutfit(true, true);
        check(sprites.composedPlayerFrames() == 100, "only base frames are prepared at startup");
        var idle = new MvpPlayerAnimation.Pose(MvpPlayerAnimation.Facing.DOWN, -1, -1);
        var rear = new MvpPlayerAnimation.Pose(MvpPlayerAnimation.Facing.UP, -1, -1);
        var firstVisit = sprites.preview(idle, mint);
        var firstVisitRear = sprites.preview(rear, mint);
        check(firstVisit != sprites.player(idle) && firstVisitRear != sprites.player(rear)
                && sprites.composedPlayerFrames() == 100, "custom preview is ready without composing the match animation");
        var pending = sprites.prepare(mint);
        check(pending == sprites.prepare(both), "concurrent requests share hoodie preparation");
        pending.join();
        check(sprites.composedPlayerFrames() == 200, "exactly 100 hoodie frames prepared");
        checkOutfitPreview(sprites, PlayerOutfit.DEFAULT, idle);
        checkOutfitPreview(sprites, mint, idle);
        for (var facing : MvpPlayerAnimation.Facing.values()) {
            for (int walk = -1; walk < 4; walk++) {
                for (int attack = -1; attack < 4; attack++) {
                    var pose = new MvpPlayerAnimation.Pose(facing, walk, attack);
                    var original = sprites.player(pose);
                    var tinted = sprites.player(pose, mint);
                    check(original == sprites.player(pose, crown) && tinted == sprites.player(pose, both),
                            "different headwear shares body frames");
                    int cloth = 0;
                    for (int y = 0; y < 64; y++) {
                        for (int x = 0; x < 64; x++) {
                            int before = original.getRGB(x, y), after = tinted.getRGB(x, y);
                            if (before == after) { continue; }
                            check(after == 0xff25594f || after == 0xff448c78 || after == 0xff75bea2 || after == 0xffa9e2c7,
                                    "only cloth shades can change");
                            check(before == 0xff273152 || before == 0xff404d76 || before == 0xff7796c1 || before == 0xffa7bbd7,
                                    "skin, outline and transparency stay identical");
                            cloth++;
                        }
                    }
                    check(cloth > 150, "mint cloth present in every pose");
                }
            }
        }
        int shell = sprites.player(new MvpPlayerAnimation.Pose(MvpPlayerAnimation.Facing.UP, -1, -1), mint).getRGB(33, 45);
        check(shell == 0xff7796c1, "back shell keeps its blue material");
        for (String self : List.of("P1", "P2")) {
            var renderer = new MvpArenaRenderer(sprites);
            renderer.setOutfits(java.util.Map.of("P1", crown, "P2", mint));
            renderer.accept(world(0, List.of()), self, 0);
            renderer.localInput(self, self.equals("P1") ? 1 : -1, 0, null, 0);
            var shots = List.of(new GameSnapshot.Bullet("B1", "P1", 340, 164), new GameSnapshot.Bullet("B2", "P2", 50, 214));
            boolean bobbed = false;
            for (int tick = 1; tick <= 5; tick++) {
                long now = ms(tick * 40L);
                var game = new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1, List.of(
                        new GameSnapshot.Player("P1", 110 + tick * 3, 150, 100, 100),
                        new GameSnapshot.Player("P2", 240 - tick * 3, 200, 80, 100)), List.of(), shots);
                renderer.accept(game, self, now);
                var board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = board.createGraphics();
                try { renderer.paint(g, game, self, now, null); } finally { g.dispose(); }
                for (var player : game.players()) {
                    var pose = renderer.playerPose(player, self, game.phase(), now);
                    check(pose.walkFrame() >= 0 && pose.attackFrame() >= 0, "both players walk and attack simultaneously");
                    int cx = player.x() + 14, feet = player.y() + 28;
                    if (player.playerId().equals("P2")) {
                        opaqueScaledPixels(board, sprites.player(pose, mint), cx, feet, 60, 1.5);
                    } else {
                        check(pose.facing() == MvpPlayerAnimation.Facing.RIGHT, "crown follows attack direction");
                        int bob = pose.walkFrame() % 2;
                        opaqueScaledPixels(board, sprites.crown(pose.facing()), cx, feet, 61 - bob, 1.5);
                        bobbed |= bob == 1;
                    }
                }
                if (tick == 5) { ImageIO.write(board, "png", artifacts.resolve("costumes-" + self + ".png").toFile()); }
            }
            check(bobbed, "crown followed the one-pixel gait offset");
        }
        check(sprites.prepare(mint) == pending && sprites.composedPlayerFrames() == 200,
                "room reuse, ten two-player renders and re-equipping added zero frame compositions");
        pass("100 mint poses, simultaneous movement and attacks from both perspectives, zero in-game compositions");
        var blackShell = new PlayerOutfit(false, new PlayerOutfit.Body(PlayerOutfit.Hoodie.MINT, PlayerOutfit.Shell.BLACK));
        sprites.prepare(blackShell).join();
        var blackRear = sprites.player(rear, blackShell);
        int[] pixels = blackRear.getRGB(0, 0, 64, 64, null, 0, 64);
        check(java.util.Arrays.stream(pixels).anyMatch(pixel -> pixel == 0xff1b1d26)
                && java.util.Arrays.stream(pixels).anyMatch(pixel -> pixel == 0xff4e515e),
                "the actual rear pose renders both shades of the black shell");
        checkOutfitPreview(sprites, blackShell, rear);
        checkOutfitPreview(sprites, blackShell, idle);
    }

    private static void checkOutfitPreview(MvpSprites sprites, PlayerOutfit outfit, MvpPlayerAnimation.Pose pose) {
        var preview = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = preview.createGraphics();
        try {
            new MvpArenaRenderer(sprites).paintOutfitPreview(graphics, outfit,
                    pose.facing() == MvpPlayerAnimation.Facing.UP, 32, 60, 1);
        } finally { graphics.dispose(); }
        var inGame = sprites.player(pose, outfit);
        check(java.util.Arrays.equals(preview.getRGB(0, 0, 64, 64, null, 0, 64),
                inGame.getRGB(0, 0, 64, 64, null, 0, 64)), "shop preview matches the actual in-game idle pose");
    }

    private static void shellLayers(MvpSprites sprites) {
        for (var hoodie : PlayerOutfit.Hoodie.values()) {
            var basic = new PlayerOutfit(false, hoodie, false);
            var green = new PlayerOutfit(false, hoodie, true);
            var blackShell = new PlayerOutfit(false, new PlayerOutfit.Body(hoodie, PlayerOutfit.Shell.BLACK));
            sprites.prepare(basic).join();
            sprites.prepare(green).join();
            sprites.prepare(blackShell).join();
            int prepared = sprites.composedPlayerFrames();
            for (var facing : MvpPlayerAnimation.Facing.values()) {
                for (int walk = -1; walk < 4; walk++) {
                    for (int attack = -1; attack < 4; attack++) {
                        var pose = new MvpPlayerAnimation.Pose(facing, walk, attack);
                        var before = sprites.player(pose, basic);
                        var after = sprites.player(pose, green);
                        var black = sprites.player(pose, blackShell);
                        int shellPixels = 0;
                        for (int y = 0; y < 64; y++) {
                            for (int x = 0; x < 64; x++) {
                                int original = before.getRGB(x, y), changed = after.getRGB(x, y);
                                int blackPixel = black.getRGB(x, y);
                                if (original == changed) {
                                    check(original == blackPixel, "the black shell uses the same protected shell pixels");
                                    continue;
                                }
                                check(y >= 36 && (original == 0xff7796c1 && changed == 0xff397747
                                        || original == 0xffa7bbd7 && changed == 0xff83b865),
                                        "green shell changes only shell shades, preserving the chosen hoodie and cheeks");
                                check(blackPixel == (changed == 0xff397747 ? 0xff1b1d26 : 0xff4e515e),
                                        "the black shell uses its own shades without changing the hoodie");
                                shellPixels++;
                            }
                        }
                        check(shellPixels > 10, "all poses include the new shell");
                    }
                }
            }
            check(sprites.composedPlayerFrames() == prepared, "no frame recomposes during painting");
        }
        check(sprites.composedPlayerFrames() == 900, "prepare once for each of the nine material combinations");
        pass("three shell materials and three hoodie colours across all idle, walk and attack frames");
    }

    private static void achievementRewards(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        var renderer = new MvpArenaRenderer(sprites);
        var rewards = new PlayerOutfit.Rewards(true, true, true);
        var equipped = new PlayerOutfit(false, PlayerOutfit.DEFAULT.body(), rewards);
        renderer.setOutfits(java.util.Map.of("P1", equipped, "P2", PlayerOutfit.DEFAULT));
        renderer.accept(world(0, List.of()), "P1", 0);
        GameSnapshot game = world(1, List.of(new GameSnapshot.Bullet("B1", "P1", 350, 250),
                new GameSnapshot.Bullet("B2", "P2", 400, 250)));
        renderer.accept(game, "P1", ms(40));
        int prepared = sprites.composedPlayerFrames();
        var board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = board.createGraphics();
        try { renderer.paint(g, game, "P1", ms(40), null); } finally { g.dispose(); }
        check(hasColour(board, 342, 242, 16, 16, 0xffffb14b), "qualified player's shot is gold");
        check(hasColour(board, 392, 242, 16, 16, 0xffffedd8)
                && !hasColour(board, 392, 242, 16, 16, 0xffffb14b), "partner's ordinary shot keeps original colour");
        check(hasColour(board, 75, 103, 98, 85, 0xffb882ef) && hasColour(board, 75, 103, 98, 85, 0xff65dcd5),
                "both effects are attached to the equipped player's current position");
        check(!hasColour(board, 202, 153, 100, 85, 0xffb882ef) && !hasColour(board, 202, 153, 100, 85, 0xff65dcd5),
                "other player's character is unaffected");
        check(sprites.composedPlayerFrames() == prepared, "rewards do not regenerate body frames");
        ImageIO.write(board, "png", artifacts.resolve("achievement-items-in-stage.png").toFile());
        pass("achievement paper and character effects rendered independently of the partner");
    }

    private static boolean hasColour(BufferedImage image, int x, int y, int width, int height, int colour) {
        for (int row = y; row < y + height; row++) {
            for (int col = x; col < x + width; col++) {
                if (image.getRGB(col, row) == colour) { return true; }
            }
        }
        return false;
    }

    private static void paperAndDedupe(MvpSprites sprites) {
        for (int phase = 0; phase < 4; phase++) {
            BufferedImage image = sprites.paper(ms(phase * 80L));
            check(image != null && image.getWidth() == 16 && image.getHeight() == 16, "Native 16px paper");
            BufferedImage rotated = sprites.paper(ms((phase + 1L) * 80));
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) { check(image.getRGB(x, y) == rotated.getRGB(15 - y, x), "Exact quarter-turn without resampling"); }
            }
        }
        check(sprites.paper(ms(320)) == sprites.paper(0), "Paper loops every 320ms");
        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        GameSnapshot empty = world(0, List.of());
        GameSnapshot firing = world(1, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260)));
        renderer.accept(empty, "P1", 0);
        renderer.accept(firing, "P1", ms(10));
        renderer.accept(firing, "P1", ms(80));
        check(renderer.projectile("B1", ms(90)) == sprites.paper(ms(80)), "Repeated snapshots do not rewind paper rotation");
        check(renderer.playerPose(firing.players().getFirst(), "P1", firing.phase(), ms(120)).attackFrame() == 2,
                "Repeated bullet ID cannot restart the attack");
        renderer.accept(world(2, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260),
                new GameSnapshot.Bullet("B2", "P2", 420, 260))), "P1", ms(90));
        check(renderer.projectile("B2", ms(90)) == sprites.paper(0) && renderer.projectile("B1", ms(90)) == sprites.paper(ms(80)),
                "Each projectile has its own birth time");
        var teammate = firing.players().get(1);
        var recovered = renderer.playerPose(teammate, "P1", firing.phase(), ms(400));
        check(recovered.attackFrame() == -1 && recovered.facing() == MvpPlayerAnimation.Facing.RIGHT,
                "The teammate keeps facing the last shot after the animation ends");
        renderer.reset(); renderer.accept(firing, "P1", ms(1000));
        check(renderer.playerPose(firing.players().getFirst(), "P1", firing.phase(), ms(1000)).attackFrame() == -1,
                "Initial synchronization does not replay an old projectile as a fresh attack");
        pass("paper rotation, per-bullet age and shot deduplication/reset");
    }

    private static void monsters(MvpSprites sprites) throws java.io.IOException {
        Path assets = Path.of(System.getProperty("mvp.assets", Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        String[] names = {"cat", "chicken", "sangchi"};
        String[] folders = {"hansung-nyang-walk-v1/", "white-chicken-walk-v2/", "sangchi-run-v5/run-"};
        int[][] frameStarts = {{0, 180, 320, 500, 640}, {0, 130, 260, 390, 520}, {0, 80, 160, 240, 320}};
        for (int kind = 0; kind < names.length; kind++) {
            for (String direction : new String[] {"down", "left", "right", "up"}) {
                String assetDirection = direction.equals("down") ? "front" : direction;
                for (int frame = 0; frame < 4; frame++) {
                    BufferedImage actual = sprites.monster(names[kind], direction, ms(frameStarts[kind][frame]));
                    Path path = assets.resolve("sprites/pixel-grid-v2/friends-monsters-v1/" + folders[kind] + assetDirection + "-" + frame + ".png");
                    BufferedImage expected = ImageIO.read(path.toFile());
                    check(actual != null && actual.getWidth() == 64 && actual.getHeight() == 64, "Each monster frame must load");
                    equalPixels(actual, expected, "Native monster file and animation timing");
                    check(sprites.monster(names[kind], direction, ms(frameStarts[kind][frame + 1] - 1)) == actual,
                            "The gait frame stays visible for its full duration");
                }
                check(sprites.monster(names[kind], direction, ms(frameStarts[kind][4])) == sprites.monster(names[kind], direction, 0),
                        "The gait loops at the cycle boundary");
            }
        }
        pass("latest cat, chicken v2 and sangchi v5: forty-eight native frames");
    }

    private static void keyboard() {
        AtomicLong clock = new AtomicLong();
        MvpGameScreen screen = new MvpGameScreen(clock::get, false);
        screen.enterRoom("P1", input -> true);
        screen.showLobby(new LobbySnapshot("R1", LobbySnapshot.Phase.PLAYING,
                List.of(new LobbySnapshot.Member("P1", true), new LobbySnapshot.Member("P2", true))));
        screen.showGame(new VerifiedSnapshot(1, "R1", "0".repeat(31) + "1", "mvp-1", 3, "0".repeat(64), world(0, List.of())));
        key(screen, KeyEvent.VK_W, false);
        clock.set(ms(130));
        check(screen.displayedPose("P1").walkFrame() == 1, "Actual W binding starts the walking clock");
        key(screen, KeyEvent.VK_RIGHT, false);
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.RIGHT
                && screen.displayedPose("P1").walkFrame() == 1, "Arrow aiming does not reset walking");
        key(screen, KeyEvent.VK_RIGHT, true);
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.RIGHT, "Releasing aim preserves the turn");
        key(screen, KeyEvent.VK_W, true);
        key(screen, KeyEvent.VK_A, false);
        key(screen, KeyEvent.VK_A, true);
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.LEFT, "The player stops while facing left");
        key(screen, KeyEvent.VK_RIGHT, false);
        key(screen, KeyEvent.VK_RIGHT, true);
        clock.set(ms(450));
        check(screen.displayedPose("P1").facing() == MvpPlayerAnimation.Facing.RIGHT,
                "Tapping attack right while stationary leaves the player facing right");
        screen.leaveRoom();
        check(screen.displayedPose("P1") == null, "Room exit clears visual state");
        pass("B key bindings drive animation facing and gait through the actual screen");
    }

    private static void actualRenderer(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        GameSnapshot empty = world(0, List.of());
        GameSnapshot game = world(1, List.of(new GameSnapshot.Bullet("B1", "P1", 360, 260)));
        renderer.accept(empty, "P1", 0);
        renderer.localInput("P1", 1, 0, MvpPlayerAnimation.Facing.RIGHT, 0);
        renderer.accept(game, "P1", ms(40));
        for (String roomId : new String[] {"FIGHT_1", "FIGHT_2", "FIGHT_3"}) {
            MvpDungeonView dungeon = metadata(roomId);
            check(MvpSprites.appearance(dungeon).equals(roomId.equals("FIGHT_1") ? "cat" : roomId.equals("FIGHT_2") ? "chicken" : "sangchi"),
                    "Room artwork mapping");
            BufferedImage board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = board.createGraphics();
            try { renderer.paint(g, game, "P1", ms(160), dungeon); } finally { g.dispose(); }
            BufferedImage expected = sprites.player(renderer.playerPose(game.players().getFirst(), "P1", game.phase(), ms(160)));
            check(renderer.playerPose(game.players().getFirst(), "P1", game.phase(), ms(160)).walkFrame() == 1,
                    "Rendering an attack does not freeze feet");
            GameSnapshot.Player p = game.players().getFirst();
            opaqueScaledPixels(board, expected, p.x() + 14, p.y() + 28, 60, 1.5);
            GameSnapshot.Monster monster = game.monsters().getFirst();
            BufferedImage enemy = sprites.monster(MvpSprites.appearance(dungeon), "down", ms(160));
            opaqueScaledPixels(board, enemy, monster.x(), monster.y() + 14, 58, 1.5);
            BufferedImage paper = renderer.projectile("B1", ms(160));
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if ((paper.getRGB(x, y) >>> 24) != 0) {
                        check(board.getRGB(352 + x, 252 + y) == paper.getRGB(x, y), "Paper is drawn at the authoritative bullet centre");
                    }
                }
            }
            ImageIO.write(board, "png", artifacts.resolve(roomId + ".png").toFile());
        }
        check(game.players().getFirst().x() == 110 && game.bullets().getFirst().x() == 360, "Visual changes leave authoritative coordinates unchanged");
        pass("actual B arena draws composed attacks, native rotating paper and all monster appearances");
    }

    private static void boss(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        Path assets = Path.of(System.getProperty("mvp.assets", Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        Path boss = assets.resolve("sprites/pixel-grid-v2/bosses/vscode-v1");
        MvpSprites.BossFrame idle = sprites.boss(false, 0);
        check(idle != null && idle.footY() == 124 && idle.image().getWidth() == 128, "Boss idle frame and anchor");
        equalPixels(idle.image(), ImageIO.read(boss.resolve("idle-front-128.png").toFile()), "Boss idle image");
        BufferedImage sheet = ImageIO.read(boss.resolve("walk/walk-front-sheet.png").toFile());
        for (int i = 0; i < 16; i++) {
            MvpSprites.BossFrame frame = sprites.boss(true, ms(75L * i));
            check(frame.footY() == 132 && frame.image().getWidth() == 144, "Boss walk frame and anchor");
            equalPixels(frame.image(), sheet.getSubimage(i % 4 * 144, i / 4 * 144, 144, 144), "Boss walk frame and timing");
        }
        check(sprites.boss(true, ms(1200)) == sprites.boss(true, 0), "The faster boss walking animation loops");

        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        GameSnapshot standing = world(0, List.of());
        renderer.accept(standing, "P1", 0);
        checkBossRender(sprites, renderer, standing, idle, 0, artifacts.resolve("BOSS-idle.png"));
        GameSnapshot moving = new GameSnapshot(1, GameSnapshot.Phase.RUNNING, 1, standing.players(),
                List.of(new GameSnapshot.Monster("M1", "chaser", 500, 260, 40, 40)), List.of());
        renderer.accept(moving, "P1", ms(50));
        checkBossRender(sprites, renderer, moving, sprites.boss(true, 0), ms(50), artifacts.resolve("BOSS-walking.png"));
        checkBossRender(sprites, renderer, moving, idle, ms(160), artifacts.resolve("BOSS-stopped.png"));

        BufferedImage hits = ImageIO.read(boss.resolve("hit/hit-front-sheet.png").toFile());
        for (int i = 0; i < 3; i++) {
            var frame = sprites.bossHit(ms(i * 60L + 59));
            check(frame != null && frame.footY() == 132, "Boss hit animation keeps its anchor for every frame");
            equalPixels(frame.image(), hits.getSubimage(144 * i, 0, 144, 144), "Boss hit frame and timing");
        }
        check(sprites.bossHit(ms(180)) == null, "Hit flash ends in 180ms");
        GameSnapshot struck = new GameSnapshot(2, GameSnapshot.Phase.RUNNING, 1, standing.players(),
                List.of(new GameSnapshot.Monster("M1", "chaser", 500, 260, 30, 40)), List.of());
        renderer.accept(struck, "P1", ms(170));
        var impact = new MvpPaperEffects.Mark(MvpPaperEffects.Kind.HIT, 500, 260, 0, ms(170));
        checkBossRender(sprites, renderer, struck, sprites.bossHit(ms(60)), ms(230), artifacts.resolve("BOSS-hit.png"), impact);
        renderer.accept(struck, "P1", ms(300));
        checkBossRender(sprites, renderer, struck, idle, ms(350), artifacts.resolve("BOSS-hit-ended.png"), impact);

        BufferedImage death = ImageIO.read(boss.resolve("death/death-front-sheet.png").toFile());
        BufferedImage sparks = ImageIO.read(boss.resolve("death/death-sparks-sheet.png").toFile());
        long[] starts = {0, 90, 200, 310, 420, 510, 630};
        for (int i = 0; i < starts.length; i++) {
            BufferedImage expected = new BufferedImage(144, 144, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = expected.createGraphics();
            try {
                graphics.drawImage(death.getSubimage(144 * i, 0, 144, 144), 0, 0, null);
                graphics.drawImage(sparks.getSubimage(144 * i, 0, 144, 144), 0, 0, null);
            } finally { graphics.dispose(); }
            var frame = sprites.bossDeath(ms(starts[i]));
            check(frame != null && frame.footY() == 132, "Boss defeat animation keeps its anchor for every frame");
            equalPixels(frame.image(), expected, "Defeat frame, sparks and timing");
        }
        check(sprites.bossDeath(ms(770)) == sprites.bossDeath(ms(630)), "Defeated boss settles on the final pose");
        renderer.resetForBossClear(ms(400));
        check(renderer.bossDefeatMillisRemaining(ms(400)) == 770
                && renderer.bossDefeatMillisRemaining(ms(1169)) == 1
                && renderer.bossDefeatMillisRemaining(ms(1170)) == 0, "The result waits for the defeat animation");
        var cleared = new GameSnapshot(3, GameSnapshot.Phase.CLEARED, 1, standing.players(), List.of(), List.of());
        renderer.accept(cleared, "P1", ms(400));
        checkBossRender(sprites, renderer, cleared, struck.monsters().getFirst(), sprites.bossDeath(ms(510)),
                ms(910), artifacts.resolve("BOSS-defeat.png"));
        renderer.reset();
        check(renderer.bossDefeatMillisRemaining(ms(911)) == 0, "A room reset discards the previous boss defeat animation");
        pass("boss room renders idle, walking, hit and defeat sprites at the same foot anchor");
    }

    private static void checkBossRender(MvpSprites sprites, MvpArenaRenderer renderer, GameSnapshot world, MvpSprites.BossFrame frame,
            long now, Path path, MvpPaperEffects.Mark... impacts) throws java.io.IOException {
        checkBossRender(sprites, renderer, world, world.monsters().getFirst(), frame, now, path, impacts);
    }

    private static void checkBossRender(MvpSprites sprites, MvpArenaRenderer renderer, GameSnapshot world, GameSnapshot.Monster monster,
            MvpSprites.BossFrame frame, long now, Path path, MvpPaperEffects.Mark... impacts) throws java.io.IOException {
        BufferedImage board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = board.createGraphics();
        try { renderer.paint(graphics, world, "P1", now, metadata("BOSS")); }
        finally { graphics.dispose(); }
        if (impacts.length == 0) {
            opaqueScaledPixels(board, frame.image(), monster.x(), monster.y() + 14, frame.footY(), MvpVscodeBossAttack.SPRITE_SCALE);
        } else {
            double scale = MvpVscodeBossAttack.SPRITE_SCALE;
            int width = (int) Math.round(frame.image().getWidth() * scale);
            int height = (int) Math.round(frame.image().getHeight() * scale);
            int left = monster.x() - width / 2, top = monster.y() + 14 - (int) Math.round(frame.footY() * scale);
            var expected = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            var g = expected.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(frame.image(), 0, 0, width, height, null);
                g.translate(-left, -top);
                sprites.paperArt().paint(g, List.of(impacts), now, false);
            } finally { g.dispose(); }
            opaquePixels(board, expected, left, top);
        }
        ImageIO.write(board, "png", path.toFile());
    }

    private static void nyangSpit(MvpSprites sprites, Path artifacts) throws java.io.IOException {
        Path assets = Path.of(System.getProperty("mvp.assets", Files.isDirectory(Path.of("FinalGame/assets")) ? "FinalGame/assets" : "assets"));
        Path nyang = assets.resolve("sprites/pixel-grid-v2/friends-monsters-v1/hansung-nyang-spit-v1");
        for (GameSnapshot.Facing facing : GameSnapshot.Facing.values()) {
            String direction = MvpSprites.facingKey(facing);
            String assetDirection = facing == GameSnapshot.Facing.DOWN ? "front" : direction;
            Path idlePath = facing == GameSnapshot.Facing.DOWN ? nyang.resolve("../01-hansung-nyang.png")
                    : nyang.resolve("../hansung-nyang-walk-v1/idle-" + direction + ".png");
            BufferedImage idle = sprites.nyangIdle(direction);
            check(idle != null && idle.getWidth() == 64 && idle.getHeight() == 64, "Cat idle artwork in all directions");
            equalPixels(idle, ImageIO.read(idlePath.toFile()), "Each cat direction uses its native idle frame");
            for (int frame = 0; frame < 4; frame++) {
                BufferedImage attack = sprites.nyangAttack(new GameSnapshot.MonsterAttack(facing, frame));
                check(attack != null && attack.getWidth() == 64 && attack.getHeight() == 64, "Four native cat attack frames per direction");
                equalPixels(attack, ImageIO.read(nyang.resolve(assetDirection + "-" + frame + ".png").toFile()),
                        "Each cat direction uses its native attack frames");
            }
            BufferedImage spit = sprites.nyangSpit(facing);
            check(spit != null && spit.getWidth() == 16 && spit.getHeight() == 16, "Native spit artwork in all directions");
            String projectile = facing == GameSnapshot.Facing.UP ? "spit-up.png" : "spit-front.png";
            equalPixels(spit, ImageIO.read(nyang.resolve(projectile).toFile()), "Side attacks share the frontal spit artwork");
        }

        var facing = GameSnapshot.Facing.LEFT;
        var pose = new GameSnapshot.MonsterAttack(facing, 2);
        var cat = new GameSnapshot.Monster("M1", MvpNyangAttack.KIND_ID, 510, 260, 40, 40, pose);
        var shot = new GameSnapshot.Bullet("B1", cat.entityId(), 460, 250, facing);
        GameSnapshot prior = world(0, List.of());
        GameSnapshot firing = new GameSnapshot(1, prior.phase(), 1, prior.players(), List.of(cat), List.of(shot));
        MvpGamePresentation presentation = new MvpGamePresentation();
        presentation.accept(prior, 0);
        presentation.accept(firing, ms(50));
        GameSnapshot display = presentation.frame(ms(100));
        check(display.monsters().getFirst().equals(cat) && display.bullets().getFirst().equals(shot),
                "Interpolation preserves the server's attack frame and projectile owner");

        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        renderer.accept(prior, "P1", 0);
        renderer.accept(firing, "P1", ms(50));
        BufferedImage board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = board.createGraphics();
        try { renderer.paint(graphics, display, "P1", ms(100), metadata("FIGHT_1")); }
        finally { graphics.dispose(); }
        opaqueScaledPixels(board, sprites.nyangAttack(pose), cat.x(), cat.y() + 14, 58, 1.5);
        opaquePixels(board, sprites.nyangSpit(facing), shot.x() - 8, shot.y() - 8);
        check(renderer.playerPose(prior.players().getFirst(), "P1", prior.phase(), ms(100)).attackFrame() == -1,
                "Enemy projectiles do not trigger the player's attack animation");
        ImageIO.write(board, "png", artifacts.resolve("nyang-spit.png").toFile());
        pass("the arena draws the server-selected cat frame and native spit sprite");
    }

    private static void opaquePixels(BufferedImage board, BufferedImage image, int left, int top) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                if ((pixel >>> 24) == 255) { check(board.getRGB(left + x, top + y) == pixel, "Native sprite at its anchor"); }
            }
        }
    }

    private static void opaqueScaledPixels(BufferedImage board, BufferedImage source, int centerX, int feet, int footY, double scale) {
        int width = (int) Math.round(source.getWidth() * scale);
        int height = (int) Math.round(source.getHeight() * scale);
        BufferedImage expected = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = expected.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally { graphics.dispose(); }
        opaquePixels(board, expected, centerX - width / 2, feet - (int) Math.round(footY * scale));
    }

    private static void nyangWalkingDirection(MvpSprites sprites) {
        MvpArenaRenderer renderer = new MvpArenaRenderer(sprites);
        int x = 480, y = 220;
        long tick = 0;
        renderer.accept(nyangWalking(tick, x, y), "P1", 0);
        int[][] rightThenDiagonal = {
            {1, 0}, {1, 0}, {1, 0}, {1, 0}, {1, 1}, {0, 1}, {1, 1}, {1, 0}, {1, 1}, {0, 1}, {1, 1}, {1, 0}
        };
        for (int[] step : rightThenDiagonal) {
            x += step[0];
            y += step[1];
            GameSnapshot game = nyangWalking(++tick, x, y);
            renderer.accept(game, "P1", ms(tick * 50));
            checkNyangWalkingSprite(sprites, renderer, game, "right");
        }

        for (int i = 0; i < 4; i++) {
            renderer.accept(nyangWalking(++tick, x, ++y), "P1", ms(tick * 50));
        }
        checkNyangWalkingSprite(sprites, renderer, nyangWalking(tick, x, y), "down");
        GameSnapshot diagonal = nyangWalking(++tick, x + 1, y + 1);
        renderer.accept(diagonal, "P1", ms(tick * 50));
        checkNyangWalkingSprite(sprites, renderer, diagonal, "down");
        pass("cat keeps its walk direction through rounded diagonal steps and turns on sustained vertical movement");
    }

    private static GameSnapshot nyangWalking(long tick, int x, int y) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1, List.of(),
                List.of(new GameSnapshot.Monster("M1", MvpNyangAttack.KIND_ID, x, y, 40, 40)), List.of());
    }

    private static void checkNyangWalkingSprite(MvpSprites sprites, MvpArenaRenderer renderer, GameSnapshot game, String direction) {
        long now = ms(game.tick() * 50);
        BufferedImage board = new BufferedImage(720, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = board.createGraphics();
        try { renderer.paint(graphics, game, "P1", now, null); }
        finally { graphics.dispose(); }
        GameSnapshot.Monster cat = game.monsters().getFirst();
        BufferedImage frame = sprites.monster(cat.kindId(), direction, now - ms(50));
        opaqueScaledPixels(board, frame, cat.x(), cat.y() + 14, 58, 1.5);
    }

    private static GameSnapshot world(long tick, List<GameSnapshot.Bullet> bullets) {
        return new GameSnapshot(tick, GameSnapshot.Phase.RUNNING, 1,
                List.of(new GameSnapshot.Player("P1", 110, 150, 100, 100), new GameSnapshot.Player("P2", 240, 200, 80, 100)),
                List.of(new GameSnapshot.Monster("M1", "chaser", 510, 260, 40, 40)), bullets);
    }

    private static MvpDungeonView metadata(String current) {
        return new MvpDungeonView(1, 1, current, 1, MvpDungeonMap.ROOMS.stream().map(room -> new MvpDungeonView.Room(
                room.id(), room.label(), room.kind(), room.mapX(), room.mapY(), true, false,
                room.exits(), room.template())).toList(), List.of());
    }

    private static void equalPixels(BufferedImage a, BufferedImage b, String message) {
        for (int y = 0; y < a.getHeight(); y++) { for (int x = 0; x < a.getWidth(); x++) { check(a.getRGB(x, y) == b.getRGB(x, y), message); } }
    }

    private static void key(MvpGameScreen screen, int key, boolean release) {
        JComponent root = screen.component();
        Object action = root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key, 0, release));
        root.getActionMap().get(action).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, action.toString()));
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
    private static void pass(String message) { System.out.println("PASS " + message); }
}
