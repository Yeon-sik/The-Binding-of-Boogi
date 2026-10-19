import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

public class GameClient implements AutoCloseable {
    private record Outbound(String text) { }

    private final Socket socket = new Socket();
    private final String host;
    private final int port;
    private final Consumer<String> onMessage;
    private final Consumer<String> onClosed;
    private final BlockingQueue<Outbound> outgoing = new ArrayBlockingQueue<>(256);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile boolean connected;
    private volatile Thread sender;

    public GameClient(String host, int port, Consumer<String> onMessage, Consumer<String> onClosed) {
        this.host = host;
        this.port = port;
        this.onMessage = onMessage;
        this.onClosed = onClosed;
    }

    // GUI에서는 Connection Thread가 호출한다. EDT에서 연결을 기다리지 않는다.
    public void connect() throws IOException {
        socket.connect(new InetSocketAddress(host, port), 3000);
        socket.setTcpNoDelay(true);
        BufferedReader in = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.UTF_8));
        BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                socket.getOutputStream(), StandardCharsets.UTF_8));
        if (closed.get()) {
            throw new IOException("취소된 연결");
        }
        connected = true;
        sender = new Thread(() -> writeMessages(out), "NetworkSender");
        sender.setDaemon(true);
        Thread receiver = new Thread(new ClientReceiver(in, this), "NetworkReceiver");
        receiver.setDaemon(true);
        sender.start();
        receiver.start();
    }

    public boolean send(String message) {
        if (message.indexOf('\n') >= 0 || message.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("한 번에 한 줄만 전송할 수 있습니다.");
        }
        return isRunning() && outgoing.offer(new Outbound(message));
    }

    private void writeMessages(BufferedWriter out) {
        try {
            while (isRunning()) {
                Outbound message = outgoing.take();
                if (message.text() == null) {
                    socket.shutdownOutput();
                    return;
                }
                out.write(message.text());
                out.write("\n");
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            stopRunning("송신 연결 종료");
        }
    }

    boolean isRunning() {
        return connected && !closed.get();
    }

    void receive(String message) {
        onMessage.accept(message);
    }

    void stopRunning(String reason) {
        if (closed.compareAndSet(false, true)) {
            connected = false;
            try {
                socket.close();
            } catch (IOException e) {
                System.out.println("연결 정리 실패: " + e.getMessage());
            }
            if (sender != null) {
                sender.interrupt();
            }
            onClosed.accept(reason);
            finished.countDown();
        }
    }

    @Override
    public void close() {
        stopRunning("연결 종료");
    }

    public static void main(String[] args) throws Exception {
        boolean console = args.length > 0 && args[0].equals("--console");
        int offset = console ? 1 : 0;
        String host = args.length > offset ? args[offset] : "localhost";
        int port = args.length > offset + 1 ? Integer.parseInt(args[offset + 1]) : GameProtocol.DEFAULT_PORT;
        if (console) {
            runConsole(host, port);
        } else {
            SwingUtilities.invokeLater(() -> createWindow(host, port).setVisible(true));
        }
    }

    static JFrame createWindow(String host, int port) {
        GameClientPanel panel = new GameClientPanel(host, port);
        JFrame window = new JFrame("Network Game · Phase 6");
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.add(panel);
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                panel.disconnect();
            }
        });
        window.pack();
        window.setMinimumSize(window.getSize());
        window.setLocationByPlatform(true);
        return window;
    }

    private static void runConsole(String host, int port) throws Exception {
        try (GameClient client = new GameClient(host, port,
                message -> System.out.println("서버 : " + message), System.out::println)) {
            client.connect();
            System.out.println("서버에 연결됨. 메시지 또는 MOVE|playerId|x|y 입력 (종료: bye)");
            Thread console = new Thread(() -> {
                // System.in은 JVM의 공용 입력이므로 닫지 않는다.
                Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
                while (client.isRunning() && scanner.hasNextLine()) {
                    String message = scanner.nextLine();
                    if (!client.send(message)) {
                        client.stopRunning("송신 대기열 초과 또는 연결 종료");
                        return;
                    }
                    if (message.equalsIgnoreCase("bye")) {
                        return;
                    }
                }
                if (client.isRunning() && !client.outgoing.offer(new Outbound(null))) {
                    client.stopRunning("송신 대기열 초과");
                }
            }, "ConsoleSender");
            console.setDaemon(true);
            console.start();
            client.finished.await();
        }
    }
}
