# Railway 배포

저장소 루트를 서비스 Root Directory로 사용한다. `Dockerfile`은 Java 21로 엄격하게 컴파일하고 `deploy/start-server.sh`로 실행한다. `railway.toml`은 Dockerfile 빌드와 단일 복제본을 지정한다.

## 운영자가 설정할 항목

1. `Network-Game` 서비스에 이 변경이 포함된 저장소 버전을 배포한다. Root Directory는 저장소 루트이며 별도 Start Command 없이 Docker ENTRYPOINT를 사용한다. 대시보드의 기존 build/start 설정과 충돌하지 않는지 확인한다.
2. **Persistent Volume을 `/data`에 마운트하고 대시보드에서 실제 연결 상태를 확인**한다. identity는 `/data/server-identity/server.p12`와 `server.password`에 저장된다. 이 볼륨은 필수 운영 조건이며 이미지 내부 임시 파일시스템으로 대신하지 않는다.
3. 확인 후 Variables에 **`NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true`**, **`PORT=5000`**, `MAX_CLIENTS=8`, `NETWORK_GAME_DATA_DIR=/data`를 설정한다. 운영 identity 경로는 **`/data/server-identity`로 고정**된다. 이전 데이터 경로나 JVM identity 경로 설정이 있다면 정리한다. 컨테이너 기본 포트는 5000이며, 다른 포트를 쓸 때는 `PORT`와 TCP Proxy application port를 함께 바꾼다.
4. Networking에서 **TCP Proxy**를 추가한다. **Application port = 서버의 실제 `$PORT` 값**, 위 설정에서는 **5000**이다. `$PORT` 문자열이 아니라 숫자를 입력한다. 과거에 사용한 8080을 유지하려면 `PORT=8080`과 application port 8080을 함께 설정한다.
5. 복제본은 **1개**로 유지한다. 이 게임의 상태는 한 서버 메모리에 있으므로 단순 수평 확장으로 세션을 공유할 수 없다.
6. 이 raw TCP 게임 서비스에는 **HTTP Domain과 HTTP healthcheck가 필요 없다**. 기존 HTTP healthcheck가 있으면 해제한다. HTTP 요청으로 정상 동작을 검사하지 않는다.
7. 시작 로그의 `LISTENING=0.0.0.0:5000`, `LISTEN_PORT=5000`, `IDENTITY_DIR=/data/server-identity`, `REQUIRE_PERSISTENT_IDENTITY=true`, `SERVER_FINGERPRINT=<64자리>`를 확인한다. 다른 `PORT`를 설정했다면 두 포트 로그도 그 값이어야 한다. 재시작 후 지문이 같은지 확인하고 공개 지문만 클라이언트 설정으로 배포한다.

`start-server.sh`는 운영 확인값을 검사한 뒤 `0.0.0.0`으로 실행한다. Java가 `PORT`를 최우선으로 읽으며 JVM 속성이나 `--port`로 덮어쓸 수 없다. `PORT`가 없으면 기본값 5000을 사용한다. 빈 값·숫자가 아닌 값은 오류이며 운영 포트는 1~65535여야 한다. 로컬 기본 실행은 `127.0.0.1`이다. Dockerfile의 `EXPOSE 5000`은 기본 포트 설명이며 실제 listen 포트를 강제하지 않는다. Volume과 TCP Proxy는 `railway.toml`만으로 생성되지 않으므로 대시보드에서 별도로 설정한다.

## 운영 identity 검사와 한계

Docker 시작 스크립트는 `NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true`가 없으면 Java 실행 전에 종료한다. 이미지에는 이 확인값을 기본 설정하지 않는다. Java도 `RAILWAY_PROJECT_ID`, `RAILWAY_ENVIRONMENT_ID`, `RAILWAY_SERVICE_ID` 중 하나가 있는 경우 이 값을 요구하므로 별도 Start Command를 사용해도 검사가 적용된다. 운영 모드에서는 잘못된 identity 경로, loopback bind, 잘못된 포트를 인증서 생성 전에 거부한다. 명시적인 identity 경로를 받는 코드 경로에도 동일한 경로 검사가 적용된다.

**이 확인값은 운영자가 Volume을 연결·확인했다는 명시적 선언이다. Java는 Railway Volume의 실제 존재를 탐지하지 않는다.** Volume 없이 확인값만 설정하면 `/data`가 임시 파일시스템이어도 구분할 수 없다. 따라서 대시보드에서 실제 마운트를 확인하고, 배포 후 재시작 전후 지문이 같은지 검증해야 한다. 로그도 자동 마운트 검증을 수행하지 않는다고 안내하며 개인키·암호·keystore 내용은 출력하지 않는다.

## 외부 주소와 내부 포트

