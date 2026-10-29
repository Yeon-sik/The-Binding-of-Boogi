import java.io.IOException;
import javax.net.ssl.SSLSocket;

public final class ProtocolTestSupport {
    private ProtocolTestSupport() { }
    public static void server(SSLSocket socket, BoundedLineReader reader) throws IOException {
        if (!socket.getSession().getProtocol().equals("TLSv1.3")
                || !("HELLO|" + GameProtocol.VERSION).equals(reader.readLine(5000))) {
            throw new IOException("Expected TLS 1.3 and HELLO");
        }
    }
}
