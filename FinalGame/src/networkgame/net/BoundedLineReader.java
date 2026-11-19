package networkgame.net;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import networkgame.protocol.GameProtocol;

// 소켓에서 받은 바이트를 줄 단위로 읽으며 허용한 길이 안의 UTF-8 프레임만 반환한다.
public final class BoundedLineReader { // 메모리와 시간을 제한하며 UTF-8 메시지를 읽는 수신기
    private final Socket socket; // 읽기 제한 시간을 적용할 연결
    private final BufferedInputStream input; // 고정 크기로 미리 읽는 입력 버퍼
    private final byte[] bytes = new byte[GameProtocol.MAX_FRAME_BYTES]; // 한 메시지의 고정 크기 저장 공간

    public BoundedLineReader(Socket socket) throws IOException { // 연결 하나의 입력을 독점하여 사용
        this.socket = socket;
        input = new BufferedInputStream(socket.getInputStream(), GameProtocol.MAX_FRAME_BYTES);
    }

    // 줄바꿈까지 바이트를 모으면서 전체 수신 마감을 지키고, 완성된 줄만 UTF-8로 해석한다.
    public String readLine(int timeoutMillis) throws IOException { // 크기·전체 대기·부분 전송 시간을 제한하여 한 줄 반환
        if (timeoutMillis < 1) {
            throw new IllegalArgumentException("읽기 제한 시간이 필요합니다.");
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis); // 이번 메시지 전체 수신 마감
        int count = 0; // 현재 받은 바이트 수
        while (true) {
            long remaining = deadline - System.nanoTime(); // 마감까지 남은 시간
            if (remaining <= 0) {
                throw new SocketTimeoutException("메시지 수신 시간 초과");
            }
            socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            int value = input.read(); // 다음 바이트 또는 연결 종료 표시
            if (value < 0) {
                if (count == 0) {
                    return null;
                }
                throw new EOFException("끝나지 않은 메시지");
            }
            if (value == '\n') {
                int length = count > 0 && bytes[count - 1] == '\r' ? count - 1 : count; // CRLF도 한 줄로 처리
                try {
                    String message = StandardCharsets.UTF_8.newDecoder() // 잘못된 UTF-8을 대체하지 않고 거절
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes, 0, length)).toString();
                    if (!NetworkSecurity.validFrame(message)) {
                        throw new IOException("허용되지 않는 메시지 문자");
                    }
                    return message;
                } catch (CharacterCodingException e) {
                    throw new IOException("잘못된 UTF-8 메시지", e);
                }
            }
            if (count == bytes.length) {
                throw new IOException("메시지 크기 제한 초과");
            }
            if (count == 0) {
                deadline = Math.min(deadline, System.nanoTime()
                        + TimeUnit.MILLISECONDS.toNanos(GameProtocol.HANDSHAKE_TIMEOUT_MS));
            }
            bytes[count++] = (byte) value;
        }
    }
}
