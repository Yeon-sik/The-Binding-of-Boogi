import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLSocket;

public class ServerReceiver implements Runnable { // 서버에서 클라이언트 한 명의 인증·송수신·종료 담당
    private record Outbound(String text) { } // 송신 큐 항목; text가 null이면 송신 종료 신호

    private final Socket transport; // TLS 잠금과 무관하게 통신을 강제 종료할 원본 TCP 소켓
    private final SSLSocket socket; // 해당 클라이언트와 연결된 TLS 소켓
    private final String playerId; // 이 연결에 서버가 배정한 플레이어 ID
    private final GameServer server; // 플레이어 상태와 요청 검증을 담당하는 공유 서버
    private final long authenticationDeadline; // TLS와 참가 인증을 모두 마쳐야 할 절대 기한
    private final BlockingQueue<Outbound> outgoing = new ArrayBlockingQueue<>(256); // 순서대로 보낼 메시지 대기열
    private final AtomicBoolean closed = new AtomicBoolean(); // 중복 종료를 막는 연결 종료 여부
    private final AtomicBoolean closeRequested = new AtomicBoolean(); // 송신 과부하 종료 작업의 중복 예약 방지
    private final RateLimiter requests = new RateLimiter(60, 30); // 연결별 전체 요청 빈도 제한
    private final RateLimiter chats = new RateLimiter(5, 2); // 연결별 채팅 요청 빈도 제한
    private volatile Thread sender; // 이 연결의 소켓 쓰기를 전담하는 Thread
    private volatile ScheduledFuture<?> deadline; // 인증 기한이 지나면 연결을 끊는 예약 작업
    private volatile String deviceId; // 연결이 주장한 기기 지문; 서명 검증 전에는 승인되지 않음

    public ServerReceiver(Socket transport, SSLSocket socket, String playerId, GameServer server, long authenticationDeadline) { // 원본 연결과 TLS·공유 서버 및 인증 기한 보관
        this.transport = transport;
        this.socket = socket;
        this.playerId = playerId;
        this.server = server;
        this.authenticationDeadline = authenticationDeadline;
    }

    void setDeadline(ScheduledFuture<?> deadline) { // accept 시점의 인증 만료 작업 등록
        this.deadline = deadline;
        if (isClosed()) {
            deadline.cancel(false);
        }
    }

    String playerId() { // 이 연결의 플레이어 ID 반환
        return playerId;
    }

    String deviceId() { return deviceId; } // 해제 대상 연결 식별
    void revokeDevice() { requestClose(); } // 서버 관리자가 승인 해제한 연결 중단

    boolean isClosed() { // 연결 종료 여부 확인
        return closed.get() || closeRequested.get();
    }

    void send(String message) { // 안전한 메시지만 송신 큐에 등록하고 과부하 연결 종료
        if (!NetworkSecurity.validFrame(message)) {
            requestClose();
            return;
        }
        if (!isClosed() && !outgoing.offer(new Outbound(message))) {
            requestClose();
        }
    }

    private void requestClose() { // 게임 상태 잠금 밖에서 과부하 연결의 소켓 종료 실행
        if (closeRequested.compareAndSet(false, true)) {
            Thread.ofVirtual().name("ConnectionClose-" + playerId).start(this::closeConnection);
        }
    }

