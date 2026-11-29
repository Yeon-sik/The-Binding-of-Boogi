import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.swing.SwingUtilities;

public final class DevClientLauncherTest {
    private static final String FIRST = "a".repeat(40);
    private static final String SECOND = "b".repeat(40);

    private DevClientLauncherTest() {}

    public static void main(String[] args) throws Exception {
        Path bundled = Path.of(args[0]).toAbsolutePath();
        Path cache = Path.of(args[1]);
        SwingUtilities.invokeAndWait(() -> new RoomClientPanel("127.0.0.1", 5000, "", new MvpGameScreen()));
        if (DevClientLauncherTest.class.getClassLoader().getResource("GameServer.class") != null) {
            throw new AssertionError("Server code is present on the packaged client classpath");
        }

        var source = new FakeGitHub(bundled);
        source.offline = true;
        check(DevClientLauncher.selectClient(cache, bundled, source).equals(bundled), "first launch offline uses bundled client");

        source.offline = false;
        Path first = DevClientLauncher.selectClient(cache, bundled, source);
        check(!first.equals(bundled) && Files.isRegularFile(first), "first update installs verified JAR");
        check(DevClientLauncher.selectClient(cache, bundled, source).equals(first) && source.downloads == 1,
                "same commit reuses local client");

        source.commit = SECOND;
        source.corrupt = true;
        check(DevClientLauncher.selectClient(cache, bundled, source).equals(first), "checksum failure retains current update");
        source.corrupt = false;
        Path second = DevClientLauncher.selectClient(cache, bundled, source);
        check(!second.equals(first) && Files.isRegularFile(first) && Files.isRegularFile(second),
                "new version keeps the previous JAR available to a running game");
        source.offline = true;
        check(DevClientLauncher.selectClient(cache, bundled, source).equals(second), "offline launch uses the latest verified client");
        Files.writeString(second, "corrupt cached file");
        check(DevClientLauncher.selectClient(cache, bundled, source).equals(bundled), "damaged cache is never executed");
        source.offline = false;
        Path repaired = DevClientLauncher.selectClient(cache, bundled, source);
        check(!repaired.equals(second) && Files.mismatch(repaired, bundled) == -1, "damaged cache can be replaced");
        System.out.println("PASS: client JAR, install, no duplicate download, checksum rejection, offline startup, cache repair");
    }

    private static void check(boolean result, String message) {
        if (!result) { throw new AssertionError(message); }
    }

    private static final class FakeGitHub implements DevClientLauncher.BuildSource {
        private final Path jar;
        private final String hash;
        private String commit = FIRST;
        private boolean offline;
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
            Files.copy(jar, destination.resolve("network-game.jar"));
            if (corrupt) { Files.writeString(destination.resolve("network-game.jar"), "invalid JAR"); }
            Files.writeString(destination.resolve("client-build.properties"), "commit=" + build.commit() + "\nsha256=" + hash + "\n");
        }
    }
}
