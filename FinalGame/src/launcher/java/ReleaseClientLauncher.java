import java.awt.EventQueue;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Verifies the bundled public-release client and opens it without contacting GitHub. */
public final class ReleaseClientLauncher {
    private ReleaseClientLauncher() {}

    public static void main(String[] args) {
        EventQueue.invokeLater(() -> {
            var screen = new LauncherScreen(DevClientLauncher.Step.VERIFY, DevClientLauncher.Step.START);
            var window = screen.open();
            screen.paintImmediately(0, 0, screen.getWidth(), screen.getHeight());
            long shownAt = System.nanoTime();
            var worker = new Thread(() -> run(args, screen, shownAt), "release-client-verify");
            window.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) { worker.interrupt(); }
            });
            worker.start();
        });
    }

    private static void run(String[] args, LauncherScreen screen, long shownAt) {
        var step = DevClientLauncher.Step.VERIFY;
        try {
            Path launcher = Path.of(ReleaseClientLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path client = verifyBundledClient(launcher.getParent());
            // Keep the verification status readable when the bundled JAR is on a fast disk.
            TimeUnit.NANOSECONDS.sleep(TimeUnit.MILLISECONDS.toNanos(650) - (System.nanoTime() - shownAt));
            var verified = new DevClientLauncher.Update(step, DevClientLauncher.TaskState.COMPLETE, null);
            step = DevClientLauncher.Step.START;
            var starting = new DevClientLauncher.Update(step, DevClientLauncher.TaskState.ACTIVE, null);
            EventQueue.invokeLater(() -> {
                screen.showStep(verified);
                screen.showStep(starting);
            });
            GameLaunch.start(launcher, client, args, screen.windowBounds());
            EventQueue.invokeLater(screen::close);
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            var failedStep = step;
            String message = failedStep == DevClientLauncher.Step.VERIFY
                    ? "게임 파일 검증에 실패했습니다. 공식 ZIP을 다시 다운로드해 새 폴더에 모두 풀어 주세요."
                    : DevClientLauncher.reason(failure);
            EventQueue.invokeLater(() -> screen.failed(failedStep, message));
        }
    }

    static Path verifyBundledClient(Path app) throws IOException {
        try (var digest = ReleaseClientLauncher.class.getResourceAsStream("/release-client.sha256")) {
            if (digest == null) { throw new IOException("배포본의 검증 정보가 없습니다."); }
            String expectedHash = new String(digest.readAllBytes(), StandardCharsets.US_ASCII).strip();
            return GameLaunch.verifyClientJar(app.resolve("client-base").resolve("network-game.jar"), expectedHash);
        }
    }
}
