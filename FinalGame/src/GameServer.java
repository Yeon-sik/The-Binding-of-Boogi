import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;


public class GameServer {
	private static final int PORT = 5000; // 서버와 클라이언트 연결 포트번호
	
	public static void main(String[] args) throws IOException {
		try(ServerSocket server = new ServerSocket(PORT)) {
			System.out.println("연결 대기 중: " + PORT);
			
			try (Socket client = server.accept()) {
				System.out.println("접속됨: " + client.getInetAddress());
				
				BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream()));
				String message = in.readLine();
				System.out.println("클라이언트 : " + message);
			}
		}
		
	}

}
