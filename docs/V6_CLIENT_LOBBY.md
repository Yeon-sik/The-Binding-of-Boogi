# v6 실제 클라이언트와 대기실

2026-11-08에 회원가입·로그인, 방 찾기·생성·입장, 대기실을 v6에 연결했다. 2026-11-11에 기본 2스테이지 `MvpGameModule`과 `MvpGameScreen`을 연결했다. 계정은 서버 메모리에 저장한다.

## 실행

서버와 클라이언트는 별도 PowerShell에서 실행한다. JDK 21 이상이 필요하다.

```powershell
.\FinalGame\run.ps1 -Mode server
# 서버 로그의 SERVER_FINGERPRINT를 다음 명령에 넣는다.
.\FinalGame\run.ps1 -Mode client -ServerFingerprint '<64자리 서버 지문>'
```

두 번째 클라이언트에서도 같은 지문으로 연결하고 서로 다른 계정을 사용한다. 계정 아이디는 영문·숫자·밑줄 3~24자, 비밀번호는 8~128자다. 회원가입 후 같은 정보로 로그인한다. 기존 v5 게임은 양쪽 모두 `-ProtocolVersion 5`로 실행한다. 콘솔 클라이언트는 v5 전용이다. 배포한 이전 v6와도 방 목록 필드가 다를 수 있으므로 같은 소스 버전으로 서버와 클라이언트를 갱신한다.

## 사용할 수 있는 기능

- 서버 지문을 검증하는 TLS 연결, 연결 진행 중 취소, 오류 안내와 재접속.
- 회원가입, 중복 가입·틀린 비밀번호·중복 로그인 거절. 로그인·연결 종료 시 비밀번호 입력란 정리.
- 방 이름·ID 검색, 새로고침/F5, 생성·인원·진행 상태의 실시간 목록 갱신. 갱신 중 작성 내용·선택 유지.
- 이름이 있는 방 생성과 생성자 자동 입장. 방 ID는 서버가 순차 발급한다.
- 최대 두 명 입장, 정원·경기 중 입장 거절. 오래된 목록에서 시도한 입장도 서버가 다시 검사한다.
- 자기 참가자 표시, 두 명의 준비·준비 취소, 전원 준비 시 실제 게임 화면 전환과 캐릭터 배치.
- WASD 이동과 방향키 공격을 서버가 처리하고 두 클라이언트에 표시한다. 키를 유지하면 이동 요청은 50ms, 공격 요청은 150ms 간격으로 갱신한다.
- 방을 나가도 로그인과 연결 유지. 경기 중 퇴장·연결 종료는 해당 경기를 취소한다.
- 기본 R1·R2는 유지하고 생성 방은 마지막 참가자가 떠나면 정리한다. 서버 최대 16개 방, 방 이름 32자/UTF-8 96바이트 이하.

## 구현 경계

| 파일 | 책임 |
|---|---|
| `RoomClientPanel` | 연결·로그인·방 목록·생성·대기실 Swing 컨트롤. 기본 980×720, 최소 창 840×640 |
| `RoomClientSession` | EDT 상태 변경, 요청 번호·응답 짝짓기, 유한 수신 큐, 이전 연결 콜백 차단, 요청 기한, heartbeat |
| `GameClient` | 기존 TLS 지문 검증·송수신 큐 재사용. 명시한 5/6 handshake, 기본 GUI는 v6 |
| `RoomCodec` | `CREATE_ROOM`, 이름을 포함한 목록, 제어문자·길이·프레임 크기 검사 |
| `RoomService` | 인증된 세션의 방 생성·입장·정리, `ROOMS` 변경 알림 |
| `RoomMatchReplica` | 이벤트 원장과 스냅샷 체크포인트 검증. 검증 후에만 화면 전달 |

`GameClient`는 `RoomClientPanel`에 `MvpGameScreen`을 전달한다. 패널은 EDT에서 `enterRoom`·`showLobby`·`showGame`·`leaveRoom`을 호출한다. 입력 sink는 마지막 검증 스냅샷의 경기·스테이지 ID와 요청 번호를 붙인다. 경기 종료나 취소 시 대기실을 표시한다.

프로토콜 형식은 [CONTRACT.md 5절](CONTRACT.md#5-입력과-응답-계약)을 따른다. 고정 방 탐험 모드는 지도와 문 상태의 전송을 추가로 요구한다.

## 검증

2026-11-11 기본 2스테이지 통합 검사에서 `run-weekly.ps1`의 실제 v6 서버를 통해 두 스테이지를 클리어했다. Windows에서는 패키징된 `GameServer.exe`와 서로 다른 `GameClient.exe` 두 프로세스를 사용했다. 각 실행 파일의 실제 Swing 컨트롤과 키 바인딩을 테스트 계정으로 호출해 같은 방의 준비·게임 화면 전환, P1·P2의 개별 이동·공격과 양방향 동기화를 확인했다. 이동과 공격을 18초간 유지하는 동안 두 연결에서 같은 경기가 진행됐다.

Windows / Java 21, 2026-11-08. 모든 Java 컴파일은 `--release 21 -Xlint:all -Werror`를 사용한다. TLS 검사는 loopback 소켓 권한이 있는 환경에서 실행한다.

| 명령 | 확인한 범위 |
|---|---|
| `FinalGame/test/run-lobby.ps1` | 실제 Swing 컨트롤과 v6 TLS: 가입·중복 계정·잘못된 비밀번호·중복 세션, 방 생성·한글 검색·입장, 실시간 목록, 정원 초과, 준비·취소·시작, 검증 스냅샷과 입력 sink, 스텁 2스테이지·재시작·이탈 취소, 방 정리·연결 취소·재접속, 30초 초과 유휴 연결, 잘못된 지문 거절 |
| `FinalGame/test/run-weekly.ps1` | 별도 GameServer 프로세스, v6 Codec·원장 변조/누락/중복, TLS 세션·방 격리·스텁 경기 |
| `FinalGame/test/run-auth.ps1` | 메모리 계정·비밀번호 해시·동시 중복 가입 |
| `FinalGame/test/run-room.ps1` | 방 실행부 8개 그룹: 정원·순서·입력 상한·이탈·두 방 격리·예외 격리 |
| `FinalGame/test/run-m0.ps1` | 공통 계약 8개 그룹·B 스크립트 회귀 3건 |
| `FinalGame/test/run-security.ps1` | 배포 3개 그룹 및 보안 17개 그룹. 기본 v6 시작·실제 포트, 기존 v5 TLS·Swing·입력 제한·지문·취소·heartbeat |
| `FinalGame/test/run-prototype.ps1` | 기존 v5 전투·모델·실제 TLS 두 명·Swing 회귀 5개 그룹 |
| `FinalGame/test/run-presentation.ps1` | 기존 v5 보간·키 입력·짧은 입력·TLS 갱신 주기 |

로그인·방 목록·검색 결과 없음·대기실 렌더 PNG는 각 `FinalGame/build/lobby-test-*` 폴더에 저장한다. `-Preview`는 검사 후 최소 크기 대기실/로그인과 기본 크기 목록 창을 유지한다. 출력 폴더에 `close-preview` 파일을 만들면 연결·창·검사 서버를 종료한다. 실제 게임 검증은 스텁을 사용했다는 한계를 유지한다.
