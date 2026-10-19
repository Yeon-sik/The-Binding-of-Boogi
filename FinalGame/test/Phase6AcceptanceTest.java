import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.RepaintManager;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** 실제 서버 JVM, TCP 연결, 실제 Swing 이벤트와 렌더링을 함께 검증한다. */
public class Phase6AcceptanceTest {
    private static final String JAVA = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
    private static final String CLASSPATH = System.getProperty("java.class.path");

    public static void main(String[] args) throws Exception {
        Path artifacts = args.length == 0 ? Files.createTempDirectory("network-game-phase6-")
                : Files.createDirectories(Path.of(args[0]));
        Process server = launch("GameServer", artifacts.resolve("server.log"), "0");
        try {
            awaitText(artifacts.resolve("server.log"), "연결 대기 중: ", server);
            String firstLine = Files.readString(artifacts.resolve("server.log")).lines().findFirst().orElseThrow();
            int port = Integer.parseInt(firstLine.substring(firstLine.lastIndexOf(' ') + 1));
            testRelayAndMoves(port);
            testGui(port, artifacts);
            testUnapprovedMove(artifacts);
            testConsole(port, artifacts);
            Process idle = launch("GameClient", artifacts.resolve("client-idle.log"),
                    "--console", "localhost", Integer.toString(port));
            try {
                awaitText(artifacts.resolve("client-idle.log"), "서버에 연결됨", idle);
                stop(server);
                expectExit(idle);
            } finally {
                stop(idle);
            }
            System.out.println("PASS: server shutdown releases console client with stdin still open");
            System.out.println("ALL PHASE 4-6 ACCEPTANCE TESTS PASSED");
        } finally {
            stop(server);
            System.out.println("Runtime logs and GUI previews: " + artifacts);
        }
    }

    private static void testRelayAndMoves(int port) throws Exception {
        try (Peer a = new Peer(port); Peer b = new Peer(port)) {
            a.expect(b.self().message());
            b.send("B: 안녕하세요\n");
            both(a, b, "CHAT|" + b.id + "|B: 안녕하세요");
            a.send("partial");
            a.expectSilence();
            b.expectSilence();
            b.send("CHAT|한글 | 구분자도 채팅 내용\n");
            both(a, b, "CHAT|" + b.id + "|한글 | 구분자도 채팅 내용");
            a.send(" line\n\n");
            both(a, b, "CHAT|" + a.id + "|partial line");
            both(a, b, "CHAT|" + a.id + "|");
            System.out.println("PASS: idle/partial-line clients, UTF-8 relay, empty line and chat delimiter");

            move(a, b, 100, 120);
            String[][] invalid = {
                    {"MOVE|" + b.id + "|90|90", "PLAYER_MISMATCH"},
                    {"MOVE|" + a.id + "|NaN|90", "BAD_COORDINATE"},
                    {"MOVE|" + a.id + "|999999999999999999999|90", "BAD_COORDINATE"},
                    {"MOVE|" + a.id + "|-1|90", "OUT_OF_BOUNDS"},
                    {"MOVE|" + a.id + "|693|90", "OUT_OF_BOUNDS"},
                    {"MOVE|" + a.id + "|90|393", "OUT_OF_BOUNDS"},
                    {"MOVE|" + a.id + "|90", "BAD_FORMAT"},
                    {"MOVE|" + a.id + "|90|90|extra", "BAD_FORMAT"},
                    {"ATTACK|future", "UNKNOWN_COMMAND"},
                    {"STATE|" + a.id + "|9|9", "UNKNOWN_COMMAND"}
            };
            for (String[] request : invalid) {
                a.send(request[0] + "\n");
                a.expect("ERROR|" + request[1]);
                b.expectSilence();
            }
            move(a, b, 0, 0);
            move(a, b, 692, 392);
            move(a, b, 100, 120);
            try (Peer late = new Peer(port)) {
                check(late.initial.get(a.id).equals(new PlayerState(a.id, 100, 120)),
                        "late join did not receive approved state");
                a.expect(late.self().message());
                b.expect(late.self().message());
                late.send("ByE\n");
                late.expect("BYE");
                late.expect(null);
                both(a, b, "LEFT|" + late.id);
            }
            System.out.println("PASS: identity, format, integer/bounds checks, rejected state isolation, late join");

            String resetId;
            try (Peer reset = new Peer(port)) {
                both(a, b, reset.self().message());
                reset.socket.setSoLinger(true, 0);
                resetId = reset.id;
            }
            both(a, b, "LEFT|" + resetId);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread first = new Thread(() -> sendMany(a, "A", failure));
            Thread second = new Thread(() -> sendMany(b, "B", failure));
            first.start();
            second.start();
            first.join();
            second.join();
            check(failure.get() == null, "parallel send failed: " + failure.get());
            Set<String> expected = new HashSet<>();
            for (int i = 0; i < 40; i++) {
                expected.add("CHAT|" + a.id + "|A-" + i);
                expected.add("CHAT|" + b.id + "|B-" + i);
            }
            check(a.readSet(80).equals(expected), "A received mixed/lost/duplicate lines");
            check(b.readSet(80).equals(expected), "B received mixed/lost/duplicate lines");
            a.socket.shutdownOutput();
            a.expect(null);
            b.expect("LEFT|" + a.id);
            b.send("still alive\n");
            b.expect("CHAT|" + b.id + "|still alive");
            try (Peer fresh = new Peer(port)) {
                check(!fresh.initial.containsKey(a.id), "disconnected player retained in snapshot");
                b.expect(fresh.self().message());
            }
            System.out.println("PASS: concurrent complete-line delivery, bye/EOF/reset isolation and reconnect");
        }
    }

