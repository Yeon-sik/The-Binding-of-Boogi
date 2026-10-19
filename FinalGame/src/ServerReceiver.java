import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public class ServerReceiver implements Runnable {
    private record Outbound(String text) { }

    private final Socket socket;
    private final String playerId;
    private final GameServer server;
    private final BlockingQueue<Outbound> outgoing = new ArrayBlockingQueue<>(256);
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Thread sender;

    public ServerReceiver(Socket socket, String playerId, GameServer server) {
        // 생성자는 accept 담당 main이 실행한다. Stream 읽기는 run에서 한다.
        this.socket = socket;
        this.playerId = playerId;
        this.server = server;
    }

    String playerId() {
        return playerId;
    }

    boolean isClosed() {
        return closed.get();
    }

    void send(String message) {
        // 여러 서비스의 메시지를 한 큐로 모으고 실제 write는 sender 하나만 한다.
        if (!isClosed() && !outgoing.offer(new Outbound(message))) {
            closeConnection();
        }
    }

    @Override
    public void run() {
        boolean orderly = false;
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8));
            sender = new Thread(() -> writeMessages(out), "ClientSender-" + playerId);
            sender.setDaemon(true);
            sender.start();
            server.register(this);
            String message;
            while (!isClosed() && (message = in.readLine()) != null) {
                if (message.equalsIgnoreCase("bye")) {
                    send("BYE");
                    break;
                }
                server.receive(this, message);
            }
            orderly = true;
        } catch (IOException e) {
            if (!isClosed()) {
                System.out.println("통신 오류 " + playerId + ": " + e.getMessage());
            }
        } finally {
            server.unregister(this);
            // 정상 EOF/bye에서는 이미 큐에 들어간 응답을 보낸 뒤 닫는다.
            if (orderly && !isClosed() && sender != null
                    && outgoing.offer(new Outbound(null))) {
                try {
                    sender.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            closeConnection();
        }
    }

    private void writeMessages(BufferedWriter out) {
        try {
            while (!isClosed()) {
                Outbound message = outgoing.take();
                if (message.text() == null) {
                    break;
                }
                out.write(message.text());
                out.write("\n");
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // Socket 종료 또는 송신 실패는 이 연결의 수신 대기도 해제한다.
        } finally {
            closeConnection();
        }
    }

    private void closeConnection() {
        if (closed.compareAndSet(false, true)) {
            try {
                socket.close();
            } catch (IOException e) {
                System.out.println("연결 정리 실패 " + playerId + ": " + e.getMessage());
            }
            if (sender != null) {
                sender.interrupt();
            }
        }
    }
}
