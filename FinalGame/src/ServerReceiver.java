import java.io.BufferedReader;
import java.io.IOException;

public class ServerReceiver implements Runnable {
	private BufferedReader in;
	private GameServer server;
	
	@Override
	public void run() {
		try { 
		while(server.isRunning()) {
			String input = in.readLine();
			if (input == null) break;
			if (input.equalsIgnoreCase("bye")) break;
			
			System.out.println("클라이언트 : " + input);
		}
		
			
		} catch (IOException e) {
			System.out.println("수신 종료");
		} finally {
			boolean endedWhileRunning = server.isRunning();
			server.stopRunning();
			
			if (endedWhileRunning) {
				System.out.println("통신 종료");
			}
		}
		
	}	
	
	ServerReceiver(BufferedReader in, GameServer server) {
		this.in = in;
		this.server = server;
	}
}
