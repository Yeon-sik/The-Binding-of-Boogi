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
        try {
            while (client.isRunning()) {
                String message = in.readLine();
                if (message == null) {
                    break;
                }
                System.out.println("서버 : " + message);
                if (message.equalsIgnoreCase("bye")) {
                    break;
                }
            }
        } catch (IOException e) {
            if (client.isRunning()) {
                System.out.println("수신 종료: " + e.getMessage());
            }
        } finally {
            client.stopRunning();
            System.out.println("통신 종료");
        }
    }
}
