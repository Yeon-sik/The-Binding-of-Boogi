import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.util.Scanner;

public class GameClient {
	Scanner scanner = new Scanner(System.in);
	private volatile boolean running = true;
	
	
	public static void main(String[] args) throws IOException {
		GameClient game = new GameClient();
		
		Scanner scanner = new Scanner(System.in);
		try (Socket socket = new Socket("localhost", 5000)) {
			System.out.println("서버에 연결됨 ");
			
			BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));
			BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
			
			Runnable receiver = new Runnable() {
				@Override
				public void run() {
					try { 
					while(game.isRunning()) {
						String input = in.readLine();
						if (input == null) break;
						if (input.equalsIgnoreCase("bye")) break;
						
						System.out.println("서버 : " + input);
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
				String outputMessage = scanner.nextLine();
				if (!game.running) break; 
				
			out.write(outputMessage + "\n");
			out.flush();
			if (outputMessage.equalsIgnoreCase("bye")) break;
			
			
			//String message = in.readLine();
			//System.out.println("서버 : " + message);
			}
			} finally {
				game.running = false;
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