    private static void move(Peer a, Peer b, int x, int y) throws Exception {
        a.send("MOVE|" + a.id + "|" + x + "|" + y + "\n");
        both(a, b, new PlayerState(a.id, x, y).message());
    }

    private static void sendMany(Peer peer, String prefix, AtomicReference<Throwable> failure) {
        try {
            for (int i = 0; i < 40; i++) {
                peer.send("CHAT|" + prefix + "-" + i + "\n");
            }
        } catch (Exception e) {
            failure.set(e);
        }
    }

    private static void both(Peer a, Peer b, String message) throws Exception {
        a.expect(message);
        b.expect(message);
    }

    private static void testGui(int port, Path artifacts) throws Exception {
        AtomicReference<String> offEdt = new AtomicReference<>();
        RepaintManager original = RepaintManager.currentManager(null);
        edt(() -> {
            RepaintManager.setCurrentManager(new RepaintManager() {
                private void verify(JComponent component) {
                    if (!SwingUtilities.isEventDispatchThread()
                            && (component instanceof GameClientPanel
                            || SwingUtilities.getAncestorOfClass(GameClientPanel.class, component) != null)) {
                        offEdt.compareAndSet(null, component.getClass().getName());
                    }
                }

                @Override
                public synchronized void addInvalidComponent(JComponent component) {
                    verify(component);
                    super.addInvalidComponent(component);
                }

                @Override
                public void addDirtyRegion(JComponent component, int x, int y, int width, int height) {
                    verify(component);
                    super.addDirtyRegion(component, x, y, width, height);
                }
            });
            return null;
        });
        JFrame firstWindow = GraphicsEnvironment.isHeadless() ? null
                : edt(() -> GameClient.createWindow("localhost", port));
        JFrame secondWindow = GraphicsEnvironment.isHeadless() ? null
                : edt(() -> GameClient.createWindow("localhost", port));
        GameClientPanel a = firstWindow == null ? edt(() -> new GameClientPanel("localhost", port))
                : edt(() -> (GameClientPanel) firstWindow.getContentPane().getComponent(0));
        GameClientPanel b = secondWindow == null ? edt(() -> new GameClientPanel("localhost", port))
                : edt(() -> (GameClientPanel) secondWindow.getContentPane().getComponent(0));
        try {
            edt(() -> {
                button(a, "connect").doClick();
                button(b, "connect").doClick();
                return null;
            });
            await(() -> edt(() -> a.isReady() && b.isReady()
                    && a.playersSnapshot().size() == 2 && b.playersSnapshot().size() == 2), "two GUI peers ready");
            String aid = edt(a::localPlayerId);
            String bid = edt(b::localPlayerId);
            check(!aid.equals(bid), "GUI peers share an identity");
            PlayerState before = edt(() -> a.playersSnapshot().get(aid));
            edt(() -> {
                a.getActionMap().get("right").actionPerformed(new ActionEvent(a, 0, "right"));
                check(a.playersSnapshot().get(aid).equals(before), "input optimistically changed state");
                return null;
            });
            PlayerState moved = new PlayerState(aid, before.x() + GameProtocol.STEP, before.y());
            await(() -> edt(() -> moved.equals(a.playersSnapshot().get(aid))
                    && moved.equals(b.playersSnapshot().get(aid))), "GUI move approval");
            PlayerState bBefore = edt(() -> b.playersSnapshot().get(bid));
            edt(() -> { button(b, "down").doClick(); return null; });
            await(() -> edt(() -> b.playersSnapshot().get(bid).y() == bBefore.y() + GameProtocol.STEP
                    && a.playersSnapshot().equals(b.playersSnapshot())), "second GUI move");
            edt(() -> {
                field(a, "chatInput").setText("안녕하세요 | 두 화면이 연결됐습니다");
                field(a, "chatInput").postActionEvent();
                return null;
            });
            await(() -> edt(() -> log(a).contains("두 화면이 연결됐습니다")
                    && log(b).contains("두 화면이 연결됐습니다")), "GUI Enter chat relay");
            render(a, artifacts.resolve("gui-player-a.png"));
            render(b, artifacts.resolve("gui-player-b.png"));

            edt(() -> { button(a, "disconnect").doClick(); return null; });
            await(() -> edt(() -> b.playersSnapshot().size() == 1 && !a.isReady()), "GUI disconnect");
            edt(() -> { button(a, "connect").doClick(); return null; });
            await(() -> edt(() -> a.isReady() && b.playersSnapshot().size() == 2
                    && a.playersSnapshot().equals(b.playersSnapshot())), "GUI reconnect snapshot");
            check(!edt(a::localPlayerId).equals(aid), "reconnect reused old identity");
            if (firstWindow != null) {
                edt(() -> {
                    firstWindow.dispatchEvent(new WindowEvent(firstWindow, WindowEvent.WINDOW_CLOSING));
                    return null;
                });
            } else {
                edt(() -> { a.disconnect(); return null; });
            }
            await(() -> edt(() -> b.playersSnapshot().size() == 1), "window close released socket");
            check(offEdt.get() == null, "Swing mutated outside EDT: " + offEdt.get());
            System.out.println("PASS: two Swing clients, key/button movement, Enter chat, reconnect, window cleanup, EDT");
        } finally {
            edt(() -> {
                a.disconnect();
                b.disconnect();
                if (firstWindow != null) {
                    firstWindow.dispose();
                    secondWindow.dispose();
                }
                RepaintManager.setCurrentManager(original);
                return null;
            });
        }
    }

