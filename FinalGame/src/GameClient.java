import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.util.Scanner;

public class GameClient {
	Scanner scanner = new Scanner(System.in);
	
	
	public static void main(String[] args) throws IOException {
		
		Scanner scanner = new Scanner(System.in);
		try (Socket socket = new Socket("localhost", 5000)) {
			System.out.println("서버에 연결됨 ");
			
			
			BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));
			String outputMessage = scanner.nextLine();
			out.write(outputMessage + "\n");
			out.flush();
		
	}

}
}