import java.io.IOException;
import java.net.Socket;

public class GameClient {

	public static void main(String[] args) throws IOException {
		try (Socket socket = new Socket("localhost", 5000)) {
			System.out.println("서버에 연결됨 ");
		}
		
	}

}
