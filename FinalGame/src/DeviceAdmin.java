import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public final class DeviceAdmin { // 폴더 승인 기준을 덮어쓰지 않는 서버 로컬 종료 입력
    private DeviceAdmin() { } // 도우미 생성 방지

    public static void startConsole(GameServer server) { // 종료만 지원하고 기기 관리는 폴더로 안내
        Thread admin = new Thread(() -> { // 로컬 종료 요청을 읽는 Thread
            BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)); // 파이프 실행 시 입력
            try {
                String line; // 호스트의 로컬 입력
                while ((line = System.console() == null ? reader.readLine() : System.console().readLine()) != null) {
                    if (line.strip().equals("quit")) { server.close(); return; }
                    if (!line.isBlank()) { System.out.println("기기는 approved-devices 폴더에서 관리합니다. 종료: quit 또는 Ctrl+C"); }
                }
            } catch (IOException e) { System.out.println("서버 관리 입력이 종료되었습니다."); }
        }, "ServerConsole");
        admin.setDaemon(true); admin.start();
    }
}
