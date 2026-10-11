import java.io.BufferedReader;
import java.io.IOException;

public class ClientReceiver implements Runnable {
	private BufferedReader in;
	private GameClient client;
	
	@Override
	public void run() {
		try { 
		while(client.isRunning()) {
			String input = in.readLine();
			if (input == null) break;
			if (input.equalsIgnoreCase("bye")) break;
			
			System.out.println("서버 : " + input);
		}
		
			
		} catch (IOException e) {
			System.out.println("수신 종료");
		} finally {
			boolean endedWhileRunning = client.isRunning();
			client.stopRunning();
			
			if (endedWhileRunning) {
				System.out.println("통신 종료");
			}
		}
		
	}	
	
	ClientReceiver(BufferedReader in, GameClient client) {
		this.in = in;
		this.client = client;
	}
}
