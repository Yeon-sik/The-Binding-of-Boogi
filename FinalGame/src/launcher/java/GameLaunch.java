import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.jar.JarFile;
import javax.swing.JFrame;

/** 런처가 선택한 JAR을 별도 JVM에서 열고 첫 게임 창이 보일 때 준비 화면을 넘긴다. */
public final class GameLaunch {
    private static final String WINDOW_READY = "NETWORK_GAME_WINDOW_READY";

    private GameLaunch() {}

    static Path verifyClientJar(Path jar, String expectedHash) throws IOException {
        try (var input = new DigestInputStream(Files.newInputStream(jar), MessageDigest.getInstance("SHA-256"))) {
            input.transferTo(OutputStream.nullOutputStream());
            if (!HexFormat.of().formatHex(input.getMessageDigest().digest()).equals(expectedHash)) {
                throw new IOException("게임 파일의 SHA-256 값이 배포본과 다릅니다.");
            }
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
        try (var archive = new JarFile(jar.toFile())) {
            if (archive.getJarEntry("GameClient.class") == null) {
                throw new IOException("게임 파일에 GameClient 실행 클래스가 없습니다.");
            }
        }
        return jar;
    }

    // 런처에서 클라이언트를 별도 Java 프로세스로 실행한다.
    static void start(Path launcher, Path client, String[] args, Rectangle bounds)
            throws IOException, InterruptedException {
        if (!Files.isRegularFile(client)) { throw new IOException("게임 파일이 없습니다. GameClient.zip 전체를 다시 풀어 주세요."); }
        Path java = Path.of(System.getProperty("java.home"), "bin", "javaw.exe");
        if (!Files.isRegularFile(java)) { throw new IOException("동봉된 Java 실행 파일(javaw.exe)이 없습니다. ZIP 전체를 다시 풀어 주세요."); }
        List<String> command = new ArrayList<>(List.of(java.toString(), "-Dfile.encoding=UTF-8",
                "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Xmx256m"));
        for (String property : List.of("networkgame.host", "networkgame.port", "networkgame.fingerprint")) {
            String value = System.getProperty(property);
            if (value != null) { command.add("-D" + property + "=" + value); }
        }
        if (bounds == null) {
            command.addAll(List.of("-cp", client.toString(), "GameClient"));
        } else {
            command.addAll(List.of("-cp", launcher + File.pathSeparator + client, "GameLaunch",
                    Integer.toString(bounds.x), Integer.toString(bounds.y),
                    Integer.toString(bounds.width), Integer.toString(bounds.height)));
        }
        command.addAll(List.of(args));
        Process child = new ProcessBuilder(command).directory(launcher.getParent().toFile()).redirectErrorStream(true).start();
        if (bounds == null) { return; }
        var ready = new FutureTask<Void>(() -> {
            try (var output = child.inputReader(StandardCharsets.UTF_8)) {
                String first = "";
                String line;
                while ((line = output.readLine()) != null) {
                    if (line.equals(WINDOW_READY)) { return null; }
                    if (first.isEmpty() && !line.isBlank()) { first = line.strip(); }
                }
                throw new IOException(first.isEmpty() ? "게임 창이 열리기 전에 클라이언트가 종료되었습니다 (코드 " + child.waitFor() + ")." : first);
            }
        });
        Thread.startVirtualThread(ready);
        boolean handedOff = false;
        try {
            ready.get(60, TimeUnit.SECONDS);
            handedOff = true;
        } catch (TimeoutException timeout) {
            throw new IOException("클라이언트가 60초 안에 게임 창을 열지 못했습니다.", timeout);
        } catch (ExecutionException failure) {
            throw new IOException(failure.getCause().getMessage(), failure.getCause());
        } finally {
            if (!handedOff) { child.destroyForcibly(); }
        }
    }

    /** 선택한 클라이언트가 이전 버전이어도 첫 창을 감지할 수 있도록 런처 JAR에서 실행한다. */
    public static void main(String[] args) {
        Rectangle bounds = new Rectangle(Integer.parseInt(args[0]), Integer.parseInt(args[1]),
                Integer.parseInt(args[2]), Integer.parseInt(args[3]));
        AWTEventListener opened = new AWTEventListener() {
            // 클라이언트 창이 처음 열리면 런처가 넘긴 위치를 적용한다.
            @Override public void eventDispatched(AWTEvent event) {
                if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof JFrame frame) {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(this);
                    frame.setBounds(bounds);
                    EventQueue.invokeLater(() -> { System.out.println(WINDOW_READY); System.out.flush(); });
                }
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(opened, AWTEvent.WINDOW_EVENT_MASK);
        GameClient.main(Arrays.copyOfRange(args, 4, args.length));
    }
}
