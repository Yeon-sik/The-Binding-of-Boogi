import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import javax.swing.JOptionPane;

/** Windows test launcher. The bundled client can start even when GitHub is unavailable. */
public final class DevClientLauncher {
    private static final String JAR = "network-game.jar";
    private static final String MANIFEST = "client-build.properties";
    private static final String REPOSITORY = "github.com/Yeon-sik/Network-Game";
    private static final String ARTIFACT = "game-client";
    private static final List<String> CONNECTION_PROPERTIES = List.of(
            "networkgame.host", "networkgame.port", "networkgame.fingerprint");

    private DevClientLauncher() {}

    record Build(String runId, String commit) {
        Build {
            if (!runId.matches("[1-9][0-9]*") || !commit.matches("[a-f0-9]{40}")) {
                throw new IllegalArgumentException("Invalid GitHub Actions build metadata");
            }
        }
    }

    interface BuildSource {
        Build latest() throws IOException, InterruptedException;
        void download(Build build, Path destination) throws IOException, InterruptedException;
    }

    public static void main(String[] args) {
        try {
            Path launcher = Path.of(DevClientLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path bundled = launcher.getParent().resolve("client-base").resolve(JAR);
            String localAppData = System.getenv("LOCALAPPDATA");
            Path cache = (localAppData == null ? Path.of(System.getProperty("user.home")) : Path.of(localAppData))
                    .resolve("NetworkGame").resolve("dev-client");
            Path client = selectClient(cache, bundled, new GitHubBuilds(cache));
            List<String> command = new ArrayList<>();
            command.add(Path.of(System.getProperty("java.home"), "bin", "javaw.exe").toString());
            command.add("-Dfile.encoding=UTF-8");
            command.add("-Xmx256m");
            for (String property : CONNECTION_PROPERTIES) {
                String value = System.getProperty(property);
                if (value != null) { command.add("-D" + property + "=" + value); }
            }
            command.addAll(List.of("-cp", client.toString(), "GameClient"));
            command.addAll(List.of(args));
            new ProcessBuilder(command).directory(launcher.getParent().toFile()).start();
        } catch (Exception failure) {
            JOptionPane.showMessageDialog(null, "게임을 시작할 수 없습니다.\n" + failure.getMessage(),
                    "Network Game 개발용 런처", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    static Path selectClient(Path cache, Path bundled, BuildSource source) {
        Path current = cache.resolve("current");
        Path installed = installedClient(cache, current);
        try {
            Files.createDirectories(cache);
            try (var channel = FileChannel.open(cache.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 var lock = channel.tryLock()) {
                if (lock == null) { return installed == null ? bundled : installed; }
                installed = installedClient(cache, current);
                Build latest = source.latest();
                if (installed != null && installed.getParent().getFileName().toString().startsWith(latest.commit() + "-")) {
                    writeStatus(cache, "Running GitHub Actions build " + latest.commit());
                    return installed;
                }
                Path version = install(cache, current, source, latest);
                writeStatus(cache, "Running GitHub Actions build " + latest.commit());
                return version;
            }
        } catch (IOException | IllegalArgumentException failure) {
            writeStatus(cache, "Using the previous or bundled client. " + failure.getMessage());
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            writeStatus(cache, "Update interrupted. Using the previous or bundled client.");
        }
        return installed == null ? bundled : installed;
    }

    private static Path installedClient(Path cache, Path current) {
        try {
            String folder = Files.readString(current).strip();
            if (folder.matches("[a-f0-9]{40}-[a-f0-9-]{36}")) {
                Path version = cache.resolve(folder);
                return verifiedJar(version, folder.substring(0, 40));
            }
        } catch (IOException | IllegalArgumentException failure) {
            // An incomplete or damaged cache can be rebuilt from GitHub.
        }
        return null;
    }

    private static Path install(Path cache, Path current, BuildSource source, Build build)
            throws IOException, InterruptedException {
        Path download = Files.createTempDirectory(cache, "download-");
        try {
            source.download(build, download);
            verifiedJar(download, build.commit());
            String folder = build.commit() + "-" + UUID.randomUUID();
            Path version = Files.move(download, cache.resolve(folder));
            Path pointer = Files.createTempFile(cache, "current-", ".tmp");
            try {
                Files.writeString(pointer, folder);
                try {
                    Files.move(pointer, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException failure) {
                    Files.move(pointer, current, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(pointer);
            }
            return version.resolve(JAR);
        } finally {
            Files.deleteIfExists(download.resolve(MANIFEST));
            Files.deleteIfExists(download.resolve(JAR));
            Files.deleteIfExists(download);
        }
    }

    private static Path verifiedJar(Path directory, String commit) throws IOException {
        Properties manifest = new Properties();
        try (var input = Files.newInputStream(directory.resolve(MANIFEST))) { manifest.load(input); }
        if (!commit.equals(manifest.getProperty("commit"))) { throw new IOException("The build commit does not match GitHub Actions."); }

        Path jar = directory.resolve(JAR);
        try (var input = new DigestInputStream(Files.newInputStream(jar), MessageDigest.getInstance("SHA-256"))) {
            // The manifest and JAR come from the authenticated workflow artifact.
            input.transferTo(OutputStream.nullOutputStream());
            if (!HexFormat.of().formatHex(input.getMessageDigest().digest()).equals(manifest.getProperty("sha256"))) {
                throw new IOException("The client JAR checksum does not match the build manifest.");
            }
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
        try (JarFile archive = new JarFile(jar.toFile())) {
            if (archive.getJarEntry("GameClient.class") == null) { throw new IOException("The JAR is missing its client entry point."); }
        }
        return jar;
    }

    private static void writeStatus(Path cache, String message) {
        try { Files.writeString(cache.resolve("last-update.txt"), message + System.lineSeparator()); }
        catch (IOException ignored) { /* The installed or bundled client remains available. */ }
    }

    private record GitHubBuilds(Path cache) implements BuildSource {
        @Override public Build latest() throws IOException, InterruptedException {
            String result = run(10, "run", "list", "--workflow", "client-dev.yml", "--branch", "main",
                    "--event", "push", "--status", "success", "--limit", "1", "--json", "databaseId,headSha",
                    "--jq", ".[0] | select(. != null) | [.databaseId, .headSha] | @tsv").strip();
            if (result.isEmpty()) { throw new IOException("No successful main build is available yet."); }
            String[] fields = result.split("\\s+");
            if (fields.length != 2) { throw new IOException("Unexpected GitHub Actions build metadata."); }
            return new Build(fields[0], fields[1]);
        }

        @Override public void download(Build build, Path destination) throws IOException, InterruptedException {
            run(45, "run", "download", build.runId(), "--name", ARTIFACT, "--dir", destination.toString());
        }

        private String run(int timeoutSeconds, String... arguments) throws IOException, InterruptedException {
            Path output = Files.createTempFile(cache, "gh-", ".txt");
            try {
                List<String> command = new ArrayList<>(List.of("gh.exe"));
                command.addAll(List.of(arguments));
                command.addAll(List.of("--repo", REPOSITORY));
                ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(output.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD);
                builder.environment().put("GH_PROMPT_DISABLED", "1");
                builder.environment().put("GH_NO_UPDATE_NOTIFIER", "1");
                Process process = builder.start();
                try {
                    if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) { throw new IOException("GitHub CLI timed out."); }
                    if (process.exitValue() != 0) {
                        throw new IOException("GitHub CLI could not retrieve the build. Check gh auth status and repository access.");
                    }
                    return Files.readString(output);
                } finally {
                    if (process.isAlive()) { process.destroyForcibly(); }
                }
            } finally {
                Files.deleteIfExists(output);
            }
        }
    }
}