    private static void testUnapprovedMove(Path artifacts) throws Exception {
        // 실제 TCP 상대가 STATE를 보류해도 GUI 입력은 즉시 반환하고 좌표를 확정하지 않아야 한다.
        try (ServerSocket fake = new ServerSocket(0)) {
            GameClientPanel panel = edt(() -> new GameClientPanel("localhost", fake.getLocalPort()));
            Socket accepted = null;
            try {
                fake.setSoTimeout(3000);
                edt(() -> { button(panel, "connect").doClick(); return null; });
                accepted = fake.accept();
                accepted.setSoTimeout(3000);
                BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                        accepted.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader in = new BufferedReader(new InputStreamReader(
                        accepted.getInputStream(), StandardCharsets.UTF_8));
                out.write("WELCOME|P1\nSTATE|P1|80|80\nREADY\n");
                out.flush();
                await(() -> edt(panel::isReady), "controlled GUI handshake");
                edt(() -> { button(panel, "right").doClick(); return null; });
                check(Objects.equals("MOVE|P1|96|80", in.readLine()), "wrong GUI move request");
                Thread.sleep(100);
                check(edt(() -> panel.playersSnapshot().get("P1").x()) == 80,
                        "GUI moved without server approval");
                out.write("ERROR|OUT_OF_BOUNDS\nWHAT|unknown\nSTATE|P1|bad|80\n");
                out.flush();
                await(() -> edt(() -> log(panel).contains("잘못된 서버 메시지")), "malformed server response isolation");
                check(edt(panel::isReady), "bad server message killed GUI");
                out.write("STATE|P1|96|80\n");
                out.flush();
                await(() -> edt(() -> panel.playersSnapshot().get("P1").x() == 96), "delayed approval");
                render(panel, artifacts.resolve("gui-delayed-approval.png"));
                accepted.close();
                accepted = null;
                await(() -> edt(() -> !panel.isReady() && panel.playersSnapshot().isEmpty()
                        && button(panel, "connect").isEnabled()), "server EOF reset GUI");
                int closedPort;
                try (ServerSocket unused = new ServerSocket(0)) {
                    closedPort = unused.getLocalPort();
                }
                edt(() -> {
                    field(panel, "port").setText(Integer.toString(closedPort));
                    button(panel, "connect").doClick();
                    return null;
                });
                await(() -> edt(() -> ((JLabel) find(panel, "status")).getText().startsWith("연결 실패")
                        && button(panel, "connect").isEnabled()), "failed connection recovers controls");
                System.out.println("PASS: withheld approval leaves GUI responsive, malformed response, server EOF, connection failure");
            } finally {
                if (accepted != null) {
                    accepted.close();
                }
                edt(() -> { panel.disconnect(); return null; });
            }
        }
    }

