import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Runs against the SHA-256 embedded in the packaged launcher. */
class ReleaseClientVerification {
    public static void main(String[] args) throws IOException {
        Path app = Path.of(args[0]);
        Path validJar = ReleaseClientLauncher.verifyBundledClient(app);
        Path fixture = Files.createTempDirectory("boogi-release-test-");
        Path clientBase = fixture.resolve("client-base");
        Path damagedJar = clientBase.resolve("network-game.jar");
        try {
            Files.createDirectory(clientBase);
            expectRejection(fixture, "missing game JAR");
            Files.copy(validJar, damagedJar);
            Files.write(damagedJar, new byte[] { 0 }, StandardOpenOption.APPEND);
            expectRejection(fixture, "changed game JAR");
        } finally {
            Files.deleteIfExists(damagedJar);
            Files.deleteIfExists(clientBase);
            Files.deleteIfExists(fixture);
        }
        System.out.println("Release verification accepts the bundled game and rejects missing or changed files.");
    }

    private static void expectRejection(Path app, String description) {
        try {
            ReleaseClientLauncher.verifyBundledClient(app);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Verification accepted a " + description);
    }
}
