import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Scanner;


public class GameServer {
	
	private static final int PORT = 5000; // 서버와 클라이언트 연결 포트번호
	private volatile boolean running = true;
	
	public static void main(String[] args) throws IOException {
		GameServer game = new GameServer();
		Scanner scanner = new Scanner(System.in);
		
		try(ServerSocket server = new ServerSocket(PORT)) {
			System.out.println("연결 대기 중: " + PORT);
			
			try (Socket client = server.accept()) {
				System.out.println("접속됨: " + client.getInetAddress());
				BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream()));
				BufferedWriter out = new BufferedWriter(new OutputStreamWriter(client.getOutputStream()));

				Runnable receiver = new Runnable() {
					@Override
					public void run() {
						try { 
						while(game.isRunning()) {
							String input = in.readLine();
							if (input == null) break;
							if (input.equalsIgnoreCase("bye")) break;
							
							System.out.println("클라이언트 : " + input);
						}
						
							
						} catch (IOException e) {
							System.out.println("수신 종료");
						} finally {
							boolean endedWhileRunning = game.isRunning();
							game.stopRunning();
							
							if (endedWhileRunning) {
								System.out.println("통신 종료");
							}
						}
						
					}
				};
				Thread thread = new Thread(receiver);
				thread.start();
				
				try { 
				while(game.running) {
					System.out.print("보내기>>");
				
				
				String msg = scanner.nextLine();
				if (!game.running) break;
				out.write(msg + "\n");
				out.flush();
				
				if (msg.equalsIgnoreCase("bye")) break;
				
				} 
				}finally {
					game.running =false;
				}
			}
		}
		
	}

	boolean isRunning() {
		return running;
	}

	void stopRunning() {
		running = false;
	}
}
