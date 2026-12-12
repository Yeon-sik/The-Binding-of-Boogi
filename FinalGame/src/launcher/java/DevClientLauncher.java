import java.io.IOException;
import java.io.OutputStream;
import java.awt.EventQueue;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;
import java.util.jar.JarFile;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Windows test launcher. The bundled client can start even when GitHub is unavailable. */
public final class DevClientLauncher {
    private static final String JAR = "network-game.jar";
    private static final String MANIFEST = "client-build.properties";
    private static final String REPOSITORY = "Yeon-sik/The-Binding-of-Boogi";
    private static final String ARTIFACT = "game-client";
    private DevClientLauncher() {}

    enum Step {
        CHECK("최신 버전 확인"), DOWNLOAD("다운로드"), VERIFY("파일 검증"), START("게임 시작");

        final String label;
        // 업데이트 단계의 표시 문구를 보관한다.
        Step(String label) { this.label = label; }
    }

    enum TaskState { PENDING, ACTIVE, COMPLETE, SKIPPED, FAILED }
    record Update(Step step, TaskState state, String problem, int downloadPercent) {
        // 다운로드 비율이 없는 단계 갱신을 만든다.
        Update(Step step, TaskState state, String problem) { this(step, state, problem, -1); }
    }

    static final class Progress {
        private final Consumer<Update> display;
        private Step step = Step.CHECK;
        private long lastErrorAt;
        private int downloadPercent;

        // 업데이트 진행 상태를 화면으로 전달할 콜백을 저장한다.
        Progress(Consumer<Update> display) { this.display = display; }

        // 새 단계로 넘어가고 다운로드 진행률을 초기화한다.
        void begin(Step next) {
            step = next;
            downloadPercent = -1;
            mark(step, TaskState.ACTIVE);
        }

        // 지정한 단계의 상태를 화면에 전달한다.
        void mark(Step target, TaskState state) {
            int percent = target == Step.DOWNLOAD && state == TaskState.COMPLETE ? 100 : -1;
            display.accept(new Update(target, state, null, percent));
        }

        // 다운로드 진행률이 늘었을 때 화면에 알린다.
        void downloaded(int percent) {
            if (percent <= downloadPercent) { return; }
            downloadPercent = percent;
            display.accept(new Update(Step.DOWNLOAD, TaskState.ACTIVE, null, percent));
        }

        // 실패 사유를 표시하고 실패 시간을 기록한다.
        void problem(String reason) {
            display.accept(new Update(step, TaskState.FAILED, reason));
            lastErrorAt = System.nanoTime();
        }
    }

    record Build(String runId, String commit) {
        // GitHub 실행 번호와 커밋 해시 형식을 검사한다.
        Build {
            if (!runId.matches("[1-9][0-9]*") || !commit.matches("[a-f0-9]{40}")) {
                throw new IllegalArgumentException("GitHub가 보낸 빌드 번호나 커밋 값이 올바르지 않습니다.");
            }
        }
    }

    interface BuildSource {
        // 사용할 최신 클라이언트 빌드를 찾는다.
        Build latest() throws IOException, InterruptedException;
        // 클라이언트 빌드를 내려받으며 진행률을 보고한다.
        void download(Build build, Path destination, IntConsumer percent) throws IOException, InterruptedException;
    }

    // 콘솔 모드나 Swing 화면에서 클라이언트 런처를 시작한다.
    public static void main(String[] args) {
        if (List.of(args).contains("--console")) { run(args, null); return; }
        EventQueue.invokeLater(() -> {
            var screen = new LauncherScreen();
            var window = screen.open();
            var worker = new Thread(() -> run(args, screen), "client-update");
            window.addWindowListener(new WindowAdapter() {
                // 런처 창을 닫으면 업데이트 작업을 중단한다.
                @Override public void windowClosing(WindowEvent event) { worker.interrupt(); }
            });
            worker.start();
        });
    }