    @Override
    public void run() { // TLS·참가 인증 후 등록하고 제한된 메시지만 처리
        boolean orderly = false; // 수신이 정상 종료되어 대기 중인 응답을 보낼 수 있는지 여부
        try {
            socket.setSoTimeout(remainingAuthenticationMillis());
            socket.startHandshake();
            BoundedLineReader in = new BoundedLineReader(socket); // 크기·UTF-8·전체 프레임 시간을 제한하는 입력
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter( // UTF-8 메시지를 보내는 출력
                    socket.getOutputStream(), StandardCharsets.UTF_8));
            String authentication = in.readLine(remainingAuthenticationMillis()); // 최초 프레임으로 받은 참가 인증 요청
            String[] fields = authentication == null ? new String[0] : authentication.split("\\|", -1); // 명령·버전·참가 비밀값
            if (fields.length != 4 || !fields[0].equals("AUTH") || !fields[1].equals(GameProtocol.VERSION)
                    || !server.authenticate(fields[2]) || !fields[3].matches("[a-f0-9]{64}")) {
                out.write("ERROR|AUTH_FAILED\n");
                out.flush();
                return;
            }
            deviceId = fields[3];
            DeviceRegistration device = server.registeredDevice(deviceId); // 호스트가 미리 승인한 공개키
            if (device == null) { out.write("ERROR|DEVICE_NOT_REGISTERED\n"); out.flush(); return; }
            String nonce = NetworkSecurity.newToken(); // 이 연결에서만 사용할 192비트 확인값
            out.write("CHALLENGE|" + nonce + "\n"); out.flush();
            String proof = in.readLine(remainingAuthenticationMillis()); // 비밀키 보유를 증명하는 서명
            NetworkSecurity.JoinCode code = NetworkSecurity.parseJoinCode(server.joinCode()); // 서버·접속 코드에 묶을 인증 문맥
            if (proof == null || !proof.startsWith("PROOF|")
                    || !DeviceAuthentication.verify(device.publicKey(), DeviceAuthentication.challenge(code.fingerprint(), code.token(), deviceId, nonce), proof.substring(6))) {
                out.write("ERROR|DEVICE_AUTH_FAILED\n"); out.flush(); return;
            }
            remainingAuthenticationMillis();
            sender = new Thread(() -> writeMessages(out), "ClientSender-" + playerId);
            sender.setDaemon(true);
            sender.start();
            if (!server.register(this)) { out.write("ERROR|DEVICE_NOT_REGISTERED\n"); out.flush(); return; }
            cancelDeadline();
            String message; // 클라이언트에서 받은 메시지 한 줄
            while (!isClosed() && (message = in.readLine(GameProtocol.READ_TIMEOUT_MS)) != null) {
                if (!NetworkSecurity.validFrame(message) || !requests.allow()) {
                    break;
                }
                if (message.equals("PING")) {
                    send("PONG");
                    continue;
                }
                if (message.equalsIgnoreCase("bye")) {
                    send("BYE");
                    orderly = true;
                    break;
                }
                if ((message.startsWith("CHAT|") || !message.contains("|")) && !chats.allow()) {
                    break;
                }
                server.receive(this, message);
            }
        } catch (IOException | java.security.GeneralSecurityException e) {
            if (!isClosed()) {
                System.out.println("통신 종료 " + playerId + " (연결·입력 검증 실패)");
            }
        } finally {
            cancelDeadline();
            server.unregister(this);
            if (orderly && !isClosed() && sender != null && outgoing.offer(new Outbound(null))) {
                try {
                    sender.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            closeConnection();
            server.connectionFinished(this);
        }
    }

    private int remainingAuthenticationMillis() throws SocketTimeoutException { // TLS를 포함한 인증 전체 시간 예산 계산
        long remaining = authenticationDeadline - System.nanoTime(); // 인증 기한까지 남은 나노초
        if (remaining <= 0) {
            throw new SocketTimeoutException("인증 제한 시간 초과");
        }
        return (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining));
    }

    private void cancelDeadline() { // 인증 완료 또는 종료 시 기한 감시 예약 취소
        ScheduledFuture<?> task = deadline; // 현재 연결에 등록된 인증 만료 작업
        if (task != null) {
            task.cancel(false);
        }
    }

    private void writeMessages(BufferedWriter out) { // 송신 Thread에서 대기 메시지에 줄바꿈을 붙여 전송
        try {
            while (!isClosed()) {
                Outbound message = outgoing.take(); // 큐에서 꺼낸 다음 송신 항목
                if (message.text() == null) {
                    break;
                }
                out.write(message.text());
                out.write("\n");
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } finally {
            closeConnection();
        }
    }

    void closeConnection() { // 원본 TCP부터 닫아 TLS 대기를 해제하고 별도 작업에서 TLS 정리
        if (closed.compareAndSet(false, true)) {
            cancelDeadline();
            try {
                transport.close();
            } catch (IOException e) {
                System.out.println("연결 정리 실패 " + playerId);
            }
            if (sender != null) {
                sender.interrupt();
            }
            Thread.ofVirtual().name("TlsCleanup-" + playerId).start(this::closeTls);
        }
    }

    private void closeTls() { // 원본 연결 종료 후 TLS 내부 정리를 인증 감시와 분리
        try {
            socket.close();
        } catch (IOException e) {
            System.out.println("TLS 정리 실패 " + playerId);
        }
    }
}
