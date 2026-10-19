import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

public class GameServer {
    // 이 모니터 안에서는 상태 변경과 송신 큐 등록만 한다. Socket I/O는 하지 않는다.
    private final Map<ServerReceiver, PlayerState> players = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        int port = args.length == 0 ? GameProtocol.DEFAULT_PORT : Integer.parseInt(args[0]);
        GameServer game = new GameServer();
        try (ServerSocket server = new ServerSocket(port)) {
            System.out.println("연결 대기 중: " + server.getLocalPort());
            int clientId = 1;
            while (true) {
                Socket client = server.accept();
                client.setTcpNoDelay(true);
                ServerReceiver service = new ServerReceiver(client, "P" + clientId++, game);
                new Thread(service, "ClientService-" + service.playerId()).start();
            }
        }
    }

    synchronized void register(ServerReceiver client) {
        if (client.isClosed()) {
            return;
        }
        int slot = players.size();
        PlayerState player = new PlayerState(client.playerId(), 80 + (slot % 8) * 72,
                80 + ((slot / 8) % 3) * 100);
        client.send("WELCOME|" + player.playerId());
        for (PlayerState existing : players.values()) {
            client.send(existing.message());
        }
        players.put(client, player);
        broadcast(player.message());
        client.send("READY");
        System.out.println("접속됨 " + player.playerId());
    }

    synchronized void unregister(ServerReceiver client) {
        if (players.remove(client) != null) {
            broadcast("LEFT|" + client.playerId());
            System.out.println("통신 종료 " + client.playerId());
        }
    }

    synchronized void receive(ServerReceiver client, String message) {
        if (!players.containsKey(client)) {
            return;
        }
        if (message.startsWith("MOVE|")) {
            String[] fields = message.split("\\|", -1);
            if (fields.length != 4) {
                client.send("ERROR|BAD_FORMAT");
                return;
            }
            if (!client.playerId().equals(fields[1])) {
                client.send("ERROR|PLAYER_MISMATCH");
                return;
            }
            try {
                int x = Integer.parseInt(fields[2]);
                int y = Integer.parseInt(fields[3]);
                if (!GameProtocol.inBounds(x, y)) {
                    client.send("ERROR|OUT_OF_BOUNDS");
                    return;
                }
                PlayerState player = new PlayerState(client.playerId(), x, y);
                players.put(client, player);
                broadcast(player.message());
            } catch (NumberFormatException e) {
                client.send("ERROR|BAD_COORDINATE");
            }
        } else if (message.startsWith("CHAT|")) {
            broadcast("CHAT|" + client.playerId() + "|" + message.substring(5));
        } else if (!message.contains("|")) {
            // Phase 4의 일반 문자열 중계도 계속 사용할 수 있다. 빈 줄도 메시지다.
            broadcast("CHAT|" + client.playerId() + "|" + message);
        } else {
            client.send("ERROR|UNKNOWN_COMMAND");
        }
    }

    private void broadcast(String message) {
        for (ServerReceiver client : players.keySet()) {
            client.send(message);
        }
    }
}