    // 클라이언트를 선택해 실행하고 진행 상태를 화면에 반영한다.
    private static void run(String[] args, LauncherScreen screen) {
        var progress = new Progress(update -> {
            if (screen != null) { EventQueue.invokeLater(() -> screen.showStep(update)); }
        });
        Path cache = null;
        try {
            Path launcher = Path.of(DevClientLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path bundled = launcher.getParent().resolve("client-base").resolve(JAR);
            String localAppData = System.getenv("LOCALAPPDATA");
            cache = (localAppData == null ? Path.of(System.getProperty("user.home")) : Path.of(localAppData))
                    .resolve("NetworkGame").resolve("dev-client");
            Path client = selectClient(cache, bundled, new GitHubBuilds(cache), progress);
            progress.begin(Step.START);
            if (screen != null && progress.lastErrorAt != 0) {
                TimeUnit.NANOSECONDS.sleep(TimeUnit.SECONDS.toNanos(3) - (System.nanoTime() - progress.lastErrorAt));
            }
            GameLaunch.start(launcher, client, args, screen == null ? null : screen.windowBounds());
            progress.mark(Step.START, TaskState.COMPLETE);
            if (screen != null) { EventQueue.invokeLater(screen::close); }
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            String message = reason(failure);
            if (cache != null) { writeStatus(cache, progress.step.label + " 오류 · " + message); }
            if (screen == null) { System.err.println(message); System.exit(1); }
            else { EventQueue.invokeLater(() -> screen.failed(progress.step, message)); }
        }
    }

    // 캐시 잠금을 잡고 최신 빌드의 설치 여부를 확인한다.
    static Path selectClient(Path cache, Path bundled, BuildSource source, Progress progress) throws InterruptedException {
        progress.begin(Step.CHECK);
        Path current = cache.resolve("current");
        try {
            Files.createDirectories(cache);
            try (var channel = FileChannel.open(cache.resolve("update.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 var lock = channel.tryLock()) {
                if (lock == null) {
                    progress.mark(Step.CHECK, TaskState.SKIPPED);
                    return localClient(cache, bundled, progress, null);
                }
                Build latest = source.latest();
                progress.mark(Step.CHECK, TaskState.COMPLETE);
                Path installed = currentVersion(cache);
                if (installed != null && installed.getFileName().toString().startsWith(latest.commit() + "-")) {
                    progress.mark(Step.DOWNLOAD, TaskState.SKIPPED);
                    progress.begin(Step.VERIFY);
                    try {
                        Path jar = verifiedJar(installed, latest.commit());
                        progress.mark(Step.VERIFY, TaskState.COMPLETE);
                        writeStatus(cache, "Running GitHub Actions build " + latest.commit());
                        return jar;
                    } catch (IOException | IllegalArgumentException damage) {
                        progress.problem("저장된 버전을 다시 받습니다. " + reason(damage));
                    }
                }
                Path version = install(cache, current, source, latest, progress);
                writeStatus(cache, "Running GitHub Actions build " + latest.commit());
                return version;
            }
        } catch (IOException | IllegalArgumentException failure) {
            return localClient(cache, bundled, progress, reason(failure));
        }
    }

    // 현재 설치 버전을 가리키는 캐시 경로를 읽는다.
    private static Path currentVersion(Path cache) {
        try {
            String folder = Files.readString(cache.resolve("current")).strip();
            if (folder.matches("[a-f0-9]{40}-[a-f0-9-]{36}")) {
                return cache.resolve(folder);
            }
        } catch (IOException | IllegalArgumentException failure) {
            // An incomplete or damaged cache can be rebuilt from GitHub.
        }
        return null;
    }

    // 업데이트가 어려우면 캐시 또는 번들 클라이언트를 선택한다.
    private static Path localClient(Path cache, Path bundled, Progress progress, String problem) {
        Path version = currentVersion(cache);
        Path client = bundled;
        Step failedAt = progress.step;
        if (failedAt == Step.CHECK) { progress.mark(Step.DOWNLOAD, TaskState.SKIPPED); }
        String verificationProblem = null;
        if (version != null) {
            if (failedAt != Step.VERIFY) { progress.mark(Step.VERIFY, TaskState.ACTIVE); }
            try { client = verifiedJar(version, version.getFileName().toString().substring(0, 40)); }
            catch (IOException | IllegalArgumentException damage) {
                verificationProblem = "저장된 버전 검증 실패. " + reason(damage);
            }
            if (failedAt != Step.VERIFY) {
                progress.mark(Step.VERIFY, verificationProblem == null ? TaskState.COMPLETE : TaskState.FAILED);
            }
        } else if (failedAt != Step.VERIFY) {
            progress.mark(Step.VERIFY, TaskState.SKIPPED);
        }
        if (verificationProblem != null) {
            if (problem == null) { progress.step = Step.VERIFY; }
            problem = problem == null ? verificationProblem : problem + " " + verificationProblem;
        }
        if (problem != null) {
            String message = problem + (client.equals(bundled) ? " 동봉 버전으로 시작합니다." : " 저장된 버전으로 시작합니다.");
            progress.problem(message);
            writeStatus(cache, progress.step.label + " 오류 · " + message);
        }
        return client;
    }

    // 빌드를 임시 폴더에 내려받아 검증한 뒤 현재 버전으로 지정한다.
    private static Path install(Path cache, Path current, BuildSource source, Build build, Progress progress)
            throws IOException, InterruptedException {
        progress.begin(Step.DOWNLOAD);
        Path download = Files.createTempDirectory(cache, "download-");
        try {
            source.download(build, download, progress::downloaded);
            progress.mark(Step.DOWNLOAD, TaskState.COMPLETE);
            progress.begin(Step.VERIFY);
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
            progress.mark(Step.VERIFY, TaskState.COMPLETE);
            return version.resolve(JAR);
        } finally {
            Files.deleteIfExists(download.resolve(MANIFEST));
            Files.deleteIfExists(download.resolve(JAR));
            Files.deleteIfExists(download);
        }
    }

    // 빌드 매니페스트와 체크섬을 확인해 실행할 JAR를 찾는다.
    private static Path verifiedJar(Path directory, String commit) throws IOException {
        Properties manifest = new Properties();
        try (var input = Files.newInputStream(directory.resolve(MANIFEST))) { manifest.load(input); }
        if (!commit.equals(manifest.getProperty("commit"))) { throw new IOException("파일에 기록된 빌드 버전이 GitHub 버전과 다릅니다."); }

        Path jar = directory.resolve(JAR);
        try (var input = new DigestInputStream(Files.newInputStream(jar), MessageDigest.getInstance("SHA-256"))) {
            // The manifest and JAR come from the authenticated workflow artifact.
            input.transferTo(OutputStream.nullOutputStream());
            if (!HexFormat.of().formatHex(input.getMessageDigest().digest()).equals(manifest.getProperty("sha256"))) {
                throw new IOException("게임 파일의 SHA-256 값이 배포본과 다릅니다.");
            }
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
        try (JarFile archive = new JarFile(jar.toFile())) {
            if (archive.getJarEntry("GameClient.class") == null) { throw new IOException("게임 파일에 GameClient 실행 클래스가 없습니다."); }
        }
        return jar;
    }

    // 업데이트 예외를 사용자에게 보여 줄 메시지로 바꾼다.
    static String reason(Exception failure) {
        if (failure instanceof NoSuchFileException missing) {
            return "필요한 파일이 없습니다 (" + Path.of(missing.getFile()).getFileName() + ").";
        }
        if (failure instanceof AccessDeniedException) { return "게임 파일을 읽거나 저장할 권한이 없습니다."; }
        if (failure instanceof ZipException) { return "게임 파일의 압축 구조가 손상되었습니다."; }
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    // 최근 업데이트 결과를 캐시에 기록한다.
    private static void writeStatus(Path cache, String message) {
        try { Files.writeString(cache.resolve("last-update.txt"), message + System.lineSeparator()); }
        catch (IOException ignored) { /* The installed or bundled client remains available. */ }
    }

    interface RunsQuery {
        // 지정한 조건으로 GitHub 워크플로 실행을 조회한다.
        String find(String parameters) throws IOException, InterruptedException;
    }

    // 최신 게시용 클라이언트 빌드의 실행 번호와 커밋을 찾는다.
    static Build latestBuild(RunsQuery query) throws IOException, InterruptedException {
        String result = query.find("per_page=100").strip();
        if (result.isEmpty()) {
            // A busy PR queue can fill the recent page before the last successful publication.
            result = query.find("branch=main&event=push&status=success&per_page=1").strip();
        }
        if (result.isEmpty()) { throw new IOException("GitHub에 성공한 main 빌드가 없습니다."); }
        String[] fields = result.split("\\s+");
        if (fields.length != 2) { throw new IOException("GitHub 응답에서 빌드 번호와 커밋을 읽을 수 없습니다."); }
        return new Build(fields[0], fields[1]);
    }

    record GitHubBuilds(Path cache) implements BuildSource {
        private static final String SELECT_BUILD = ".workflow_runs | map(select(.event == \"push\" and .head_branch == \"main\""
                + " and .conclusion == \"success\")) | max_by(.run_number) | select(. != null) | [.id, .head_sha] | @tsv";
        private static final String SELECT_ARTIFACT = ".artifacts | map(select(.expired == false))"
                + " | max_by(.id) | select(. != null) | [.id, (.size_in_bytes // 0)] | @tsv";
        private static final String API = "repos/" + REPOSITORY + "/actions/";

        // GitHub Actions에서 최신 배포 대상 빌드를 조회한다.
        @Override public Build latest() throws IOException, InterruptedException {
            return latestBuild(parameters -> query(API + "workflows/client-dev.yml/runs?" + parameters, SELECT_BUILD));
        }

        // GitHub 빌드의 배포 아티팩트를 다운로드하고 진행률을 알린다.
        @Override public void download(Build build, Path destination, IntConsumer percent)
                throws IOException, InterruptedException {
            String result = query(API + "runs/" + build.runId() + "/artifacts?name=" + ARTIFACT, SELECT_ARTIFACT).strip();
            if (result.isEmpty()) { throw new IOException("이 빌드의 다운로드 파일이 없거나 보관 기간이 끝났습니다."); }
            String[] fields = result.split("\\s+");
            if (fields.length != 2 || !fields[0].matches("[1-9][0-9]*")) {
                throw new IOException("GitHub 응답에서 다운로드 파일 번호를 읽을 수 없습니다.");
            }
            long total = Long.parseLong(fields[1]);
            Path archive = Files.createTempFile(cache, "artifact-", ".zip");
            try {
                LongConsumer bytesReceived = null;
                if (total > 0) {
                    bytesReceived = bytes -> percent.accept((int) Math.min(99, bytes * 100.0 / total));
                    bytesReceived.accept(0);
                }
                // gh streams the compressed artifact to disk using its existing login and network settings.
                run(90, archive, bytesReceived, "api", "--hostname", "github.com", API + "artifacts/" + fields[0] + "/zip");
                if (total > 0 && Files.size(archive) != total) {
                    throw new IOException("받은 다운로드 파일의 크기가 GitHub에 기록된 크기와 다릅니다.");
                }
                try (var zip = new ZipFile(archive.toFile())) {
                    for (String name : List.of(MANIFEST, JAR)) {
                        var entry = zip.getEntry(name);
                        if (entry == null || entry.isDirectory()) { continue; }
                        try (var input = zip.getInputStream(entry)) { Files.copy(input, destination.resolve(name)); }
                    }
                }
            } finally { Files.deleteIfExists(archive); }
        }

        // GitHub CLI로 API를 조회하고 필터링한 응답을 읽는다.
        private String query(String endpoint, String filter) throws IOException, InterruptedException {
            Path output = Files.createTempFile(cache, "gh-", ".txt");
            try {
                // Windows argv parsing would otherwise remove the quotes around jq string literals.
                run(45, output, null, "api", "--hostname", "github.com", endpoint, "--jq", filter.replace("\"", "\\\""));
                return Files.readString(output);
            } finally { Files.deleteIfExists(output); }
        }

        // GitHub CLI 프로세스를 실행하고 진척도, 시간 제한, 오류를 처리한다.
        private void run(int timeoutSeconds, Path output, LongConsumer bytesReceived, String... arguments)
                throws IOException, InterruptedException {
            Path errors = output.resolveSibling(output.getFileName() + ".err");
            try {
                List<String> command = new ArrayList<>(List.of("gh.exe"));
                command.addAll(List.of(arguments));
                ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(output.toFile())
                        .redirectError(errors.toFile());
                builder.environment().put("GH_PROMPT_DISABLED", "1");
                builder.environment().put("GH_NO_UPDATE_NOTIFIER", "1");
                Process process;
                try { process = builder.start(); }
                catch (IOException failure) {
                    throw new IOException("GitHub CLI(gh.exe)를 실행할 수 없습니다. 설치와 실행 경로를 확인하세요.", failure);
                }
                try {
                    long started = System.nanoTime();
                    while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                        if (System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(timeoutSeconds)) {
                            throw new IOException("GitHub 응답이 " + timeoutSeconds + "초 안에 도착하지 않았습니다.");
                        }
                        if (bytesReceived != null) { bytesReceived.accept(Files.size(output)); }
                    }
                    if (process.exitValue() != 0) {
                        throw new IOException(githubError(process.exitValue(), Files.readString(errors)));
                    }
                } finally {
                    if (process.isAlive()) { process.destroyForcibly().waitFor(); }
                }
            } finally {
                Files.deleteIfExists(errors);
            }
        }
    }

    // GitHub CLI 실패 원인을 사용자용 문구로 바꾼다.
    static String githubError(int code, String diagnostic) {
        String lower = diagnostic.toLowerCase(Locale.ROOT);
        if (code == 4 || lower.contains("gh auth login") || lower.contains("bad credentials") || lower.contains("http 401")) {
            return "GitHub 로그인이 필요합니다. gh auth login으로 로그인하세요.";
        }
        if (lower.contains("rate limit")) { return "GitHub API 요청 한도에 도달했습니다."; }
        if (lower.contains("http 403") || lower.contains("forbidden")) { return "GitHub가 저장소 읽기 권한을 거부했습니다."; }
        if (lower.contains("http 404")) { return "GitHub에서 저장소나 빌드를 찾을 수 없습니다. 저장소 읽기 권한을 확인하세요."; }
        if (lower.contains("no artifacts") || lower.contains("artifact") && lower.contains("expired")) {
            return "이 빌드의 다운로드 파일이 없거나 보관 기간이 끝났습니다.";
        }
        if (lower.contains("no such host") || lower.contains("could not resolve") || lower.contains("error connecting")
                || lower.contains("connection refused") || lower.contains("dial tcp") || lower.contains("timed out")) {
            return "GitHub 서버에 연결할 수 없습니다. 네트워크 연결을 확인하세요.";
        }
        String detail = diagnostic.lines().map(String::strip).filter(line -> !line.isEmpty()).findFirst().orElse("");
        if (detail.length() > 160) { detail = detail.substring(0, 157) + "…"; }
        return "GitHub CLI 종료 코드 " + code + (detail.isEmpty() ? "." : " · " + detail);
    }
}
