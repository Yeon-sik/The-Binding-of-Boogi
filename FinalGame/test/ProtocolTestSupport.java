import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLSocket;

public final class ProtocolTestSupport {
    private ProtocolTestSupport() { }
    public static void server(SSLSocket socket, BoundedLineReader reader) throws IOException {
        if (!socket.getSession().getProtocol().equals("TLSv1.3")
                || !("HELLO|" + GameProtocol.VERSION).equals(reader.readLine(5000))) {
            throw new IOException("Expected TLS 1.3 and HELLO");
        }
    }

    static Process launch(Path output, Map<String, String> env, List<String> properties, String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(List.of("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8"));
        command.addAll(properties);
        command.addAll(List.of("-cp", System.getProperty("java.class.path")));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().keySet().removeIf(key -> key.startsWith("RAILWAY_") || key.startsWith("NETWORK_GAME_")
                || List.of("PORT", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS").contains(key));
        builder.environment().putAll(env);
        return builder.start();
    }
}
