import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

// Phase 3에서는 이 연결의 수신과 응답을 모두 담당한다.
public class ServerReceiver implements Runnable {
    private final Socket socket;
    private final int clientId;

    public ServerReceiver(Socket socket, int clientId) {
        // 생성자는 accept 담당 main이 실행한다. 여기서는 readLine을 하지 않는다.
        this.socket = socket;
        this.clientId = clientId;
    }

    @Override
    public void run() {
        try (Socket client = socket) {
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    client.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                    client.getOutputStream(), StandardCharsets.UTF_8));
            String message;
            while ((message = in.readLine()) != null) {
                System.out.println("클라이언트 #" + clientId + " : " + message);
                // 자기 연결에만 응답한다. 다른 클라이언트로의 중계는 Phase 4다.
                out.write(message + "\n");
                out.flush();
                if (message.equalsIgnoreCase("bye")) {
                    break;
                }
            }
        } catch (IOException e) {
            System.out.println("통신 오류 #" + clientId + ": " + e.getMessage());
        } finally {
            System.out.println("통신 종료 #" + clientId);
        }
    }
}
