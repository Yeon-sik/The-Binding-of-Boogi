import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class GameServer {
    private static final int PORT = 5000;

    public static void main(String[] args) throws IOException {
        // main은 새 연결만 받고, 기존 연결의 읽기는 서비스 Thread에 맡긴다.
        try (ServerSocket server = new ServerSocket(PORT)) {
            System.out.println("연결 대기 중: " + PORT);
            int clientId = 1;
            while (true) {
                Socket client = server.accept();
                int id = clientId++;
                System.out.println("접속됨 #" + id + ": " + client.getRemoteSocketAddress());
                Runnable service = new ServerReceiver(client, id);
                Thread thread = new Thread(service, "ClientService-" + id);
                thread.start();
                // Socket은 여기서 닫지 않고 해당 서비스의 run에서 정리한다.
            }
        }
    }
}