    private static void testConsole(int port, Path artifacts) throws Exception {
        Process bye = launch("GameClient", artifacts.resolve("client-bye.log"),
                "--console", "localhost", Integer.toString(port));
        try {
            awaitText(artifacts.resolve("client-bye.log"), "서버에 연결됨", bye);
            bye.getOutputStream().write("console message\nbye\n".getBytes(StandardCharsets.UTF_8));
            bye.getOutputStream().flush();
            expectExit(bye);
            String log = Files.readString(artifacts.resolve("client-bye.log"));
            check(log.contains("|console message") && log.contains("서버 : BYE"), "console final response lost");
        } finally {
            stop(bye);
        }
        Process eof = launch("GameClient", artifacts.resolve("client-eof.log"),
                "--console", "localhost", Integer.toString(port));
        try {
            eof.getOutputStream().write("before EOF\n".getBytes(StandardCharsets.UTF_8));
            eof.getOutputStream().close();
            expectExit(eof);
            check(Files.readString(artifacts.resolve("client-eof.log")).contains("|before EOF"),
                    "console EOF lost queued response");
        } finally {
            stop(eof);
        }
        System.out.println("PASS: real console client, bye and EOF preserve final replies");
    }

    private static void render(GameClientPanel panel, Path path) throws Exception {
        BufferedImage image = edt(() -> {
            panel.setSize(panel.getPreferredSize());
            layout(panel);
            BufferedImage result = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = result.createGraphics();
            panel.printAll(graphics);
            graphics.dispose();
            return result;
        });
        ImageIO.write(image, "png", path.toFile());
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) {
                layout(nested);
            }
        }
    }

    private static Component find(Container container, String name) {
        for (Component component : container.getComponents()) {
            if (name.equals(component.getName())) {
                return component;
            }
            if (component instanceof Container nested) {
                Component match = find(nested, name);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static JButton button(Container panel, String name) {
        return (JButton) Objects.requireNonNull(find(panel, name), name);
    }

    private static JTextField field(Container panel, String name) {
        return (JTextField) Objects.requireNonNull(find(panel, name), name);
    }

    private static String log(Container panel) {
        return ((JTextArea) Objects.requireNonNull(find(panel, "chatLog"))).getText();
    }

    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(Callable<Boolean> condition, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (condition.call()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Timed out: " + message);
    }

    private static Process launch(String mainClass, Path log, String... args) throws IOException {
        java.util.List<String> command = new java.util.ArrayList<>(java.util.List.of(JAVA,
                "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                "-cp", CLASSPATH, mainClass));
        command.addAll(java.util.List.of(args));
        return new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private static void awaitText(Path log, String text, Process process) throws Exception {
        await(() -> {
            check(process.isAlive(), "process stopped: " + log);
            return Files.exists(log) && Files.readString(log).contains(text);
        }, text);
    }

    private static void expectExit(Process process) throws Exception {
        check(process.waitFor(5, TimeUnit.SECONDS), "process did not exit");
        check(process.exitValue() == 0, "process failed: " + process.exitValue());
    }

    private static void stop(Process process) throws Exception {
        if (process.isAlive()) {
            process.destroy();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                check(process.waitFor(3, TimeUnit.SECONDS), "process cleanup failed");
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static class Peer implements AutoCloseable {
        final Socket socket;
        final BufferedReader in;
        final BufferedWriter out;
        final String id;
        final Map<String, PlayerState> initial = new LinkedHashMap<>();

        Peer(int port) throws Exception {
            socket = new Socket("localhost", port);
            socket.setSoTimeout(3000);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            String welcome = in.readLine();
            check(welcome != null && welcome.startsWith("WELCOME|"), "missing identity: " + welcome);
            id = welcome.substring(8);
            String line;
            while (!"READY".equals(line = in.readLine())) {
                check(line != null && line.startsWith("STATE|"), "bad initial state: " + line);
                String[] fields = line.split("\\|");
                initial.put(fields[1], new PlayerState(fields[1], Integer.parseInt(fields[2]),
                        Integer.parseInt(fields[3])));
            }
            check(initial.containsKey(id), "missing self in initial state");
        }

        PlayerState self() {
            return initial.get(id);
        }

        void send(String text) throws IOException {
            out.write(text);
            out.flush();
        }

        Set<String> readSet(int count) throws IOException {
            Set<String> result = new HashSet<>();
            for (int i = 0; i < count; i++) {
                result.add(in.readLine());
            }
            return result;
        }

        void expect(String expected) throws IOException {
            String actual = in.readLine();
            check(Objects.equals(expected, actual), "Expected " + expected + ", received " + actual);
        }

        void expectSilence() throws IOException {
            socket.setSoTimeout(100);
            try {
                throw new AssertionError("Unexpected response: " + in.readLine());
            } catch (SocketTimeoutException expected) {
                // 아직 완성된 줄/응답이 없고 연결은 열린 상태다.
            } finally {
                socket.setSoTimeout(3000);
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
