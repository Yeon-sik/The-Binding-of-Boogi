# Windows 서버·클라이언트 배포

서버 프로그램을 실행한 PC가 게임 서버다. 같은 PC에서 클라이언트를 여러 개 실행할 수 있다. 서버 임대·유료 인증서·유료 서비스 계정은 필요하지 않다. 현재 배포 버전은 **0.7.0**이며 서버 GameLoop가 이동 목표를 최소 50ms 간격으로 최대 16px씩 반영한다.

## 같은 PC에서 실행

1. 배포 폴더에서 `GameServer/GameServer.exe`를 실행한다. 서버가 자체 TLS 인증서를 만드는 동안 몇 초 기다린다.
2. 서버 콘솔에 표시된 `JOIN_CODE` 값을 복사한다. 이 값에는 접속 권한과 서버 확인 정보가 담기므로 초대할 참가자에게만 전달한다.
3. `GameClient/GameClient.exe`를 실행한다. 서버 주소 `127.0.0.1`, 포트 `5000`, 접속 코드를 입력하고 연결한다.
4. 같은 `GameClient.exe`를 다시 실행하여 다른 플레이어로 접속한다. 이동과 채팅이 양쪽 창에 반영되는지 확인한다.
5. 서버를 종료하면 접속이 끊어진다. 서버를 다시 시작하면 새 접속 코드를 사용한다.

기본 서버는 `127.0.0.1`에서만 접속을 받는다. 이 모드는 같은 PC 전용이므로 외부 접속을 위한 방화벽 인바운드 예외나 포트포워딩이 필요하지 않다. 프로그램은 방화벽이나 공유기 설정을 변경하지 않는다.

서버는 콘솔 창으로 상태를 보여 주고, 클라이언트는 게임 창만 연다. 유료 코드 서명 인증서는 사용하지 않아 Windows에서 게시자를 확인할 수 없다는 안내가 나올 수 있다. 신뢰하는 배포 경로에서 받은 파일인지 확인한다.

## 전달할 파일

`GameServer.exe` 또는 `GameClient.exe` 하나만 복사하면 실행되지 않는다. 해당 프로그램의 **폴더 전체**를 압축하여 전달한다.

```text
GameServer/                  GameClient/
  GameServer.exe               GameClient.exe
  app/                         app/
  runtime/                     runtime/
  README.md                    README.md
  RUNTIME-NOTICE.txt            RUNTIME-NOTICE.txt
```

각 폴더에 필요한 Java 런타임이 들어 있다. 실행하는 PC에 Java를 별도로 설치하거나 `JAVA_HOME`을 설정할 필요가 없다. Windows 패키지는 Windows에서만 실행하며, 해당 런타임의 CPU 아키텍처에 맞는 PC가 필요하다.

## 다른 PC의 접속

LAN 연결은 서버 PC에 실제 할당된 내부 IP를 명시하여 연다. 예시 주소는 사용자의 실제 주소로 바꾼다.

```powershell
.\GameServer.exe --bind 192.168.0.10 --port 5000 --max-clients 8
```

같은 공유기의 클라이언트는 이 내부 IP·포트·접속 코드를 입력한다. Windows 방화벽이 막는 경우에만 게임 서버 프로그램, TCP 포트, 허용할 참가자 IP 범위를 좁혀 수동 설정한다. 방화벽 전체 해제와 공유기 DMZ 설정은 필요하지 않다.

이렇게 LAN 주소로 서버를 열었을 때는 서버 PC에서 실행한 클라이언트도 같은 내부 IP를 입력한다.

다른 인터넷망에서는 라우터가 서버 PC로 TCP 접속을 전달하거나, 참가자만 접근할 수 있는 무료 가상 LAN 경로가 필요하다. 그 경로의 접근 정책도 게임 포트로 한정한다. 기본 같은-PC 모드만 실행해서 인터넷에 자동 공개되지는 않는다.

TLS와 접속 코드를 사용하더라도 서버 주소를 공개하면 접속 시도 자체에 따른 네트워크 부하를 완전히 막을 수는 없다. 접속 코드는 게임 채팅·저장소·공개 캡처에 남기지 않는다. 종료 후 외부 접속용 방화벽 예외·포트포워딩이 계속 필요한지 확인한다.

2026-10-23 사용자 실기기 확인: Phase 7 사전 배포본에서 같은 와이파이를 사용하는 노트북과 데스크톱의 P1·P2 동시 접속에 성공했다. 이 세션에서 안내한 서버 주소는 `192.168.55.85:5000`이다. 실제 적용한 방화벽 규칙과 다른 인터넷망에서의 접속은 별도로 확인해야 한다. 이 기록은 두 PC의 접속 성공에 대한 사용자 확인이며, 이동·채팅의 장시간 안정성 시험이나 0.7.0의 LAN 재시험 결과를 포함하지 않는다.

## 배포본 업데이트

새 ZIP을 별도 폴더에 풀고 전체 폴더를 사용한다. 이전 EXE를 계속 실행하면 이전 서버 로직이 동작한다. 새 서버를 같은 주소·포트로 실행하려면 이전 서버를 종료한 뒤 새 `GameServer.exe`를 실행하고 새 접속 코드를 참가자에게 전달한다. 이 작업 자체가 실행 중인 서버를 자동 교체하지는 않는다.

