import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

public final class DevClientLauncherTest {
    private static final String FIRST = "a".repeat(40);
    private static final String SECOND = "b".repeat(40);

    private DevClientLauncherTest() {}

    private static void packagedSounds() throws Exception {
        var mixer = new ClientAudio.Mixer();
        byte[] block = new byte[ClientAudio.FRAMES * 4];
        for (var cue : MvpSound.values()) {
            mixer.render(1 << cue.ordinal(), null, 80, 0, block);
            check(!java.util.Arrays.equals(block, new byte[block.length]), "audible packaged effect " + cue);
            for (int i = 0; i < 75; i++) { mixer.render(0, null, 80, 0, block); }
            check(java.util.Arrays.equals(block, new byte[block.length]), "one-shot effect ends " + cue);
        }
        for (var scene : ClientAudio.Track.values()) {
            short[] song = ClientAudio.load(scene.file);
            check(song.length >= 90 * ClientAudio.RATE * 2, "long-form arrangement " + scene);
            for (int channel = 0; channel < 2; channel++) {
                check(Math.abs(song[channel] - song[song.length - 2 + channel]) < 1600, "continuous loop edge " + scene);
            }
            int sample = 0;
            byte[] opening = null;
            // Render beyond the loop seam. Compare both channels to the distributed master once the fade settles.
            for (int i = 0; i < song.length / (ClientAudio.FRAMES * 2) + 3; i++) {
                mixer.render(0, scene, 0, 60, block);
                if (i == 54) { opening = block.clone(); }
                for (int j = 0; j < block.length; j += 2) {
                    int actual = (short) ((block[j] & 255) | (block[j + 1] << 8));
                    if (i > 50 && actual != Math.round(song[sample] * 0.60f)) {
                        throw new AssertionError("Broken loop or restarted track " + scene);
                    }
                    sample = (sample + 1) % song.length;
                }
            }
            for (int i = 0; i < 60; i++) { mixer.render(0, null, 0, 60, block); }
            for (int i = 0; i <= 54; i++) { mixer.render(0, scene, 0, 60, block); }
            check(!java.util.Arrays.equals(block, opening), "a returning scene resumes its own score " + scene);
        }
        for (int i = 0; i < 60; i++) { mixer.render(0, null, 0, 60, block); }
        check(java.util.Arrays.equals(block, new byte[block.length]), "scene fades to silence");
        mixer.render(1 << MvpSound.HIT.ordinal(), ClientAudio.Track.DUNGEON, 0, 0, block);
        check(java.util.Arrays.equals(block, new byte[block.length]), "both channels mute together");
        mixer.render(1 << MvpSound.HIT.ordinal(), ClientAudio.Track.DUNGEON, 80, 0, block);
        check(!java.util.Arrays.equals(block, new byte[block.length]), "effects audible with music muted");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--live-update")) {
            var build = new DevClientLauncher.GitHubBuilds(Path.of(args[1])).latest();
            System.out.println(build.runId() + "\t" + build.commit());
            return;
        }
        Path bundled = Path.of(args[0]).toAbsolutePath();
        Path cache = Path.of(args[1]);
        latestBuildLookup();
        packagedSounds();
        SwingUtilities.invokeAndWait(() -> new RoomClientPanel("127.0.0.1", 5000, "", new MvpGameScreen()));
        if (DevClientLauncherTest.class.getClassLoader().getResource("GameServer.class") != null) {
            throw new AssertionError("Server code is present on the packaged client classpath");
        }

