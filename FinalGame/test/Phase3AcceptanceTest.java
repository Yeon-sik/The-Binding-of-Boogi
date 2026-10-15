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
import java.util.concurrent.TimeUnit;

/** 외부 라이브러리 없이 실제 서버/클라이언트 JVM과 TCP 연결로 검증한다. */
public class Phase3AcceptanceTest {
    private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
    private static final String CLASSPATH = System.getProperty("java.class.path");

    public static void main(String[] args) throws Exception {
        // 실행 중인 사용자 서버를 테스트 대상으로 잘못 사용하는 것을 방지한다.
        try (ServerSocket probe = new ServerSocket(5000)) {
            probe.setReuseAddress(true);
        }
        Path logs = Files.createTempDirectory("network-game-phase3-logs-");
        Process server = launch("GameServer", logs.resolve("server.log"));
        try {
            awaitText(logs.resolve("server.log"), "연결 대기 중", server);
            try (Peer a = new Peer(); Peer b = new Peer()) {
                // A가 한 글자도 보내지 않아도 B가 서비스되어야 한다.
                b.echo("B: 안녕하세요");
                a.expectSilence(); // B의 메시지가 A로 중계되면 실패한다.
                System.out.println("PASS: idle A does not block B; no relay");

                // A는 줄 중간에서 대기하고, 그동안에도 B는 계속 왕복한다.
                a.send("partial");
                a.expectSilence();
                b.echo("B while A waits for newline");
                a.send(" line\n");
                a.expect("partial line");
                a.send("first\nsecond\n\n");
                a.expect("first");
                a.expect("second");
                a.expect("");
                System.out.println("PASS: UTF-8, line boundaries, repeated messages");

                a.send("ByE\n");
                a.expect("ByE");
                a.expect(null);
                b.echo("B survives A bye");
                try (Peer c = new Peer()) {
                    c.echo("C reconnect");
                    c.socket.shutdownOutput();
                    c.expect(null);
                }
                b.echo("B survives C EOF");
                try (Peer reset = new Peer()) {
                    reset.socket.setSoLinger(true, 0);
                }
                b.echo("B survives another connection reset");
                System.out.println("PASS: bye, EOF, reset, new connection isolation");

                Path byeLog = logs.resolve("client-bye.log");
                Process client = launch("GameClient", byeLog);
                try {
                    awaitText(byeLog, "서버에 연결됨", client);
                    client.getOutputStream().write("client message\nbye\n".getBytes(StandardCharsets.UTF_8));
                    client.getOutputStream().flush();
                    expectExit(client);
                    check(Files.readString(byeLog).contains("서버 : client message"), "client response lost");
                    check(Files.readString(byeLog).contains("서버 : bye"), "client bye response lost");
                } finally {
                    stop(client);
                }

                Path eofLog = logs.resolve("client-eof.log");
                Process eofClient = launch("GameClient", eofLog);
                try {
                    eofClient.getOutputStream().write("before EOF\n".getBytes(StandardCharsets.UTF_8));
                    eofClient.getOutputStream().close();
                    expectExit(eofClient);
                    check(Files.readString(eofLog).contains("서버 : before EOF"), "EOF lost final response");
                } finally {
                    stop(eofClient);
                }
                System.out.println("PASS: real GameClient send/receive, bye, console EOF");

                Path idleLog = logs.resolve("client-idle.log");
                Process idleClient = launch("GameClient", idleLog);
                try {
                    awaitText(idleLog, "서버에 연결됨", idleClient);
                    // stdin을 열어둔 상태로 서버만 종료한다.
                    stop(server);
                    expectExit(idleClient);
                } finally {
                    stop(idleClient);
                }
                System.out.println("PASS: server shutdown exits client while console waits");
            }
            System.out.println("ALL PHASE 3 ACCEPTANCE TESTS PASSED");
        } finally {
            stop(server);
            System.out.println("Runtime logs: " + logs);
        }
    }

    private static Process launch(String mainClass, Path log) throws Exception {
        return new ProcessBuilder(JAVA, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8", "-cp", CLASSPATH, mainClass)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private static void awaitText(Path log, String text, Process process) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Files.exists(log) && Files.readString(log).contains(text)) {
                return;
            }
            check(process.isAlive(), "process stopped before ready: " + log);
            Thread.sleep(25);
        }
        throw new AssertionError("Timed out waiting for " + text + ": " + log);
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
                check(process.waitFor(3, TimeUnit.SECONDS), "cleanup failed");
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static class Peer implements AutoCloseable {
        final Socket socket = new Socket("localhost", 5000);
        final BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        final BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

        Peer() throws Exception {
            socket.setSoTimeout(3000);
        }

        void send(String text) throws Exception {
            out.write(text);
            out.flush();
        }

        void echo(String text) throws Exception {
            send(text + "\n");
            expect(text);
        }

        void expect(String expected) throws Exception {
            String actual = in.readLine();
            check(java.util.Objects.equals(expected, actual), "Expected " + expected + ", received " + actual);
        }

        void expectSilence() throws Exception {
            socket.setSoTimeout(250);
            try {
                throw new AssertionError("Unexpected response: " + in.readLine());
            } catch (SocketTimeoutException expected) {
                // 연결이 열려 있고 아직 완성된 줄/응답이 없는 상태다.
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
