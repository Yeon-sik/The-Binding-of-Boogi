import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** 실제 TLS 전송과 Swing 컨트롤을 함께 검사한다. */
public final class RoomClientAcceptanceTest {
    private static final String LONG_NAME = "가나다라마바사아자차카타";
    private RoomClientAcceptanceTest() { }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        codec();
        menuLayers();
        openingTitle();
        audioLevels();
        hitboxSetting();
        costumeEntranceTiming();
        lampFlicker();
        cancelledButtonPress();
        fullRoster(output);
        try (Fixture fixture = new Fixture(output);
                UiClient a = new UiClient(fixture, "A", true);
                UiClient b = new UiClient(fixture, "B", false);
                UiClient c = new UiClient(fixture, "C", false)) {
            try {
                flow(a, b, c, output);
                String fingerprint = fixture.server.fingerprint();
                String wrongPin = (fingerprint.startsWith("0") ? "1" : "0") + fingerprint.substring(1);
                try (UiClient rejected = new UiClient(fixture, "잘못된 지문", false, wrongPin)) {
                    rejected.authenticate(false, "first_user", "test-password-123");
                    await("wrong certificate fingerprint", () -> rejected.view().stage() == RoomClientSession.Stage.DISCONNECTED
                            && rejected.view().error());
                    check(rejected.view().message().contains("서버 지문"), "failed TLS pin stops the login request");
                    rejected.checkAuthError("서버 연결 실패", "서버 지문");
                }
                System.out.println("[PASS] actual v7 GUI refuses an incorrect TLS certificate fingerprint");
                if (List.of(args).contains("--preview")) {
                    a.authenticate(false, "first_user", "test-password-123");
                    await("preview login", () -> browser(a));
                    a.click("startCreate");
                    a.set("roomName", "함께 플레이할 방"); a.click("createRoom");
                    await("preview lobby", () -> a.view().stage() == RoomClientSession.Stage.LOBBY && !a.view().busy());
                    edt(() -> {
                        c.panel.disconnect();
                        if (a.frame != null) { a.frame.setSize(840, 640); }
                        if (c.frame != null) { c.frame.setSize(840, 640); }
                        return null;
                    });
                    check(!c.view().error(), "an intentional disconnect clears the previous request error");
                    c.set("username", "");
                    capture(a, output.resolve("lobby-minimum.png"));
                    capture(c, output.resolve("login-minimum.png"));
                    System.out.println("PREVIEW_READY " + output.toAbsolutePath());
                    System.out.flush();
                    while (!Files.exists(output.resolve("close-preview"))) { Thread.sleep(200); }
                }
            } catch (Exception | AssertionError e) {
                System.err.println("A: " + a.view().stage() + " " + a.view().message());
                System.err.println("B: " + b.view().stage() + " " + b.view().message());
                System.err.println("C: " + c.view().stage() + " " + c.view().message());
                capture(a, output.resolve("failure-a.png"));
                capture(b, output.resolve("failure-b.png"));
                throw e;
            }
        }
        dungeonScreen(output);
        System.out.println("ALL ROOM CLIENT TESTS PASSED (v7 and v8 Swing controls, pinned TLS)");
    }

    private static void nextBookPage(UiClient client) throws Exception {
        edt(() -> {
            var panel = (JComponent) find(client.panel, "codexBook");
            var key = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_PAGE_DOWN, 0);
            panel.getActionForKeyStroke(key).actionPerformed(new java.awt.event.ActionEvent(panel, 0, ""));
            return null;
        });
    }

    private static void dungeonScreen(Path output) throws Exception {
        var store = new ShopTestStore();
        var rooms = new RoomService<>(new AuthService(new MemoryUserStore()),
                MvpGameModule.randomRooms(), MvpGameModule.RANDOM_PLAN, store, RoomCodec.DUNGEON_VERSION);
        var delayed = edt(DelayedTeammateScreen::new);
        try (Fixture fixture = new Fixture(output.resolve("dungeon"), rooms);
                UiClient a = new UiClient(fixture, "랜덤 맵 A", false);
                UiClient b = new UiClient(fixture, "랜덤 맵 B", false, fixture.server.fingerprint(), delayed);
                UiClient c = new UiClient(fixture, "다른 방 C", false)) {
            for (UiClient client : List.of(a, b, c)) {
                String account = client == a ? "dungeon_a" : client == b ? "dungeon_b" : "dungeon_c";
                client.authenticate(true, account, "test-password-123");
                await("v8 signup", () -> !client.view().busy() && client.view().message().contains("가입했습니다"));
                if (client == b) {
                    var gate = new WardrobeGate();
                    store.delayWardrobe.set(gate);
                    try {
                        b.authenticate(false, account, "test-password-123");
                        check(gate.read().await(5, TimeUnit.SECONDS), "login has reached the wardrobe read");
                        check(edt(() -> !button(b, "shop").getParent().isVisible()),
                                "the main menu stays hidden until it can render with the wardrobe button");
                    } finally { gate.release().countDown(); }
                    b.firstName(LONG_NAME);
                    await("wardrobe and main menu appear together", () -> edt(() ->
                            button(b, "shop").getParent().isVisible() && button(b, "shop").isVisible() && button(b, "shop").isEnabled()));
                } else { client.authenticate(false, account, "test-password-123"); client.firstName(client == c ? "WWWWWWWWWWWW" : LONG_NAME); }
                await("v8 login", () -> browser(client));
                if (client == a) {
                    a.click("codex");
                    await("open codex", () -> edt(() -> find(a.panel, "codexBook").isShowing()
                            || find(a.panel, "codexBook").isVisible()));
                    capture(a, output.resolve("codex-monsters.png"));
                    nextBookPage(a);
                    capture(a, output.resolve("codex-bosses.png"));
                    nextBookPage(a);
                    capture(a, output.resolve("codex-items.png"));
                    a.click("codexRewards");
                    check(edt(() -> !button(a,"mark-MOON").isEnabled()), "half-complete mark remains locked");
                    a.click("mark-LEAF");
                    await("leaf saved", () -> !a.view().busy() && edt(() -> button(a,"mark-LEAF").getText().contains("착용")));
                    a.click("title-GRADUATE");
                    await("title saved", () -> !a.view().busy() && edt(() -> button(a,"title-GRADUATE").getText().contains("착용")));
                    capture(a, output.resolve("codex-rewards.png"));
                    a.click("codexBack");
                    capture(a, output.resolve("codex-equipped.png"));
                }
                if (client == b) {
                    check(edt(() -> button(b, "shop").getText().equals("치장")), "lobby opens the wardrobe with the 치장 button");
                    checkButtonHighlight(componentImage(b, "shop"));
                    edt(() -> {
                        b.press("shop");
                        check(!b.panel.session().view().busy() && previewDescription(b).endsWith("앞면과 뒷면"),
                                "opening wardrobe shows the equipped outfit immediately with no additional server query");
                        return null;
                    });
                    checkTopLeftVersion(b, "wardrobeVersion");
                    checkWardrobeAccount(b, account);
                    await("front and rear are both visible at the original scale",
                            () -> hasFullSizePreviewPair(componentImage(b, "costumePreview")));
                    capture(b, output.resolve("costume-front-and-rear.png"));
                    check(b.view().achievements().equals(MatchStore.Achievements.EMPTY), "free colour needs no achievements");
                    check(edt(() -> ((JLabel) find(b.panel, "hoodieOption")).getText().equals("기본")
                            && ((JLabel) find(b.panel, "shellOption")).getText().equals("기본")
                            && find(b.panel, "crownPreview") == null && find(b.panel, "hoodieMint") == null),
                            "the wardrobe has two selectors and no direct item or crown buttons");
                    b.click("shopBack");
                    b.click("settings");
                    checkTopLeftVersion(b, "settingsVersion");
                    b.click("settingsAudio");
                    checkTopLeftVersion(b, "audioVersion");
                    check(edt(() -> ((JTextArea) find(b.panel, "status")).getText().contains(account)),
                            "the audio page keeps the signed-in account");
                    capture(b, output.resolve("audio-settings.png"));
                    b.click("audioBack");
                    checkButtonHighlight(componentImage(b, "achievementsTab"));
                    b.click("achievementsTab");
                    checkTopLeftVersion(b, "achievementsVersion");
                    check(edt(() -> ((JLabel) find(b.panel, "goal-TEAM_KILLS")).getText().equals("0 / 10마리")
                            && ((JLabel) find(b.panel, "goal-TEAM_ROOMS")).getText().equals("0 / 15회")
                            && ((JLabel) find(b.panel, "goal-PERSONAL_KILLS")).getText().equals("0 / 25마리")
                            && ((JLabel) find(b.panel, "goal-STAGE_ENTRIES")).getText().equals("0 / 5회")
                            && ((JLabel) find(b.panel, "goal-FINAL_CLEAR")).getText().equals("0 / 1회")),
                            "the Settings achievement page contains all of the account counts");
                    check(edt(() -> !button(b, "reward-GOLDEN_PAPER").isEnabled() && !button(b, "reward-VIOLET_AURA").isEnabled()
                            && !button(b, "reward-STAR_STEPS").isEnabled()), "unearned rewards are locked");
                    var undecorated = componentImage(b, "rewardPreview");
                    b.click("preview-CROWN");
                    var withCrown = componentImage(b, "rewardPreview");
                    check(!hasColour(undecorated, 0xffffd96e) && hasColour(withCrown, 0xffffd96e),
                            "preview paints even a locked crown");
                    check(!b.view().costumes().equipped().crown(), "preview does not equip the crown");
                    capture(b, output.resolve("achievement-preview.png"));
                    b.click("achievementsBack");
                    edt(() -> { b.checkVisible(button(b, "settingsDisconnect"), "settingsDisconnect"); return null; });
                    b.click("settingsBack");
                    b.click("shop");
                    edt(() -> { costumeKey(b, KeyEvent.VK_LEFT); return null; });
                    await("left wraps from basic to yellow", () -> previewDescription(b).startsWith("노란색"));
                    edt(() -> {
                        b.press("hoodiePrevious");
                        check(previewDescription(b).startsWith("민트색"), "a new style is painted on the same Swing event");
                        return null;
                    });
                    check(b.view().costumes().equipped().hoodie() == PlayerOutfit.Hoodie.BASIC,
                            "preview does not change the server outfit");
                    edt(() -> { b.press("applyStyle"); checkWardrobeAccount(b, account); return null; });
                    await("mint applies for a new account", () -> !b.view().busy() && b.view().costumes().equipped().mintHoodie());
                    b.click("hoodiePrevious");
                    b.click("applyStyle");
                    await("base colour can be restored", () -> !b.view().busy() && b.view().costumes().equipped().hoodie() == PlayerOutfit.Hoodie.BASIC);
                    b.click("hoodiePrevious");
                    edt(() -> { costumeKey(b, KeyEvent.VK_DOWN); costumeKey(b, KeyEvent.VK_LEFT); return null; });
                    await("locked black shell can be previewed", () -> previewDescription(b).contains("검정 등딱지"));
                    check(edt(() -> !button(b, "applyStyle").isEnabled()), "locked black shell cannot be applied");
                    b.click("shellPrevious");
                    await("yellow and green preview loads", () -> previewDescription(b).startsWith("노란색")
                            && previewDescription(b).contains("초록 등딱지"));
                    check(!b.view().costumes().equipped().greenShell(), "shell preview does not equip it");
                    checkButtonHighlight(componentImage(b, "shellNext"));
                    checkButtonHighlight(componentImage(b, "applyStyle"));
                    Path preview = output.resolve("costume-shop.png");
                    capture(b, preview);
                    BufferedImage styled = ImageIO.read(preview.toFile());
                    check(hasColour(styled, 0xffcf9a31) && hasColour(styled, 0xff397747),
                            "both cloth and shell are painted in the preview");
                    b.click("applyStyle");
                    await("yellow and green are applied together", () -> !b.view().busy()
                            && b.view().costumes().equipped().body().equals(new PlayerOutfit.Body(PlayerOutfit.Hoodie.YELLOW, true)));
                    b.click("shopBack");
                    Path home = output.resolve("wardrobe-lobby.png");
                    capture(b, home);
                    check(hasColour(ImageIO.read(home.toFile()), 0xffcf9a31), "the applied hoodie is painted after returning to the main lobby");
                    b.click("settings");
                    Path settings = output.resolve("wardrobe-settings.png");
                    capture(b, settings);
                    check(hasColour(ImageIO.read(settings.toFile()), 0xffcf9a31), "settings paints the equipped yellow hoodie");
                    b.click("settingsBack");
                }
                if (client == a) {
                    a.click("settings");
                    a.click("achievementsTab");
                    for (var item : List.of(MatchStore.Item.CROWN, MatchStore.Item.GOLDEN_PAPER, MatchStore.Item.VIOLET_AURA,
                            MatchStore.Item.STAR_STEPS)) {
                        a.click("reward-" + item.name());
                        await("achievement item equips " + item, () -> !a.view().busy() && a.view().costumes().wears(item));
                    }
                    a.click("achievementsBack");
                    a.click("settingsBack");
                    a.click("shop");
                    edt(() -> { costumeKey(a, KeyEvent.VK_DOWN); costumeKey(a, KeyEvent.VK_LEFT); return null; });
                    await("shell part cycles to black", () -> previewDescription(a).contains("검정 등딱지"));
                    a.click("applyStyle");
                    await("black shell unlocks after 25 personal kills",
                            () -> !a.view().busy() && a.view().costumes().wears(MatchStore.Item.BLACK_SHELL));
                    a.click("shopBack");
                    a.click("settings");
                    a.click("achievementsTab");
                    a.click("preview-BLACK_SHELL");
                    check(hasColour(componentImage(a, "rewardPreview"), 0xff4e515e), "the achievement previews the black shell");
                    capture(a, output.resolve("black-shell-preview.png"));
                    a.click("reward-BLACK_SHELL");
                    await("remove the equipped shell", () -> !a.view().busy() && !a.view().costumes().wears(MatchStore.Item.BLACK_SHELL));
                    a.click("reward-BLACK_SHELL");
                    await("equip the owned shell again", () -> !a.view().busy() && a.view().costumes().wears(MatchStore.Item.BLACK_SHELL));
                    capture(a, output.resolve("achievement-rewards.png"));
                    a.click("achievementsBack");
                    a.click("settingsBack");
                }
                client.click("startJoin");
                if (client == b) {
                    Path roomList = output.resolve("wardrobe-room-list.png");
                    capture(b, roomList);
                    check(hasColour(ImageIO.read(roomList.toFile()), 0xffcf9a31),
                            "the saved outfit stays visible on the room list before joining");
                }
                int roomRow = client == c ? 1 : 0;
                edt(() -> { table(client).setRowSelectionInterval(roomRow, roomRow); return null; });
                client.click("joinRoom");
                await("join v8 room", () -> lobby(client, client == b ? 2 : 1));
                if (client == c) {
                    await("basic outfit is available", () -> PlayerOutfit.DEFAULT.equals(c.view().outfits().get(c.view().selfPlayerId())));
                    checkDefaultPortrait(c, "selfSlot");
                }
                if (client == b) {
                    await("the teammate outfit is waiting for its sprites",
                            () -> b.view().outfits().size() == 2 && edt(() -> !button(b, "ready").isEnabled()));
                    check(hasColour(componentImage(b, "selfSlot"), 0xffcf9a31),
                            "the saved outfit stays visible while the teammate's sprites load");
                    check(!hasColour(componentImage(b, "teamSlot"), 0xff404d76),
                            "the newcomer does not get a temporary basic portrait");
                    delayed.teammateReady.complete(null);
                }
            }
            var expectedOutfits = java.util.Map.of(a.view().selfPlayerId(), new PlayerOutfit(true,
                    new PlayerOutfit.Body(PlayerOutfit.Hoodie.BASIC, PlayerOutfit.Shell.BLACK),
                    new PlayerOutfit.Rewards(true, true, true), PlayerOutfit.Mark.LEAF),
                    b.view().selfPlayerId(), new PlayerOutfit(false, PlayerOutfit.Hoodie.YELLOW, true));
            await("both clients prepare the two outfits before ready", () -> a.view().outfits().equals(expectedOutfits)
                    && b.view().outfits().equals(expectedOutfits) && edt(() -> button(a, "ready").isEnabled()
                    && button(b, "ready").isEnabled()));
            check(hasColour(componentImage(b, "selfSlot"), 0xffcf9a31)
                    && hasColour(componentImage(a, "teamSlot"), 0xffcf9a31), "both lobby portraits render the equipped hoodie");
            var teammate = componentImage(b, "teamSlot");
            check(hasColour(teammate, 0xffffd96e) && hasColour(teammate, 0xffb882ef) && hasColour(teammate, 0xff65dcd5),
                    "the teammate portrait renders the equipped crown, aura and star steps");
            a.click("lobbyChat");
            a.click("lobbyMembers");
            await("lobby list includes both seats", () -> edt(() -> button(a, "lobbyMembers").getText().equals("대화")));
            capture(a, output.resolve("lobby-members.png"));
            edt(() -> {
                var slot = (javax.swing.JComponent) find(a.panel, "teamSlot");
                String tag = b.view().profile().tag();
                check(slot.getToolTipText().contains(LONG_NAME + tag), "full nickname and tag on teammate card");
                Component panel = find(a.panel, "lobbyRoster");
                check(panel.getAccessibleContext().getAccessibleDescription().contains(LONG_NAME), "full name in roster");
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_CLICKED, 0, 0, 40,
                        panel.getHeight() * 5 / 14, 1, false));
                var input = (JTextField) find(a.panel, "lobbyChatInput");
                check(input.getText().equals("/w " + tag + " "), "lobby selects the exact duplicate by tag");
                input.setText("");
                return null;
            });
            a.click("lobbyChat");
            capture(b, output.resolve("wardrobe-room-lobby.png"));
            a.click("ready");
            b.click("ready");
            await("v8 match confirmed for both", () -> running(a, 1) && running(b, 1)
                    && a.view().lobby().phase() == LobbySnapshot.Phase.PLAYING
                    && b.view().lobby().phase() == LobbySnapshot.Phase.PLAYING);
            await("the lobby reaches black before the dungeon card is shown",
                    () -> a.panelPixel() == 0xff000000 && edt(() -> button(a, "ready").getParent().isVisible()));
            await("both dungeon screens accept input after the reveal", () -> entered(a) && entered(b));
            await("both clients measure ping over TLS", () -> a.view().pingMillis() >= 0 && b.view().pingMillis() >= 0);
            check(a.view().outfits().equals(expectedOutfits) && b.view().outfits().equals(expectedOutfits),
                    "both clients retain the two accounts' equipped slots in game");
            for (UiClient client : List.of(a, b)) {
                edt(() -> {
                    var arena = (JComponent) find(client.panel, "gameArena");
                    client.checkVisible(arena, "gameArena");
                    check("시작방 · 문 열림".equals(arena.getAccessibleContext().getAccessibleDescription())
                            && find(client.panel, "dungeonLabel") == null, "room status belongs only to the field");
                    JLabel ping = (JLabel) find(client.panel, "pingLabel");
                    client.checkVisible(ping, "pingLabel");
                    check(ping.getText().equals("(" + client.view().pingMillis() + " ms)"), "HUD shows the measured ping in ms");
                    JButton leave = button(client, "leaveGame");
                    check(ping.getParent() == leave.getParent() && ping.getX() >= leave.getX() + leave.getWidth(),
                            "ping is at the right edge of the game HUD");
                    check(!find(client.panel, "mainVersion").getParent().isVisible()
                            && !find(client.panel, "lobbyVersion").getParent().isVisible(), "gameplay hides the lobby versions");
                    return null;
                });
            }
            DungeonLayout layout = a.view().game().game().dungeon().layout();
            for (UiClient client : List.of(a, b)) {
                check(client.view().game().game().players().stream().allMatch(p -> p.potions() == 0),
                        "both TLS clients receive the new match inventory after room sync");
            }
            check(layout != null && layout.equals(b.view().game().game().dungeon().layout())
                    && (layout.cells().size() == 6 || layout.cells().size() == 7), "both Swing clients receive the same layout");
            String first = a.view().selfPlayerId(), second = b.view().selfPlayerId();
            int firstX = playerX(a, first), secondX = playerX(b, second);
            edt(() -> {
                gameKey(a, KeyEvent.VK_D, false); gameKey(b, KeyEvent.VK_A, false);
                gameKey(a, KeyEvent.VK_RIGHT, false); gameKey(b, KeyEvent.VK_LEFT, false);
                return null;
            });
            await("both costumes move and both owners fire on both clients", () -> {
                for (UiClient client : List.of(a, b)) {
                    GameSnapshot world = client.view().game().game();
                    if (playerX(client, first) <= firstX || playerX(client, second) >= secondX
                            || world.bullets().stream().noneMatch(shot -> first.equals(shot.ownerPlayerId()))
                            || world.bullets().stream().noneMatch(shot -> second.equals(shot.ownerPlayerId()))) { return false; }
                }
                return true;
            });
            edt(() -> {
                gameKey(a, KeyEvent.VK_D, true); gameKey(b, KeyEvent.VK_A, true);
                gameKey(a, KeyEvent.VK_RIGHT, true); gameKey(b, KeyEvent.VK_LEFT, true);
                return null;
            });
            Path firstStage = output.resolve("dungeon-game.png");
            Path peerStage = output.resolve("dungeon-game-peer.png");
            capture(a, firstStage);
            capture(b, peerStage);
            for (Path screenshot : List.of(firstStage, peerStage)) {
                BufferedImage stage = ImageIO.read(screenshot.toFile());
                check(hasColour(stage, 0xffcf9a31) && hasColour(stage, 0xff397747),
                        "the stage paints yellow cloth and green shell on both clients");
                check(hasColour(stage, 0xffb882ef) && hasColour(stage, 0xff65dcd5),
                        "the stage paints both achievement effects on both clients");
            }

            System.out.println("[PASS] v8 Swing clients show the starting room, generated minimap and shared movement");
            submit(a, "list");
            await("private roster opens", () -> edt(() -> find(a.panel, "roomMembers").isVisible()));
            capture(a, output.resolve("room-members.png"));
            edt(() -> {
                Component panel = find(a.panel, "roomMembers");
                int y = (int) (panel.getHeight() * 91.0 / 140);
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_CLICKED, 0, 0, 40, y, 1, false));
                check(chatInput(a).getText().equals("/w " + b.view().profile().tag() + " "), "row selects exact duplicate by tag");
                chatInput(a).setText("/w 잘못된대상 내용");
                chatInput(a).postActionEvent();
                check(!chatInput(a).getText().isEmpty(), "malformed whisper stays in the editor");
                chatInput(a).setText("");
                chatInput(a).postActionEvent();
                return null;
            });
            submit(b, "/w " + a.view().profile().tag() + " 비밀 대화");
            await("private message visible at both ends", () -> displayedChat(a).stream().anyMatch(line -> line.contains("귓속말 받음"))
                    && displayedChat(b).stream().anyMatch(line -> line.contains("귓속말 보냄")));
            capture(a, output.resolve("whisper.png"));
            chatRoundTrip(a, b, c);
            c.click("leaveRoom");
            await("spectator returns to browser", () -> browser(c));
            edt(() -> { table(c).setRowSelectionInterval(0, 0); return null; });
            c.click("spectateRoom");
            await("third Swing client watches live match", () -> c.view().spectator() && c.view().chatEnabled()
                    && !c.view().busy() && entered(c));
            submit(c, "관전 전용");
            submit(c, "/w P1 관전자 귓속말");
            await("cross-role whisper", () -> displayedChat(a).stream().anyMatch(line -> line.contains("관전자 귓속말"))
                    && displayedChat(c).stream().anyMatch(line -> line.contains("관전 전용")));
            check(displayedChat(a).stream().noneMatch(line -> line.contains("관전 전용"))
                    && displayedChat(b).stream().noneMatch(line -> line.contains("관전")), "only the intended player hears the whisper");
            submit(c, "/list");
            await("spectator roster opens", () -> edt(() -> find(c.panel, "roomMembers").isVisible()));
            capture(c, output.resolve("spectator-members.png"));
            c.click("leaveGame");
            capture(a, output.resolve("dungeon-chat.png"));
            a.click("leaveGame");
            await("leave clears the chat input and room history", () -> browser(a)
                    && edt(() -> !chatInput(a).isVisible()) && displayedChat(a).isEmpty());
            check(edt(() -> !find(a.panel, "pingLabel").isVisible()), "leaving the game clears the ping display");
        }
    }

    private static void costumeKey(UiClient client, int key) {
        JComponent shop = (JComponent) find(client.panel, "costumeShop");
        var action = shop.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key, 0));
        check(action != null, "costume arrow key is bound");
        shop.getActionMap().get(action).actionPerformed(new ActionEvent(shop, ActionEvent.ACTION_PERFORMED, action.toString()));
    }

    private static String previewDescription(UiClient client) throws Exception {
        return edt(() -> {
            var preview = (JComponent) find(client.panel, "costumePreview");
            return java.util.Objects.toString(preview.getAccessibleContext().getAccessibleDescription(), "");
        });
    }

    private static void checkWardrobeAccount(UiClient client, String account) throws Exception {
        edt(() -> {
            var status = (JTextArea) find(client.panel, "status");
            client.checkVisible(status, "status");
            check(status.getText().startsWith(account + " · 로그인됨"), "the wardrobe preserves the login display during requests");
            return null;
        });
    }

    private static void costumeEntranceTiming() {
        var first = CostumePreview.entrancePoses(0);
        var moving = CostumePreview.entrancePoses(180_000_000L);
        var settled = CostumePreview.entrancePoses(CostumePreview.ENTRANCE_NANOS);
        check(first.frontX() == BoogiMenuArt.CENTER_X && first.rearOpacity() == 0f,
                "the first frame takes over at the lobby character position");
        check(settled.frontX() < moving.frontX() && moving.frontX() < first.frontX() && moving.rearX() < settled.rearX()
                && moving.rearOpacity() > 0f && moving.rearOpacity() < 1f, "front slides to the left while the rear is revealed");
        check(settled.rearOpacity() == 1f && settled.rearX() - settled.frontX() > 100
                && settled.equals(CostumePreview.entrancePoses(2 * CostumePreview.ENTRANCE_NANOS)),
                "the final frame keeps both sprites side by side");
        System.out.println("[PASS] wardrobe entrance starts at the lobby sprite and settles on both full-size directions");
    }

    private static boolean hasFullSizePreviewPair(BufferedImage image) {
        Rectangle front = characterBounds(image, 0, image.getWidth() / 2);
        Rectangle rear = characterBounds(image, image.getWidth() / 2, image.getWidth());
        return front.height > image.getHeight() * 0.60 && Math.abs(front.height - rear.height) < front.height / 36.0
                && rear.x - front.getMaxX() > image.getWidth() / 12.0
                && Math.abs(front.getMaxY() - rear.getMaxY()) < front.height / 36.0;
    }

    private static Rectangle characterBounds(BufferedImage image, int left, int right) {
        var bounds = new Rectangle();
        for (int y = image.getHeight() / 8; y < image.getHeight() * 7 / 8; y++) {
            for (int x = left; x < right; x++) {
                switch (image.getRGB(x, y)) {
                    case 0xff0a0f1e, 0xff404d76, 0xffa7bbd7, 0xff7796c1 -> {
                        if (bounds.isEmpty()) { bounds.setBounds(x, y, 1, 1); }
                        else { bounds.add(x + 1, y + 1); }
                    }
                    default -> { }
                }
            }
        }
        return bounds;
    }

    private static boolean hasColour(BufferedImage image, int colour) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == colour) { return true; }
            }
        }
        return false;
    }

    private static void fullRoster(Path output) throws Exception {
        var images = new BufferedImage[2];
        for (int variant = 0; variant < images.length; variant++) {
            var rows = new java.util.ArrayList<GameScreen.Member>();
            String name = variant == 0 ? LONG_NAME : LONG_NAME.substring(0, 11) + "하";
            for (int i = 0; i < 6; i++) {
                rows.add(new GameScreen.Member(i < 2 ? "P" + (i + 1) : "S" + (i - 1), name, "#ABCDEFG" + i, i));
            }
            images[variant] = new BufferedImage(394, 161, BufferedImage.TYPE_INT_RGB);
            var g = images[variant].createGraphics();
            try {
                g.setFont(RoomMenuArt.FONT.deriveFont(16f));
                MvpMemberTable.paint(g, rows, "S4", 0, 0, 394, 23);
            } finally { g.dispose(); }
        }
        for (int row = 1; row <= 6; row++) {
            boolean changed = false;
            for (int y = row * 23; y < (row + 1) * 23; y++) {
                for (int x = 0; x < 394; x++) {
                    if (images[0].getRGB(x, y) == images[1].getRGB(x, y)) { continue; }
                    check(x >= 62 && x < 220, "last letter stays in the nickname column");
                    changed = true;
                }
            }
            check(changed, "last letter visible in roster row " + row);
        }
        ImageIO.write(images[0], "png", output.resolve("full-roster.png").toFile());
    }

    private static void cancelledButtonPress() throws Exception {
        edt(() -> {
            var sheet = RoomMenuAssets.image("ui/concepts/buttons-v1/icon-motion/button-base-sheet.png");
            for (var icon : List.of(MvpPaperButton.Icon.ROOMS, MvpPaperButton.Icon.BOOK, MvpPaperButton.Icon.NONE)) {
                var sample = new RoomMenuArt.MenuButton(icon == MvpPaperButton.Icon.ROOMS ? "방 참가" : "도감", "sample", icon);
                sample.setSize(134,23);
                for (int state = 0; state < 3; state++) {
                    sample.getModel().setRollover(state == 1);
                    sample.getModel().setArmed(state == 2);
                    sample.getModel().setPressed(state == 2);
                    var image = new BufferedImage(134,23,BufferedImage.TYPE_INT_ARGB);
                    var g = image.createGraphics();
                    try { sample.paint(g); } finally { g.dispose(); }
                    for (int y = 0; y < 23; y++) {
                        for (int x = 0; x < 134; x++) {
                            if (x >= 4 && x < 100) { continue; }
                            check(image.getRGB(x,y) == sheet.getRGB(2 + 140*state + x,30+y),
                                    "all button states preserve join frame edges, shadow and hover arrow");
                        }
                    }
                }
            }
            var first = new RoomMenuArt.MenuButton("첫째", "first", MvpPaperButton.Icon.NONE);
            var second = new RoomMenuArt.MenuButton("둘째", "second", MvpPaperButton.Icon.NONE);
            first.setSize(64, 24);
            second.setSize(64, 24);
            var clicked = new ArrayList<String>();
            first.addActionListener(event -> clicked.add("first"));
            second.addActionListener(event -> clicked.add("second"));
            first.dispatchEvent(new MouseEvent(first, MouseEvent.MOUSE_PRESSED, 0,
                    InputEvent.BUTTON1_DOWN_MASK, 20, 12, 1, false, MouseEvent.BUTTON1));
            check(first.getModel().isPressed() && first.getModel().isArmed(), "mouse-down arms the first button");
            first.dispatchEvent(new MouseEvent(first, MouseEvent.MOUSE_EXITED, 0,
                    InputEvent.BUTTON1_DOWN_MASK, 70, 12, 0, false, MouseEvent.NOBUTTON));
            check(!first.getModel().isPressed() && !first.getModel().isArmed() && !first.getModel().isRollover(),
                    "dragging off clears pressed and highlighted state before release");
            first.dispatchEvent(new MouseEvent(first, MouseEvent.MOUSE_RELEASED, 0,
                    0, 70, 12, 1, false, MouseEvent.BUTTON1));
            second.doClick(0);
            check(clicked.equals(List.of("second")), "the next click does not activate or latch the cancelled button");
            return null;
        });
    }

    private static void checkButtonHighlight(BufferedImage button) {
        check(hasColour(button, 0xffe5c7a3) || hasColour(button, 0xffdc9a83),
                "dynamic buttons use the original atlas highlight");
    }

    private static void checkDefaultPortrait(UiClient client, String slot) throws Exception {
        BufferedImage card = componentImage(client, slot);
        int w = card.getWidth(), h = card.getHeight();
        BufferedImage sprite = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        edt(() -> {
            Graphics2D g = sprite.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            try { new MvpGameScreen().paintOutfitPreview(g, PlayerOutfit.DEFAULT, false, h / 2, h * 29 / 32, h / 79.0); }
            finally { g.dispose(); }
            return null;
        });
        int pixels = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int color = sprite.getRGB(x, y);
                if ((color >>> 24) != 255) { continue; }
                check(card.getRGB(x, y) == color, "the room card uses the default wardrobe sprite at the outfit scale");
                pixels++;
            }
        }
        check(pixels > 50, "compared the visible portrait");
    }

    private static BufferedImage componentImage(UiClient client, String name) throws Exception {
        return edt(() -> {
            Component component = find(client.panel, name);
            client.checkVisible(component, name);
            var image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try { component.printAll(graphics); } finally { graphics.dispose(); }
            return image;
        });
    }

    private static void gameKey(UiClient client, int key, boolean released) {
        JComponent game = (JComponent) find(client.panel, "mvpGameScreen");
        Object action = game.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, 0, released));
        game.getActionMap().get(action).actionPerformed(new ActionEvent(game, ActionEvent.ACTION_PERFORMED, action.toString()));
    }

    private static void submit(UiClient client, String text) throws Exception {
        edt(() -> {
            gameKey(client, KeyEvent.VK_ENTER, false);
            JTextField input = chatInput(client);
            input.setText(text);
            input.postActionEvent();
            check(input.getText().isEmpty(), "chat command accepted");
            return null;
        });
    }

    private static void chatRoundTrip(UiClient a, UiClient b, UiClient otherRoom) throws Exception {
        check(!a.view().roomId().equals(otherRoom.view().roomId()), "chat isolation test uses a separate room");
        List<String> sent = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            // 앞선 명단 요청과 귓속말도 같은 전송 제한을 사용한다.
            if (i > 0) { Thread.sleep(200); }
            UiClient sender = i % 2 == 0 ? a : b;
            String text = "한글 | 채팅 " + i;
            sent.add((sender == a ? "[졸업생] " : "") + sender.view().profile().nickname() + sender.view().profile().tag() + ": " + text);
            edt(() -> {
                gameKey(sender, KeyEvent.VK_ENTER, false);
                JTextField input = chatInput(sender);
                sender.checkVisible(input, "gameChatInput");
                input.setText(text);
                input.postActionEvent();
                check(input.getText().isEmpty(), "queued chat clears the compose field");
                return null;
            });
            List<String> expected = List.copyOf(sent.subList(Math.max(0, sent.size() - 4), sent.size()));
            await("both peers show the latest messages in server order",
                    () -> displayedChat(a).stream().filter(line -> line.contains("한글 | 채팅")).toList().equals(expected)
                            && displayedChat(b).stream().filter(line -> line.contains("한글 | 채팅")).toList().equals(expected));
        }
        check(otherRoom.view().stage() == RoomClientSession.Stage.LOBBY && displayedChat(otherRoom).isEmpty(),
                "the third client receives no messages from another room");
        System.out.println("[PASS] v8 room chat in both directions, Korean and delimiters, four visible messages and room isolation");
    }

    private static JTextField chatInput(UiClient client) {
        return (JTextField) find(client.panel, "gameChatInput");
    }

    private static List<String> displayedChat(UiClient client) throws Exception {
        return edt(() -> {
            JComponent footer = (JComponent) chatInput(client).getParent();
            MouseEvent point = new MouseEvent(footer, MouseEvent.MOUSE_MOVED, 0, 0, 2, 0, 0, false);
            String history = footer.getToolTipText(point);
            if (history == null) { return List.of(); }
            check(history.startsWith("<html>") && history.endsWith("</html>"), "the compact chat exposes its full recent history");
            return List.of(history.substring(6, history.length() - 7).split("<br>", -1)).stream()
                    .map(line -> line.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")).toList();
        });
    }

    private static int playerX(UiClient client, String player) throws Exception {
        return client.view().game().game().players().stream().filter(p -> p.playerId().equals(player))
                .findFirst().orElseThrow().x();
    }

    private static void flow(UiClient a, UiClient b, UiClient c, Path output) throws Exception {
        check(edt(() -> !find(a.panel, "mainVersion").getParent().isVisible()
                && !find(a.panel, "lobbyVersion").getParent().isVisible()), "login hides the lobby versions");
        capture(a, output.resolve("login.png"));
        a.authenticate(true, "first_user", "short");
        b.click("authSettings"); c.click("authSettings");
        b.click("connectionAudio");
        b.click("audioBack");
        capture(b, output.resolve("connection.png"));
        b.click("connect"); c.click("connect");
        await("three v7 connections from login and settings", () -> a.view().stage() == RoomClientSession.Stage.AUTH
                && a.view().error() && b.view().stage() == RoomClientSession.Stage.AUTH && c.view().stage() == RoomClientSession.Stage.AUTH);
        a.checkAuthError("회원가입 실패", "비밀번호");
        a.authenticate(true, "first_user", "test-password-123");
        await("signup", () -> !a.view().busy() && a.view().message().contains("가입했습니다"));
        a.authenticate(true, "first_user", "test-password-123");
        await("duplicate signup", () -> !a.view().busy() && a.view().error());
        check(a.view().message().contains("사용 중"), "duplicate account is explained");
        a.authenticate(false, "first_user", "wrong-password");
        await("wrong password", () -> !a.view().busy() && a.view().error());
        check(a.view().stage() == RoomClientSession.Stage.AUTH, "wrong password does not enter room browser");
        Thread.sleep(1100);
        a.checkAuthError("로그인 실패", "비밀번호");
        capture(a, output.resolve("login-error.png"));
        a.authenticate(false, "first_user", "test-password-123");
        await("first profile", () -> a.view().stage() == RoomClientSession.Stage.NICKNAME);
        capture(a, output.resolve("nickname.png"));
        a.firstName();
        await("first login", () -> browser(a));
        await("the lamp is on after login", () -> lampPixel(a, "startCreate") == 0xfffff2d6);
        String tag = a.view().profile().tag();
        a.click("settings"); capture(a, output.resolve("nickname-settings.png")); a.click("changeNickname");
        a.set("nickname", "  "); a.click("saveNickname");
        await("invalid nickname stays editable", () -> a.view().error());
        a.set("nickname", "새부기"); a.click("saveNickname");
        await("renamed", () -> !a.view().busy() && "새부기".equals(a.view().profile().nickname()));
        check(tag.equals(a.view().profile().tag()), "rename preserves tag");
        a.click("settingsBack");
        checkTopLeftVersion(a, "mainVersion");
        capture(a, output.resolve("main.png"));
        b.authenticate(false, "first_user", "test-password-123");
        await("duplicate login", () -> !b.view().busy() && b.view().error());
        check(b.view().message().contains("이미 로그인"), "duplicate session is explained");
        b.authenticate(true, "second_user", "test-password-123");
        await("second signup", () -> !b.view().busy() && b.view().message().contains("가입했습니다"));
        b.authenticate(false, "second_user", "test-password-123");
        c.authenticate(true, "third_user", "test-password-123");
        await("third signup", () -> !c.view().busy() && c.view().message().contains("가입했습니다"));
        c.authenticate(false, "third_user", "test-password-123");
        b.firstName(); c.firstName();
        await("room browsers", () -> browser(b) && browser(c));
        check(a.view().rooms().size() == 2, "initial rooms");
        check(edt(() -> ((JTextField) find(a.panel, "password")).getText().isEmpty()), "password cleared after login");
        a.click("startCreate"); b.click("startJoin"); c.click("startJoin");
        edt(() -> {
            b.press("refreshRooms");
            check(b.panel.session().view().busy(), "refresh button requests the room list");
            return null;
        });
        await("room list refresh", () -> browser(b) && b.view().rooms().size() == 2);
        edt(() -> {
            layout(b.panel);
            check(!roomScroll(b).getVerticalScrollBar().isVisible(), "two rooms fit without a scrollbar");
            return null;
        });
        capture(b, output.resolve("rooms.png"));
        capture(a, output.resolve("create.png"));
        System.out.println("[PASS] actual v7 GUI connect, signup, duplicate accounts/sessions and login");

        a.set("roomName", "   "); a.click("createRoom");
        check(a.view().error() && a.view().stage() == RoomClientSession.Stage.ROOMS, "blank room name rejected");
        String title = "함께 연습 | 첫 번째 방";
        b.click("roomsBack"); b.click("startCreate");
        b.set("roomName", "작성 중인 방 이름");
        a.set("roomName", title); a.click("createRoom");
        await("create and automatically join", () -> lobby(a, 1));
        String room = a.view().roomId();
        check(room.matches("R[3-9][0-9]*") && title.equals(a.view().roomName()), "server assigns room ID and preserves title");
        check(a.screen.entered == 1 && a.screen.self.equals(a.view().selfPlayerId()), "typed GameScreen enterRoom boundary");
        await("created room becomes discoverable", () -> browser(b) && b.view().rooms().stream().anyMatch(info -> info.roomId().equals(room)));
        check(edt(() -> ((JTextField) find(b.panel, "roomName")).isEnabled()
                && ((JTextField) find(b.panel, "roomName")).getText().equals("작성 중인 방 이름")), "live directory preserves in-progress room name");
        b.click("createBack"); b.click("startJoin");
        roomScrollGestures(b);
        capture(b, output.resolve("room-scrollbar.png"));
        b.set("roomSearch", "no-such-room");
        check(edt(() -> {
            layout(b.panel);
            return table(b).getRowCount() == 0 && !button(b, "joinRoom").isEnabled()
                    && !roomScroll(b).getVerticalScrollBar().isVisible();
        }), "empty search hides the scrollbar and disables join");
        capture(b, output.resolve("search-empty.png"));
        b.set("roomSearch", "연습");
        check(edt(() -> table(b).getRowCount() == 1), "Korean room-name search");
        edt(() -> { table(b).setRowSelectionInterval(0, 0); return null; });
        b.click("joinRoom");
        await("both players in created room", () -> lobby(a, 2) && lobby(b, 2));
        checkDefaultPortrait(b, "teamSlot");
        check(!a.view().selfPlayerId().equals(b.view().selfPlayerId()), "distinct player IDs");
        await("full room shown", () -> browser(c) && c.view().rooms().stream().anyMatch(info -> info.roomId().equals(room) && info.members() == 2));
        c.set("roomSearch", room);
        edt(() -> { table(c).setRowSelectionInterval(0, 0); return null; });
        check(edt(() -> !button(c, "joinRoom").isEnabled()), "full room cannot be joined from table");
        edt(() -> { c.panel.session().joinRoom(new RoomCodec.RoomInfo(room, title, 1, LobbySnapshot.Phase.WAITING)); return null; });
        await("stale room-list race", () -> !c.view().busy() && c.view().error());
        check(c.view().message().contains("가득"), "server rejects stale join and GUI stays usable");
        System.out.println("[PASS] create/auto-join, Korean search, real join, full-room UI and server rejection");

        a.click("ready");
        await("ready propagated to both clients", () -> ready(a, a.view().selfPlayerId()) && ready(b, a.view().selfPlayerId()) && !a.view().busy());
        checkTopLeftVersion(b, "lobbyVersion");
        capture(b, output.resolve("lobby.png"));
        a.click("ready");
        await("ready cancellation", () -> !ready(a, a.view().selfPlayerId()) && !ready(b, a.view().selfPlayerId()) && !a.view().busy());
        b.click("ready");
        await("second player ready", () -> ready(b, b.view().selfPlayerId()) && !b.view().busy());
        a.click("ready");
        await("two ready players start", () -> running(a, 1) && running(b, 1)
                && a.view().lobby().phase() == LobbySnapshot.Phase.PLAYING
                && b.view().lobby().phase() == LobbySnapshot.Phase.PLAYING);
        check(edt(() -> !a.screen.sink.send(new GameInput.Attack(1, 0))),
                "The controls cannot reach the server during the fade");
        await("the lobby reaches black before the game card is shown",
                () -> a.panelPixel() == 0xff000000 && edt(() -> button(a, "ready").getParent().isVisible()));
        await("both clients can play after the reveal", () -> entered(a) && entered(b));
        check(edt(() -> !button(a, "ready").isEnabled()), "ready disabled during match");
        String match = a.view().game().matchId();
        check(match.equals(b.view().game().matchId()) && a.screen.games > 0, "verified shared match reaches GameScreen");
        edt(() -> { check(a.screen.sink.send(new GameInput.Attack(1, 0)), "GameInputSink sends v7 attack"); return null; });
        await("second stub stage", () -> running(a, 2) && running(b, 2));
        edt(() -> { check(b.panel.session().sendInput(new GameInput.Attack(1, 0)), "second-stage attack"); return null; });
        await("verified stub clear", () -> terminal(a, GameSnapshot.Phase.CLEARED) && terminal(b, GameSnapshot.Phase.CLEARED)
                && a.view().lobby().phase() == LobbySnapshot.Phase.WAITING);
        check(match.equals(a.view().game().matchId()), "stage transition preserves match identity");
        check(edt(() -> !button(b, "ready").getParent().isVisible()), "victory cutscene holds the game card");
        edt(() -> {
            JComponent game = (JComponent) find(b.panel, "mvpGameScreen");
            var action = game.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
            game.getActionMap().get(action).actionPerformed(new ActionEvent(game, ActionEvent.ACTION_PERFORMED, "skip"));
            return null;
        });
        await("skipping the ending returns immediately to the ready room", () -> edt(() -> button(b, "ready").getParent().isVisible()));
        a.click("ready"); b.click("ready");
        await("restart", () -> running(a, 1) && running(b, 1) && !match.equals(a.view().game().matchId())
                && a.view().lobby().phase() == LobbySnapshot.Phase.PLAYING);
        b.click("leaveRoom");
        await("leave cancels only current room", () -> browser(b) && lobby(a, 1) && terminal(a, GameSnapshot.Phase.ABORTED));
        check(!entered(a) && !entered(b) && a.panelPixel() != 0xff000000,
                "Leaving during the fade cancels the pending game card and clears the blackout");
        check(a.screen.entered == 1, "match restart does not re-enter screen");
        System.out.println("[PASS] ready/cancel, two-player start, verified snapshots/input boundary, stub clear/restart and leave cancellation");

        edt(() -> { a.panel.disconnect(); return null; });
        await("disconnect clears membership", () -> a.view().stage() == RoomClientSession.Stage.DISCONNECTED);
        check(a.screen.left == 1 && a.view().lobby() == null && a.view().game() == null, "disconnect clears game screen and state");
        b.set("roomSearch", "");
        await("empty created room removed", () -> browser(b) && b.view().rooms().stream().noneMatch(info -> info.roomId().equals(room)));
        a.click("authSettings");
        edt(() -> { a.press("connect"); a.press("disconnect"); a.press("connect"); return null; });
        await("cancelled connection cannot overwrite reconnect", () -> a.view().stage() == RoomClientSession.Stage.AUTH && !a.view().busy());
        a.authenticate(false, "first_user", "test-password-123");
        await("account can log in after disconnect", () -> browser(a));
        a.click("startJoin");
        capture(a, output.resolve("reconnected.png"));
        System.out.println("[PASS] empty-room cleanup, immediate connection cancellation, reconnect and session release");

        long idleStart = System.nanoTime();
        while (System.nanoTime() - idleStart < TimeUnit.SECONDS.toNanos(31)) {
            check(c.view().stage() != RoomClientSession.Stage.DISCONNECTED, "idle v7 GUI remains connected");
            Thread.sleep(100);
        }
        check(c.view().stage() == RoomClientSession.Stage.ROOMS, "v7 heartbeat survives server read timeout");
        System.out.println("[PASS] idle v7 GUI heartbeat stays connected beyond 30-second read timeout");
        a.click("roomsBack"); a.click("settings");
        capture(a, output.resolve("settings.png"));
        a.click("settingsBack");
        check(browser(a), "settings back preserves the signed-in session");
        a.click("settings"); a.click("settingsDisconnect");
        check(a.view().stage() == RoomClientSession.Stage.DISCONNECTED && !a.view().error(),
                "settings disconnect returns to login and clears the session");
        await("the lamp turns off after disconnect", () -> lampPixel(a, "username") == 0xff53566a);
        capture(a, output.resolve("settings-disconnected.png"));
        System.out.println("[PASS] menu and settings navigation, return and disconnect");
    }

    private static void hitboxSetting() throws Exception {
        var node = java.util.prefs.Preferences.userRoot().node("NetworkGame/test/hitboxes-" + java.util.UUID.randomUUID());
        try {
            edt(() -> {
                var option = new HitboxOption();
                option.restore(node);
                var screen = new ProbeScreen();
                var panel = new RoomClientPanel("127.0.0.1", 5000, "", screen, RoomCodec.DUNGEON_VERSION, new ClientAudio(), option);
                var toggle = (JButton) find(panel, "toggleHitboxes");
                check(!toggle.isSelected() && !screen.hitboxes, "disabling by default");
                toggle.doClick(0);
                check(toggle.getText().contains("켜짐") && screen.hitboxes, "settings applies hitboxes to the game screen");
                var restored = new HitboxOption();
                restored.restore(node);
                check(restored.enabled(), "next client restores the saved choice");
                toggle.doClick(0);
                restored.restore(node);
                check(!restored.enabled() && !screen.hitboxes && !toggle.isSelected(), "disabling is saved and applied");
                return null;
            });
        } finally { node.removeNode(); }
    }

    private static void audioLevels() throws Exception {
        edt(() -> {
            var panel = new RoomClientPanel("127.0.0.1", 5000, "", null);
            var lower = (JButton) find(panel, "musicLess");
            var raise = (JButton) find(panel, "musicMore");
            var music = (JLabel) find(panel, "musicValue");
            var effects = (JLabel) find(panel, "effectsValue");
            check(music.getText().equals("60%") && effects.getText().equals("80%"), "initial volume");
            for (int i = 0; i < 11; i++) { lower.doClick(0); }
            check(music.getText().equals("0%") && !lower.isEnabled(), "mute lower bound");
            for (int i = 0; i < 11; i++) { raise.doClick(0); }
            check(music.getText().equals("100%") && !raise.isEnabled() && effects.getText().equals("80%"),
                    "full volume upper bound and independent effects level");
            lower.getActionMap().get("less").actionPerformed(new ActionEvent(lower, 0, "left"));
            check(music.getText().equals("90%"), "keyboard adjusts the same control");
            for (var size : List.of(new java.awt.Dimension(1120, 672), new java.awt.Dimension(960, 540))) {
                panel.setSize(size); layout(panel);
                check(music.getWidth() >= music.getFontMetrics(music.getFont()).stringWidth("100%")
                        && lower.getX() + lower.getWidth() <= music.getX()
                        && music.getX() + music.getWidth() <= raise.getX(), "percent and arrows fit at " + size);
            }
            return null;
        });
    }

    private static void openingTitle() throws Exception {
        edt(() -> {
            var panel = new RoomClientPanel("127.0.0.1", 5000, "", null);
            for (var size : List.of(new java.awt.Dimension(1120, 672), new java.awt.Dimension(960, 540))) {
                panel.setSize(size); layout(panel);
                var target = panel.entryTitleBounds(panel);
                var center = RoomTitleEntry.position(size.width, size.height, target, 0);
                var middle = RoomTitleEntry.position(size.width, size.height, target, 0.5);
                var end = RoomTitleEntry.position(size.width, size.height, target, 1);
                check(center.getCenterX() == size.width / 2.0 && center.getCenterY() == size.height / 2.0, "first title is centered");
                check(end.getBounds().equals(target) && middle.x > target.x && middle.x < center.x, "title lands on the actual scene");
                var frame = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
                var g = frame.createGraphics();
                RoomTitleArt.paint(g, center.x, center.y, center.width, center.height, 0); g.dispose();
                int painted = 0;
                for (int y = 0; y < size.height; y += 3) { for (int x = 0; x < size.width; x += 3) {
                    if ((frame.getRGB(x, y) & 0xffffff) != 0) { check(center.contains(x, y), "black surround"); painted++; }
                } }
                check(painted > 1000, "native wordmark on black");
            }
            return null;
        });
    }

    private static void menuLayers() throws java.io.IOException {
        BufferedImage dark = dungeonArt(RoomMenuArt.Lamp.OFF, BoogiMenuArt.FORWARD);
        BufferedImage dim = dungeonArt(RoomMenuArt.Lamp.DIM, BoogiMenuArt.FORWARD);
        BufferedImage lit = dungeonArt(RoomMenuArt.Lamp.ON, BoogiMenuArt.FORWARD);
        String entrance = "ui/concepts/scene-layers-v1/entrance/";
        check(dark.getRGB(419, 80) == menuAsset(entrance + "lamp-off.png").getRGB(16, 80)
                && dim.getRGB(419, 80) == menuAsset(entrance + "lamp-dim.png").getRGB(16, 80)
                && lit.getRGB(419, 80) == menuAsset(entrance + "lamp-on.png").getRGB(16, 80),
                "The runtime renders the three original lamp sprites");
        int darkWall = dark.getRGB(419, 108) >>> 16 & 255;
        int dimWall = dim.getRGB(419, 108) >>> 16 & 255;
        int litWall = lit.getRGB(419, 108) >>> 16 & 255;
        check(darkWall < dimWall && dimWall < litWall, "The original glow brightens in three steps");

        BufferedImage sprite = menuAsset("sprites/pixel-grid-v2/boogi-idle-64.png");
        BufferedImage original = dungeonArt(RoomMenuArt.Lamp.ON, new BoogiMenuArt.Gaze(-1, -1));
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int pixel = sprite.getRGB(x, y);
                if (pixel >>> 24 == 255) {
                    check(original.getRGB(364 + x * 2, 148 + y * 2) == pixel, "The menu uses the original 64px Boogi sprite");
                }
            }
        }
        BoogiMenuArt.Gaze right = BoogiMenuArt.lookAt(550, 202);
        BoogiMenuArt.Gaze left = BoogiMenuArt.lookAt(0, 202);
        BoogiMenuArt.Gaze up = BoogiMenuArt.lookAt(432, 0);
        BoogiMenuArt.Gaze down = BoogiMenuArt.lookAt(432, 314);
        check(right.x() == 1 && left.x() == -1 && up.y() == -1 && down.y() == 1,
                "Both eyes still follow the pointer in all four directions");
        for (int y : new int[] {0, 202, 314}) {
            for (int x : new int[] {0, 432, 558}) {
                checkEyeMargin(dungeonArt(RoomMenuArt.Lamp.ON, BoogiMenuArt.lookAt(x, y)), sprite);
            }
        }
        checkEyeMargin(lit, sprite);
        System.out.println("[PASS] original lamp and Boogi art with a one-pixel eye margin");
    }

    private static void checkEyeMargin(BufferedImage scene, BufferedImage sprite) {
        int darkEye = sprite.getRGB(27, 27);
        for (int eye : new int[] {27, 41}) {
            int highlight = sprite.getRGB(eye - 1, 26);
            int count = 0;
            for (int y = 25; y <= 29; y++) {
                for (int x = eye - 2; x <= eye + 2; x++) {
                    if (scene.getRGB(364 + x * 2, 148 + y * 2) != highlight || sprite.getRGB(x, y) != darkEye) {
                        continue;
                    }
                    count++;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int pixel = sprite.getRGB(x + dx, y + dy);
                            boolean oldHighlight = x + dx == eye - 1 && y + dy == 26;
                            check(pixel == darkEye || oldHighlight, "A dark pixel surrounds the highlight on every side");
                        }
                    }
                }
            }
            check(count == 1, "Each eye contains one moving highlight");
        }
    }

    private static void lampFlicker() {
        long ms = 1_000_000L;
        long first = new Random(17).nextLong(5_000, 11_001) * ms;
        var lamp = new RoomMenuArt.LampAnimation(0, new Random(17));
        check(lamp.frame(0) == RoomMenuArt.Lamp.OFF, "The lamp is off before login");
        lamp.setOn(true, 0);
        check(lamp.frame(190 * ms - 1) == RoomMenuArt.Lamp.DIM && lamp.frame(190 * ms) == RoomMenuArt.Lamp.ON,
                "Turning on still uses the dim sprite for 190ms");
        check(lamp.frame(first - 1) == RoomMenuArt.Lamp.ON && lamp.frame(first) == RoomMenuArt.Lamp.DIM
                && lamp.frame(first + 140 * ms) == RoomMenuArt.Lamp.ON, "The flicker briefly dips to the dim sprite");
        lamp.setOn(false, first + 140 * ms);
        check(lamp.frame(first + 20_000 * ms) == RoomMenuArt.Lamp.OFF, "An unlit lamp does not flicker");
        System.out.println("[PASS] the lit lamp flickers briefly and stays off after disconnect");
    }

    private static BufferedImage menuAsset(String path) throws java.io.IOException {
        try (var input = RoomMenuArt.class.getResourceAsStream("/assets/" + path)) {
            if (input == null) { throw new AssertionError("Missing bundled asset: " + path); }
            return ImageIO.read(input);
        }
    }

    private static BufferedImage dungeonArt(RoomMenuArt.Lamp lamp, BoogiMenuArt.Gaze gaze) {
        BufferedImage image = new BufferedImage(558, 314, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            RoomMenuArt.paintDungeon(graphics, lamp, gaze);
        }
        finally { graphics.dispose(); }
        return image;
    }

    private static void codec() {
        var player = new GameSnapshot.Player("P1", 100, 120, 70, 100, 10, 2);
        var game = new GameSnapshot(4, GameSnapshot.Phase.RUNNING, 1, List.of(player), List.of(), List.of());
        var snap = new VerifiedSnapshot(1, "R1", "1".repeat(32), "mvp", 1, "0".repeat(64), game);
        String modern = RoomCodec.snapshot(snap, true);
        check(RoomCodec.snapshot(modern).game().players().getFirst().potions() == 2, "inventory snapshot round trip");
        check(RoomCodec.snapshot(RoomCodec.snapshot(snap)).game().players().getFirst().potions() == -1, "legacy snapshot shape");
        rejects(() -> RoomCodec.snapshot(modern.replace("70,100,2", "70,100,-1")));
        for (GameInput input : List.of(new GameInput.BuyPotion(), new GameInput.UsePotion())) {
            check(((RoomCodec.Input) RoomCodec.request(RoomCodec.input(1, snap, input))).input().equals(input), "potion input round trip");
        }
        check(((RoomCodec.Sync) RoomCodec.request("SYNC_ITEMS|1|R1")).inventory()
                && !((RoomCodec.Sync) RoomCodec.request("SYNC_REQUEST|1|R1")).inventory(), "optional item sync");
        String title = "<html>한글|,; 방</html>";
        var room = new RoomCodec.RoomInfo("R3", title, 1, LobbySnapshot.Phase.WAITING);
        check(RoomCodec.roomList(RoomCodec.roomList(List.of(room))).equals(List.of(room)), "delimiter-safe room names");
        rejects(() -> RoomCodec.request("CREATE_ROOM|1|" + RoomCodec.base64("\n방".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        rejects(() -> RoomCodec.roomName("가".repeat(33)));
        rejects(() -> RoomCodec.roomList("R3,1,WAITING,@@@"));
        List<RoomCodec.RoomInfo> maximum = java.util.stream.IntStream.rangeClosed(1, RoomCodec.MAX_ROOMS)
                .mapToObj(id -> new RoomCodec.RoomInfo("R" + id, "가".repeat(32), 2, LobbySnapshot.Phase.PLAYING)).toList();
        check(NetworkSecurity.validFrame(RoomCodec.result(Long.MAX_VALUE, "OK", RoomCodec.roomList(maximum))), "maximum directory fits frame limit");
        System.out.println("[PASS] room-title codec, malformed names and maximum-size directory");
        String chat = "|한글 😀".repeat(30);
        check(RoomCodec.request(RoomCodec.chatFrame("1", "R3", chat)).equals(new RoomCodec.Chat(1, "R3", chat)),
                "chat preserves Unicode and protocol delimiters");
        rejects(() -> RoomCodec.chatFrame("1", "R3", "   "));
        rejects(() -> RoomCodec.chatFrame("1", "R3", "가".repeat(GameProtocol.MAX_CHAT_CHARS + 1)));
        rejects(() -> RoomCodec.request("ROOM_CHAT|1|R3|" + RoomCodec.base64(new byte[] {10})));
        System.out.println("[PASS] bounded room-chat codec and malformed text rejection");
    }

    private static boolean browser(UiClient client) throws Exception {
        RoomClientSession.View view = client.view();
        return view.stage() == RoomClientSession.Stage.ROOMS && !view.busy();
    }
    private static boolean lobby(UiClient client, int size) throws Exception {
        RoomClientSession.View view = client.view();
        return view.stage() == RoomClientSession.Stage.LOBBY && !view.busy() && view.lobby() != null && view.lobby().members().size() == size;
    }
    private static boolean ready(UiClient client, String player) throws Exception {
        return client.view().lobby().members().stream().anyMatch(member -> member.playerId().equals(player) && member.ready());
    }
    private static boolean running(UiClient client, int stage) throws Exception {
        RoomClientSession.View view = client.view();
        return !view.busy() && view.game() != null && view.game().game().phase() == GameSnapshot.Phase.RUNNING && view.game().game().stageId() == stage;
    }
    private static boolean terminal(UiClient client, GameSnapshot.Phase phase) throws Exception {
        return client.view().game() != null && client.view().game().game().phase() == phase;
    }
    private static boolean entered(UiClient client) throws Exception { return edt(client.panel::acceptsGameInput); }
    private static JTable table(UiClient client) { return (JTable) find(client.panel, "roomTable"); }
    private static JScrollPane roomScroll(UiClient client) { return (JScrollPane) table(client).getParent().getParent(); }

    private static void roomScrollGestures(UiClient client) throws Exception {
        edt(() -> {
            layout(client.panel);
            var scroll = roomScroll(client);
            var bar = scroll.getVerticalScrollBar();
            check(table(client).getRowCount() == 3 && bar.isVisible(), "an extra room displays the scrollbar");
            scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, 0, 0, 8, 8, 0, false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
            check(bar.getValue() + bar.getVisibleAmount() == bar.getMaximum(), "the wheel reaches the last room");
            bar.setValue(0);
            int x = bar.getWidth() / 2, start = bar.getHeight() / 4, end = bar.getHeight() - 1;
            bar.dispatchEvent(new MouseEvent(bar, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    x, start, 1, false, MouseEvent.BUTTON1));
            bar.dispatchEvent(new MouseEvent(bar, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    x, end, 0, false, MouseEvent.NOBUTTON));
            bar.dispatchEvent(new MouseEvent(bar, MouseEvent.MOUSE_RELEASED, 0, 0, x, end, 1, false, MouseEvent.BUTTON1));
            check(bar.getValue() + bar.getVisibleAmount() == bar.getMaximum(), "dragging the thumb reaches the last room");
            return null;
        });
    }

    private static JButton button(UiClient client, String name) { return (JButton) find(client.panel, name); }
    private static Component find(Container root, String name) {
        for (Component component : root.getComponents()) {
            if (name.equals(component.getName())) { return component; }
            if (component instanceof Container child) {
                Component found = find(child, name);
                if (found != null) { return found; }
            }
        }
        return null;
    }
    private static void await(String label, Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) { if (condition.call()) { return; } Thread.sleep(20); }
        throw new AssertionError("Timed out: " + label);
    }
    private static <T> T edt(Callable<T> callable) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) { return callable.call(); }
        FutureTask<T> task = new FutureTask<>(callable);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
    private static int lampPixel(UiClient client, String controlName) throws Exception {
        return edt(() -> {
            Component page = find(client.panel, controlName).getParent();
            layout(client.panel);
            double scale = Math.min(page.getWidth() / 558.0, page.getHeight() / 314.0);
            int x = (int) Math.round((page.getWidth() - 558 * scale) / 2 + 419.5 * scale);
            int y = (int) Math.round((page.getHeight() - 314 * scale) / 2 + 80.5 * scale);
            BufferedImage pixel = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = pixel.createGraphics();
            try { graphics.translate(-x, -y); page.printAll(graphics); }
            finally { graphics.dispose(); }
            return pixel.getRGB(0, 0);
        });
    }
    private static void capture(UiClient client, Path path) throws Exception {
        edt(() -> {
            layout(client.panel);
            BufferedImage image = new BufferedImage(client.panel.getWidth(), client.panel.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            client.panel.printAll(graphics);
            graphics.dispose();
            ImageIO.write(image, "png", path.toFile());
            return null;
        });
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Malformed room data accepted");
    }

    private static void checkTopLeftVersion(UiClient client, String name) throws Exception {
        edt(() -> {
            var version = (JLabel) find(client.panel, name);
            client.checkVisible(version, name);
            check(version.getText().equals("V" + GameClient.APP_VERSION) && java.awt.Color.WHITE.equals(version.getForeground())
                    && version.getX() < 40 && version.getY() < 32, "the white client version is at the lobby's top left");
            return null;
        });
    }
    private static void check(boolean valid, String label) { if (!valid) { throw new AssertionError(label); } }

    private static final class UiClient implements AutoCloseable {
        private final RoomClientPanel panel;
        private final JFrame frame;
        private final ProbeScreen screen = new ProbeScreen();
        private UiClient(Fixture fixture, String name, boolean probe) throws Exception {
            this(fixture, name, probe, fixture.server.fingerprint());
        }
        private UiClient(Fixture fixture, String name, boolean probe, String fingerprint) throws Exception {
            this(fixture, name, probe, fingerprint, null);
        }
        private UiClient(Fixture fixture, String name, boolean probe, String fingerprint, GameScreen override) throws Exception {
            frame = edt(() -> {
                if (GraphicsEnvironment.isHeadless()) { return null; }
                return probe || override != null ? new JFrame("Network Game · 검증 " + name)
                        : GameClient.createRoomWindow("127.0.0.1", fixture.server.port(), fingerprint, fixture.server.version());
            });
            if (frame != null && !probe && override == null) {
                edt(() -> { frame.setTitle("Network Game · 검증 " + name); frame.setVisible(true); return null; });
                await("opening title hands off to the menu", () -> edt(() -> !frame.getGlassPane().isVisible()
                        && frame.getContentPane().getComponentCount() > 0));
                panel = edt(() -> (RoomClientPanel) frame.getContentPane().getComponent(0));
                return;
            }
            panel = edt(() -> {
                RoomClientPanel result = new RoomClientPanel("127.0.0.1", fixture.server.port(), fingerprint,
                                override != null ? override : probe ? screen : new MvpGameScreen(), fixture.server.version());
                if (frame != null) {
                    frame.add(result);
                    frame.setTitle("Network Game · 검증 " + name);
                    frame.pack();
                    frame.setLocationByPlatform(true);
                    frame.setVisible(true);
                } else { result.setSize(result.getPreferredSize()); layout(result); }
                return result;
            });
        }
        private RoomClientSession.View view() throws Exception { return edt(() -> panel.session().view()); }
        private int panelPixel() throws Exception {
            return edt(() -> {
                BufferedImage pixel = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = pixel.createGraphics();
                try { graphics.translate(-300, -200); panel.printAll(graphics); }
                finally { graphics.dispose(); }
                return pixel.getRGB(0, 0);
            });
        }
        private void set(String name, String value) throws Exception {
            edt(() -> {
                JTextField field = (JTextField) find(panel, name);
                checkVisible(field, name);
                field.setText(value);
                return null;
            });
        }
        private void click(String name) throws Exception { edt(() -> { press(name); return null; }); }
        private void press(String name) {
            JButton control = button(this, name);
            checkVisible(control, name);
            check(control.isEnabled(), name + " is enabled");
            control.doClick(0);
        }
        private void checkVisible(Component component, String name) {
            check(component != null, name + " exists");
            for (Component parent = component; parent != panel; parent = parent.getParent()) {
                check(parent != null && parent.isVisible(), name + " is on the active card");
            }
            layout(panel);
            Rectangle bounds = SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), panel);
            check(!bounds.isEmpty() && panel.getVisibleRect().contains(bounds), name + " fits inside the client");
        }
        private void authenticate(boolean signup, String username, String password) throws Exception {
            set("username", username); set("password", password); click(signup ? "signup" : "login");
        }
        private void firstName() throws Exception { firstName("상상부기"); }
        private void firstName(String name) throws Exception {
            await("nickname required", () -> view().stage() == RoomClientSession.Stage.NICKNAME && !view().busy());
            check(view().profile().nickname() == null, "no initial nickname");
            set("nickname", name);
            click("saveNickname");
        }
        private void checkAuthError(String title, String detail) throws Exception {
            edt(() -> {
                JLabel notice = (JLabel) find(panel, "authNotice");
                JTextArea status = (JTextArea) find(panel, "status");
                checkVisible(notice, "authNotice");
                check(notice.getText().equals(title) && status.getText().contains(detail), "login error stays visible with detail");
                return null;
            });
        }
        @Override public void close() {
            try { edt(() -> { panel.disconnect(); if (frame != null) { frame.dispose(); } return null; }); }
            catch (Exception e) { throw new AssertionError("UI cleanup failed", e); }
        }
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component component : container.getComponents()) { if (component instanceof Container child) { layout(child); } }
    }
    private static final class DelayedTeammateScreen implements GameScreen {
        private final MvpGameScreen screen = new MvpGameScreen();
        private final CompletableFuture<Void> teammateReady = new CompletableFuture<>();

        @Override public JComponent component() { return screen.component(); }
        @Override public boolean placeRoomAction(JComponent action) { return screen.placeRoomAction(action); }
        @Override public void enterRoom(String id, GameInputSink input) { screen.enterRoom(id, input); }
        @Override public void showLobby(LobbySnapshot lobby) { screen.showLobby(lobby); }
        @Override public void showGame(VerifiedSnapshot game) { screen.showGame(game); }
        @Override public void enableChat(java.util.function.Predicate<String> send) { screen.enableChat(send); }
        @Override public void showMembers(List<Member> members) { screen.showMembers(members); }
        @Override public void showWhisper(String caption, String text) { screen.showWhisper(caption, text); }
        @Override public void showNames(java.util.Map<String, String> names) { screen.showNames(names); }
        @Override public void showChat(String id, String caption, String message) { screen.showChat(id, caption, message); }
        @Override public void showOutfits(Map<String, PlayerOutfit> outfits) { screen.showOutfits(outfits); }
        @Override public void showMatchGold(long gold) { screen.showMatchGold(gold); }
        @Override public void showPing(long millis) { screen.showPing(millis); }
        @Override public int resultAnimationMillisRemaining() { return screen.resultAnimationMillisRemaining(); }
        @Override public void leaveRoom() { screen.leaveRoom(); }
        @Override public CompletableFuture<Void> prepareOutfit(PlayerOutfit outfit) {
            var frames = screen.prepareOutfit(outfit);
            return outfit.crown() && outfit.body().shell() == PlayerOutfit.Shell.BLACK
                    ? frames.thenCompose(ignored -> teammateReady) : frames;
        }
        @Override public void paintOutfitPreview(Graphics2D g, PlayerOutfit outfit, boolean rear, int x, int feet, double scale) {
            screen.paintOutfitPreview(g, outfit, rear, x, feet, scale);
        }
    }

    private static final class ProbeScreen implements GameScreen {
        private boolean hitboxes;
        @Override public void showHitboxes(boolean enabled) { hitboxes = enabled; }
        private final JPanel component = new JPanel();
        private int entered;
        private int left;
        private int games;
        private String self;
        private GameInputSink sink;
        private ProbeScreen() { component.setOpaque(false); component.setMaximumSize(new java.awt.Dimension(0, 0)); }
        @Override public JComponent component() { return component; }
        @Override public void enterRoom(String id, GameInputSink input) { check(SwingUtilities.isEventDispatchThread(), "screen EDT"); entered++; self = id; sink = input; }
        @Override public void showLobby(LobbySnapshot lobby) { check(SwingUtilities.isEventDispatchThread(), "lobby EDT"); }
        @Override public void showGame(VerifiedSnapshot view) { check(SwingUtilities.isEventDispatchThread(), "game EDT"); games++; }
        @Override public void leaveRoom() { check(SwingUtilities.isEventDispatchThread(), "leave EDT"); left++; sink = null; }
    }
    private record WardrobeGate(CountDownLatch read, CountDownLatch release) {
        WardrobeGate() { this(new CountDownLatch(1), new CountDownLatch(1)); }
    }

    private static final class ShopTestStore implements MatchStore {
        @Override public Codex codex(String account) {
            var entries = new java.util.HashMap<String,Codex.Count>();
            entries.put("cat", new Codex.Count(7,0));
            entries.put("vscode", new Codex.Count(3,1));
            for (var item : MvpItemCatalog.all().subList(0,5)) { entries.put(item.id, new Codex.Count(2,0)); }
            return new Codex(entries);
        }
        private final Map<String,Honors> honors = new java.util.HashMap<>();
        @Override public Honors honors(String account) { return honors.getOrDefault(account, Honors.NONE); }
        @Override public boolean equipHonors(String account, Honors value) {
            if (!value.unlocked(codex(account), achievements(account))) { return false; }
            honors.put(account, value);
            return true;
        }
        private final java.util.Map<String, Wardrobe> wardrobes = new java.util.HashMap<>();
        private final AtomicReference<WardrobeGate> delayWardrobe = new AtomicReference<>();
        private String firstAccount;
        @Override public Achievements achievements(String account) {
            if (firstAccount == null) { firstAccount = account; }
            return firstAccount.equals(account) ? new Achievements(5, 25, 1, 10, 15) : Achievements.EMPTY;
        }
        @Override public Wardrobe wardrobe(String account) {
            var gate = delayWardrobe.getAndSet(null);
            if (gate != null) {
                gate.read().countDown();
                try { check(gate.release().await(5, TimeUnit.SECONDS), "wardrobe read released by the test"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
            }
            return wardrobes.getOrDefault(account, Wardrobe.EMPTY);
        }
        @Override public Wardrobe change(String account, Item item, Change change) {
            Wardrobe before = wardrobe(account);
            var owned = new java.util.HashSet<>(before.owned());
            if (change == Change.BUY && item.unlocked(achievements(account))) { owned.add(item); }
            if (!owned.contains(item)) { return before; }
            PlayerOutfit previous = before.equipped();
            boolean on = change != Change.REMOVE;
            var rewards = new PlayerOutfit.Rewards(
                    item == Item.GOLDEN_PAPER ? on : previous.rewards().goldenPaper(),
                    item == Item.VIOLET_AURA ? on : previous.rewards().violetAura(),
                    item == Item.STAR_STEPS ? on : previous.rewards().starSteps());
            var body = item == Item.BLACK_SHELL
                    ? new PlayerOutfit.Body(previous.hoodie(), on ? PlayerOutfit.Shell.BLACK : PlayerOutfit.Shell.BASIC)
                    : previous.body();
            var outfit = new PlayerOutfit(item == Item.CROWN ? on : previous.crown(), body, rewards);
            wardrobes.put(account, new Wardrobe(owned, outfit));
            return wardrobe(account);
        }
        @Override public Wardrobe selectStyle(String account, PlayerOutfit.Body style) {
            Wardrobe before = wardrobe(account);
            var owned = new java.util.HashSet<>(before.owned());
            if (style.hoodie() == PlayerOutfit.Hoodie.MINT) { owned.add(Item.HOODIE); }
            if (style.shell() == PlayerOutfit.Shell.BLACK && !owned.contains(Item.BLACK_SHELL)) {
                if (!Item.BLACK_SHELL.unlocked(achievements(account))) { return before; }
                owned.add(Item.BLACK_SHELL);
            }
            var outfit = new PlayerOutfit(before.equipped().crown(), style, before.equipped().rewards());
            wardrobes.put(account, new Wardrobe(owned, outfit));
            return wardrobe(account);
        }
        @Override public void save(VerifiedSnapshot snapshot, List<MatchLedger.Entry> events,
                java.util.Map<String, String> accounts, List<RewardGrant> rewards) { }
        @Override public void abort(String matchId, String reason) { }
    }

    private static final class Fixture implements AutoCloseable {
        private final GameServer server;
        private final Thread thread;
        private Fixture(Path output) throws Exception {
            this(output, new RoomService<>(new AuthService(new MemoryUserStore()), new StubGameModule(), StubGameModule.PLAN));
        }
        private Fixture(Path output, RoomService<?> rooms) throws Exception {
            Files.createDirectories(output);
            server = new GameServer("127.0.0.1", 0, 8, output.resolve("identity"), rooms);
            thread = new Thread(() -> {
                try { server.serve(); } catch (java.io.IOException e) { throw new AssertionError(e); }
            }, "RoomClientTestServer");
            thread.start();
        }
        @Override public void close() {
            server.close();
            try { thread.join(5000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
}