현재 소스의 기본 서버·GUI는 v6다. 서비스 Variables에도 `NETWORK_GAME_PROTOCOL_VERSION=6`을 명시하고 같은 버전의 서버·클라이언트를 배포한다. 기존 Variables의 `5`가 남아 있으면 서버는 v5로 실행된다. 시작 로그의 `PROTOCOL_VERSION=6`과 `RULES_VERSION=stub-1`로 실행 모드를 확인한다. 클라이언트는 같은 TCP Proxy와 서버 지문을 사용하고 `HELLO|6`으로 접속한다. v6 계정은 서버 메모리에 저장되므로 재시작하면 초기화된다. 실제 전투는 아직 스텁이다. 로컬 클라이언트 구현·검사는 Railway 배포 완료의 증거가 아니다.

아래는 `NETWORK_GAME_PROTOCOL_VERSION=5`로 명시한 기존 v5 서버의 연결 흐름이다.

```text
GameClient
  → <host>.proxy.rlwy.net:<external-port>   (Railway가 발급한 외부 endpoint)
  → Railway TCP Proxy
  → 컨테이너 0.0.0.0:$PORT                 (내부 listen 포트)
  → TLS 1.3: 클라이언트가 서버 SHA-256 fingerprint 검증
  → HELLO|5 / WELCOME|5|<player-id>
  → 게임
```

클라이언트 port에는 **TCP Proxy의 external port**를 넣는다. 컨테이너의 5000/8080이나 HTTP 도메인 포트를 넣지 않는다. 두 포트는 서로 다를 수 있다. Proxy는 TCP를 전달하며 TLS는 GameServer에서 처리한다.

클라이언트에 필요한 값은 **외부 host, 외부 port, expected server fingerprint** 세 가지다.

```powershell
$env:NETWORK_GAME_HOST = '<host>.proxy.rlwy.net'
$env:NETWORK_GAME_PORT = '<external-port>'
$env:NETWORK_GAME_SERVER_FINGERPRINT = '<SERVER_FINGERPRINT 값>'
.\FinalGame\run.ps1 -Mode client
```

기본값을 포함한 Windows 클라이언트 배포 방법과 JVM 설정은 [RUN.md](RUN.md)를 참고한다. endpoint와 지문은 코드에 하드코딩하지 않는다. 참가 코드, 기기 등록/승인 파일, 등록 폴더는 사용하지 않는다.

## 배포 후 검증과 복구

### 2.2 입력 보관·방향 공격: 서버와 클라이언트 동시 갱신

2.2의 프로토콜은 **v5**다. 현재 기본 v6와 별개인 기존 게임 경로다. `ATTACK`의 두 숫자가 목표 좌표에서 상하좌우 방향으로 바뀌었으므로
v4 클라이언트·서버와 섞어서 사용할 수 없다. 변경 소스가 포함된 저장소 버전을 Railway에 배포한 뒤
2.2 클라이언트로 접속한다. Windows GameServer.exe는 로컬 시험용이며 Railway에는 소스를 배포한다.

- 서버 변경: `MovementInput`이 틱 사이의 짧은 입력을 한 번 보관하고, `GameServer`가 틱당 한 번 소비한다.
  `GameWorld`는 네 방향 직선 발사만 허용한다. 클라이언트만 바꾸면 짧은 입력 누락은 고쳐지지 않는다.
- 기존 Volume `/data`, identity 파일, TCP Proxy, 환경변수를 유지한다. 인증서 재생성이나 데이터 migration은 없다.
- 경기 종료 후 재배포한다. 지문 유지, v5 두 클라이언트의 접속·짧은 WASD 이동·방향키 직선 공격을 확인한다.
- 되돌릴 때는 서버와 클라이언트를 모두 이전 v4 버전으로 되돌린다.
- 로컬 테스트·실행 파일 생성만으로 운영 반영이 완료되지는 않는다.

### 운영 확인

- 실제 TCP Proxy endpoint로 두 클라이언트를 동시에 연결해 채팅·이동·준비·전투를 확인한다.
- 잘못된 지문은 TLS 단계에서 거부되는지 확인한다.
- Railway에서 재시작하고 로그의 지문이 동일한지, 클라이언트가 기존 설정으로 재접속되는지 확인한다.
- 재시작하면 메모리의 게임 상태는 초기화된다. TLS identity만 영속화한다.
- `server.p12`와 `server.password`를 함께 안전하게 백업한다. private key나 암호 파일은 로그·Git·클라이언트에 노출하지 않는다.
- 손상·부분 누락·만료된 identity에서는 서버가 실패한다. 백업을 복구하거나 운영자가 명시적으로 새 identity를 만들고 모든 클라이언트의 지문을 갱신한다. 자동 회전은 하지 않는다.

이 작업은 저장소 변경이며 Railway Volume/TCP Proxy 생성이나 운영 배포를 수행하지 않는다. 외부 연결과 실제 Volume을 통한 재시작 검증은 위 설정 및 배포 후 별도로 실행해야 한다.