Windows 방화벽 규칙이 서버 EXE의 전체 경로를 대상으로 한다면, 새 서버 경로로 좁은 허용 규칙을 갱신하고 사용하지 않는 이전 규칙을 정리한다. 같은 `MOVE/STATE` 형식을 유지하므로 사전 배포 클라이언트도 접속할 수 있지만 제출·시험할 때는 같은 0.7.0 배포 폴더의 서버·클라이언트를 함께 사용하는 편이 명확하다.

## 소스에서 개발 실행

저장소 루트에서 PowerShell 창별로 실행한다. JDK 21 이상과 `keytool`이 필요하다.

```powershell
.\FinalGame\run.ps1 -Mode server
.\FinalGame\run.ps1 -Mode client
.\FinalGame\run.ps1 -Mode client
```

선택 매개변수는 `-ServerHost`, `-Port`, `-BindAddress`, `-MaxClients`, `-JdkHome`, `-JoinCode`다. GUI에서는 접속 코드 필드로 입력하는 것이 편하다. 콘솔 모드도 `-Mode console`로 실행할 수 있다. 스크립트에 코드를 전달하면 Java 명령행 대신 자식 프로세스의 `NETWORK_GAME_JOIN_CODE` 환경 변수에 넣는다. 공유 PC에서는 코드가 포함된 PowerShell 명령을 기록에 남기지 않는다.

매 실행의 컴파일 산출물은 `FinalGame/build/`의 고유 하위 폴더에 저장한다. 기존 `FinalGame/bin/`을 덮어쓰지 않는다.

## 배포본 생성

```powershell
.\FinalGame\package.ps1 -JdkHome 'C:\Users\nwhck\.jdks\openjdk-24.0.1' `
    -RuntimeHome 'C:\Program Files\Android\Android Studio\jbr' -Zip
```

두 경로는 이 개발 PC에서 확인한 예시다. 다른 PC에서는 설치한 무료 OpenJDK의 실제 경로로 바꾼다. `-JdkHome`은 `javac`, `jar`, `jpackage`가 있는 JDK 21 이상이며, `-RuntimeHome`은 Java 21 이상과 `bin/keytool.exe`가 있는 런타임이다. `-Zip`은 각 배포 폴더의 ZIP도 만든다. 자동 다운로드·시스템 설치·유료 서비스를 사용하지 않는다.

`--release 21 -Xlint:all -Werror` 컴파일 후 Windows `app-image`를 만든다. 설치 프로그램 형식의 EXE/MSI를 만드는 것이 아니므로 WiX 설치가 필요 없다. 기본값을 사용하면 패키징 JDK와 동봉 런타임을 별도로 찾으며, 가능한 경우 이 PC의 Java 21 런타임을 동봉한다.

출력은 `FinalGame/dist/<시각-고유값>/`에 저장하고 이전 배포본은 삭제하거나 덮어쓰지 않는다. `build-info.json`에는 Java 버전·코드 해시가 들어 있다. 접속 코드는 패키지에 넣지 않는다.

서버는 TLS 인증서를 만들 때 동봉 런타임의 `keytool`을 사용한다. 기본 `jpackage` 런타임 생성은 이 실행 도구를 제거할 수 있어서, 이 스크립트는 지정한 런타임을 통째로 복사하고 양쪽 폴더의 Java·keytool 실행을 검사한다.

런타임의 `legal/` 및 `release`를 보존한다. OpenJDK 계열 런타임은 GPLv2 + Classpath Exception 및 구성 요소별 라이선스를 따르며, 재배포 시 해당 고지와 소스 제공 조건도 따른다. 현재 PC에서 패키징에 성공했다는 것은 런타임이 최신 보안 패치라는 뜻이 아니다. 최종 제출·외부 배포 전 유지보수되는 Java 21 이상 런타임으로 버전을 확인하여 다시 패키징한다.

## 보안 수용 테스트

```powershell
.\FinalGame\test\run-security.ps1
```

현재 보안 프로토콜의 `SecurityAcceptanceTest.java`만 게임 소스와 함께 엄격하게 컴파일하고 실행한다. 이전 Phase 테스트는 프로토콜 변경 전의 자료이므로 이 테스트에 섞지 않는다.

생성한 실제 실행 파일은 Python 3으로 `FinalGame/test/smoke-packaged.py <배포 폴더>`를 실행해 검증한다. 설치 Java 경로를 제거한 상태에서 서버 EXE 하나와 클라이언트 EXE 두 개를 콘솔 모드로 띄우고 참가 인증·채팅·틱별 이동 상한·중간 좌표 일치·종료를 확인한다. 시작한 시험 런처의 자식 프로세스까지 정리한 뒤 결과를 배포 폴더의 `packaged-smoke-result.json`에 저장한다. GUI 입력·화면은 위 Java 보안 시험의 실제 Swing 패널 검증으로 확인한다.

## 공식 근거

- [jpackage: 배포 이미지와 런타임 포함](https://docs.oracle.com/en/java/javase/24/jpackage/packaging-overview.html)
- [Oracle: OpenJDK 라이선스 안내](https://www.oracle.com/java/technologies/javase/jdk-faqs.html)
- [JetBrains Runtime: OpenJDK 기반 런타임과 소스](https://github.com/JetBrains/JetBrainsRuntime)
