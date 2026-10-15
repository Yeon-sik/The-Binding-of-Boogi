import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

public class GameClient {
    private final Socket socket;
    private volatile boolean running = true;

    private GameClient(Socket socket) {
        this.socket = socket;
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        try (Socket socket = new Socket("localhost", 5000)) {
            GameClient game = new GameClient(socket);
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            System.out.println("서버에 연결됨. 메시지 입력 (종료: bye)");

            Thread receiver = new Thread(new ClientReceiver(in, game), "ServerReceiver");
            Thread sender = new Thread(() -> {
                // 콘솔은 JVM의 공용 입력이므로 여기서 System.in을 닫지 않는다.
                Scanner scanner = new Scanner(System.in);
                try {
                    while (game.isRunning() && scanner.hasNextLine()) {
                        String message = scanner.nextLine();
                        if (!game.isRunning()) {
                            break;
                        }
                        out.write(message + "\n");
                        out.flush();
                        if (message.equalsIgnoreCase("bye")) {
                            // 서버의 마지막 응답/EOF는 receiver가 받는다.
                            return;
                        }
                    }
                    // 콘솔 EOF: 송신만 끝내고 서버의 남은 응답은 계속 받는다.
                    if (game.isRunning()) {
                        socket.shutdownOutput();
                    }
                } catch (IOException e) {
                    if (game.isRunning()) {
                        System.out.println("송신 종료: " + e.getMessage());
                    }
                    game.stopRunning();
                }
            }, "ConsoleSender");

            // running=false는 키보드 대기를 해제하지 않는다.
            // 수신 종료 뒤 입력 대기만 남았을 때 JVM이 종료되도록 한다.
            sender.setDaemon(true);
            receiver.start();
            sender.start();
            receiver.join();
        }
    }

    boolean isRunning() {
        return running;
    }

    void stopRunning() {
        running = false;
        try {
            // 다른 Thread의 Socket 읽기 대기도 해제한다.
            socket.close();
        } catch (IOException e) {
            System.out.println("연결 정리 실패: " + e.getMessage());
        }
    }
}
