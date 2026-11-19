package networkgame;

import java.io.Console;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

// 콘솔과 파일 리디렉션에서 한글 로그를 같은 방식으로 읽고 쓸 수 있도록 입출력 인코딩을 맞춘다.
public final class ConsoleIO { // 실제 콘솔과 리디렉션 출력의 문자 인코딩을 구분
    private ConsoleIO() { } // 출력 도우미 생성 방지

    public static Charset charset() { // 콘솔에 연결되면 콘솔 인코딩, 파이프·파일이면 UTF-8 선택
        Console console = System.console(); // 현재 프로세스에 연결된 실제 콘솔
        return console == null ? StandardCharsets.UTF_8 : console.charset();
    }

    // 콘솔 입력을 별도 데몬 스레드에서 기다리고, quit를 받으면 서버에 종료를 요청한다.
    public static void startShutdownConsole(Runnable shutdown) {
        Thread reader = new Thread(() -> {
            var input = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, charset()));
            try {
                String line;
                while ((line = System.console() == null ? input.readLine() : System.console().readLine()) != null) {
                    if (line.strip().equals("quit")) { shutdown.run(); return; }
                    if (!line.isBlank()) { System.out.println("종료: quit 또는 Ctrl+C"); }
                }
            } catch (java.io.IOException e) { System.out.println("서버 콘솔 입력이 종료되었습니다."); }
        }, "ServerConsole");
        reader.setDaemon(true);
        reader.start();
    }

    public static void configure() { // 첫 로그 전에 표준 출력·오류 인코딩을 실제 실행 환경에 맞춤
        Charset encoding = charset(); // 소켓·등록 파일과 독립적인 로컬 표준 입출력 인코딩
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, encoding));
        System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err), true, encoding));
    }
}
