import java.io.BufferedReader;
import java.io.IOException;

public class ClientReceiver implements Runnable {
    private final BufferedReader in;
    private final GameClient client;

    public ClientReceiver(BufferedReader in, GameClient client) {
        this.in = in;
        this.client = client;
    }

    @Override
    public void run() {
        String reason = "서버 연결 종료";
        try {
            String message;
            while (client.isRunning() && (message = in.readLine()) != null) {
                client.receive(message);
                if (message.equals("BYE")) {
                    reason = "연결 종료";
                    break;
                }
            }
        } catch (IOException e) {
            reason = "수신 연결 종료: " + e.getMessage();
        } finally {
            client.stopRunning(reason);
        }
    }
}
