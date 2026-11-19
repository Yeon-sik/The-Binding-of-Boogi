package networkgame.client;

import java.io.IOException;

import networkgame.net.BoundedLineReader;
import networkgame.net.NetworkSecurity;
import networkgame.protocol.GameProtocol;
import networkgame.server.RateLimiter;

// 연결된 소켓에서 한 줄씩 읽어 GameClient에 넘기는 클라이언트 수신 작업이다.
public class ClientReceiver implements Runnable { // 클라이언트에서 서버 메시지 수신을 전담하는 작업
    private final BoundedLineReader in; // 길이·시간을 제한해 서버 메시지를 읽는 입력
    private final GameClient client; // 수신 결과 전달과 연결 종료를 담당하는 클라이언트

    public ClientReceiver(BoundedLineReader in, GameClient client) { // 수신에 사용할 입력과 클라이언트 참조 보관
        this.in = in;
        this.client = client;
    }

    // 연결 확인 응답인 PONG은 여기서 소비하고, 그 외 프레임은 GameClient로 넘긴다.
    @Override
    public void run() { // 수신 Thread에서 메시지를 읽고 종료 시 연결 정리
        String reason = "서버 연결 종료"; // 화면이나 콘솔에 전달할 종료 사유
        RateLimiter received = new RateLimiter(2048, 1024); // 최대 16명의 정상 요청을 수용하면서 과도한 응답을 제한하는 수신 한도
        try {
            String message; // 서버에서 받은 메시지 한 줄
            while (client.isRunning() && (message = in.readLine(GameProtocol.READ_TIMEOUT_MS)) != null) {
                if (!received.allow() || !NetworkSecurity.validFrame(message)) {
                    reason = "수신 메시지 제한 초과";
                    break;
                }
                if (message.equals("PONG")) {
                    continue;
                }
                client.receive(message);
                if (message.equals("BYE")) {
                    reason = "연결 종료";
                    break;
                }
            }
        } catch (IOException | RuntimeException e) {
            reason = "수신 연결 종료 또는 응답 시간 초과";
        } finally {
            client.stopRunning(reason);
        }
    }
}