        var source = new FakeGitHub(bundled);
        var stages = new ArrayList<DevClientLauncher.Step>();
        var issues = new ArrayList<String>();
        var updates = new ArrayList<DevClientLauncher.Update>();
        var progress = new DevClientLauncher.Progress(update -> {
            updates.add(update);
            if (update.state() == DevClientLauncher.TaskState.ACTIVE) { stages.add(update.step()); }
            if (update.problem() != null) { issues.add(update.step().label + " " + update.problem()); }
        });
        source.offline = true;
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(bundled), "first launch offline uses bundled client");
        check(issues.getLast().contains("최신 버전 확인 Offline") && issues.getLast().contains("동봉 버전"), "offline reason and fallback shown");

        source.offline = false;
        stages.clear();
        Path first = DevClientLauncher.selectClient(cache, bundled, source, progress);
        check(!first.equals(bundled) && Files.isRegularFile(first), "first update installs verified JAR");
        check(stages.equals(List.of(DevClientLauncher.Step.CHECK, DevClientLauncher.Step.DOWNLOAD, DevClientLauncher.Step.VERIFY)),
                "download and verification follow the actual update");
        stages.clear();
        updates.clear();
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(first) && source.downloads == 1,
                "same commit reuses local client");
        check(stages.equals(List.of(DevClientLauncher.Step.CHECK, DevClientLauncher.Step.VERIFY)), "cache skips the download step");
        check(updates.contains(new DevClientLauncher.Update(DevClientLauncher.Step.DOWNLOAD, DevClientLauncher.TaskState.SKIPPED, null))
                && updates.contains(new DevClientLauncher.Update(DevClientLauncher.Step.VERIFY, DevClientLauncher.TaskState.COMPLETE, null)),
                "a cached build distinguishes skipped download from completed verification");

        source.commit = SECOND;
        source.downloadFails = true;
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(first) && issues.getLast().startsWith("다운로드")
                && issues.getLast().contains("저장된 버전"), "download error preserves installed version");
        source.downloadFails = false;
        source.corrupt = true;
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(first) && issues.getLast().startsWith("파일 검증")
                && issues.getLast().contains("SHA-256"), "checksum issue identifies the stage and retains current update");
        source.corrupt = false;
        Path second = DevClientLauncher.selectClient(cache, bundled, source, progress);
        check(!second.equals(first) && Files.isRegularFile(first) && Files.isRegularFile(second),
                "new version keeps the previous JAR available to a running game");
        source.offline = true;
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(second), "offline launch uses the latest verified client");
        Files.writeString(second, "corrupt cached file");
        check(DevClientLauncher.selectClient(cache, bundled, source, progress).equals(bundled), "damaged cache is never executed");
        source.offline = false;
        Path repaired = DevClientLauncher.selectClient(cache, bundled, source, progress);
        check(!repaired.equals(second) && Files.mismatch(repaired, bundled) == -1, "damaged cache can be replaced");
        check(DevClientLauncher.githubError(4, "").contains("로그인") && DevClientLauncher.githubError(1, "HTTP 403").contains("권한")
                && DevClientLauncher.githubError(1, "no artifacts found").contains("다운로드 파일")
                && DevClientLauncher.githubError(1, "dial tcp: no such host").contains("네트워크"), "specific GitHub errors");
        SwingUtilities.invokeAndWait(() -> checkScreen(cache));
        System.out.println("PASS: startup stages, Korean errors, screen, client JAR, cache reuse, checksum rejection, offline fallback and repair");
    }

    private static void latestBuildLookup() throws Exception {
        var calls = new ArrayList<String>();
        var recent = DevClientLauncher.latestBuild(parameters -> {
            calls.add(parameters);
            return "42\t" + SECOND + "\n";
        });
        check(calls.equals(List.of("per_page=100")) && recent.equals(new DevClientLauncher.Build("42", SECOND)),
                "a recent successful publication wins without querying the stale server filter");
        calls.clear();
        var older = DevClientLauncher.latestBuild(parameters -> {
            calls.add(parameters);
            return calls.size() == 1 ? "" : "3\t" + FIRST;
        });
        check(calls.equals(List.of("per_page=100", "branch=main&event=push&status=success&per_page=1"))
                && older.equals(new DevClientLauncher.Build("3", FIRST)), "look beyond a page full of unrelated runs");
        try {
            DevClientLauncher.latestBuild(parameters -> "");
            throw new AssertionError("a missing successful main push must not select another build");
        } catch (IOException expected) { check(expected.getMessage().contains("main"), "identify the missing main build"); }
    }

    private static void checkScreen(Path output) {
        var screen = new LauncherScreen();
        screen.setSize(screen.getPreferredSize());
        screen.doLayout();
        screen.showStep(new DevClientLauncher.Update(DevClientLauncher.Step.CHECK, DevClientLauncher.TaskState.COMPLETE, null));
        screen.showStep(new DevClientLauncher.Update(DevClientLauncher.Step.DOWNLOAD, DevClientLauncher.TaskState.SKIPPED, null));
        screen.showStep(new DevClientLauncher.Update(DevClientLauncher.Step.VERIFY, DevClientLauncher.TaskState.ACTIVE, null));
        var labels = java.util.Arrays.stream(screen.getComponents()).filter(javax.swing.JLabel.class::isInstance)
                .map(javax.swing.JLabel.class::cast).toList();
        check(labels.stream().anyMatch(l -> l.getText().equals("최신 버전 확인") && l.getForeground().equals(new Color(181, 227, 131)))
                && labels.stream().anyMatch(l -> l.getText().equals("다운로드") && l.getForeground().equals(new Color(94, 94, 94)))
                && labels.stream().anyMatch(l -> l.getText().equals("파일 검증") && l.getForeground().equals(Color.WHITE)),
                "completed, skipped, active labels have distinct colours");
        saveScreen(screen, output.resolve("download.png"));
        screen.failed(DevClientLauncher.Step.START, "게임 파일이 없습니다.");
        var error = java.util.Arrays.stream(screen.getComponents()).filter(JTextArea.class::isInstance)
                .map(JTextArea.class::cast).findFirst().orElseThrow();
        check(error.getText().contains("게임 시작") && error.getText().contains("게임 파일이 없습니다")
                && error.getForeground().equals(new Color(255, 107, 107)), "red launch error names the stage and cause");
        check(screen.getBackground().equals(Color.BLACK) && error.getFont().getFontName().contains("Galmuri"), "project font and black background");
        saveScreen(screen, output.resolve("error.png"));
    }

    private static void saveScreen(LauncherScreen screen, Path path) {
        var image = new BufferedImage(screen.getWidth(), screen.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try { screen.printAll(graphics); ImageIO.write(image, "png", path.toFile()); }
        catch (IOException failure) { throw new AssertionError(failure); }
        finally { graphics.dispose(); }
    }

    private static void check(boolean result, String message) {
        if (!result) { throw new AssertionError(message); }
    }

    private static final class FakeGitHub implements DevClientLauncher.BuildSource {
        private final Path jar;
        private final String hash;
        private String commit = FIRST;
        private boolean offline;
        private boolean downloadFails;
        private boolean corrupt;
        private int downloads;

        FakeGitHub(Path jar) throws Exception {
            this.jar = jar;
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        }

        @Override public DevClientLauncher.Build latest() throws IOException {
            if (offline) { throw new IOException("Offline"); }
            return new DevClientLauncher.Build(commit.equals(FIRST) ? "1" : "2", commit);
        }

        @Override public void download(DevClientLauncher.Build build, Path destination) throws IOException {
            downloads++;
            if (downloadFails) { throw new IOException("다운로드 파일이 없습니다."); }
            Files.copy(jar, destination.resolve("network-game.jar"));
            if (corrupt) { Files.writeString(destination.resolve("network-game.jar"), "invalid JAR"); }
            Files.writeString(destination.resolve("client-build.properties"), "commit=" + build.commit() + "\nsha256=" + hash + "\n");
        }
    }
}
