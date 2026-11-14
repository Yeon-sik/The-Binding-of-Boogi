# 네트워크 협동 게임

Java 21·Swing 기반의 네트워크 협동 게임이다. 기본 v7 클라이언트에서 회원가입·로그인 → 방 찾기·만들기 → 입장·대기실 → 두 명 준비 → 2스테이지 협동 게임을 실행한다. 서버를 실행한 PC가 게임을 운영하며 외부 인증 서비스는 사용하지 않는다.

## 핵심 기능

- v7: 가입·로그인, 이름/ID로 방 찾기, 방 생성과 자동 입장, 두 명 대기실·준비 취소·퇴장·재접속.
- 방 목록은 생성·인원·경기 상태가 바뀔 때 서버에서 갱신하며, 마지막 참가자가 나간 생성 방은 정리한다.
- v7는 `MvpGameModule`의 기본 2스테이지 전투와 `MvpGameScreen`을 사용한다. 두 명이 준비하면 각자 배정된 캐릭터로 시작한다.
- v7 계정은 서버의 SQLite에 저장한다. 고정 방 탐험은 `FinalGame/run-mvp-preview.ps1`로 로컬에서 실행한다.
- 기존 v5의 WASD 이동·방향키 발사·아이템·3웨이브 게임은 `-ProtocolVersion 5`로 별도 실행한다.
- 연속 이벤트 순번과 SHA-256 연결 기록으로 클라이언트의 경기 기록 일관성을 확인한다.
- TLS 1.3과 서버 인증서 SHA-256 fingerprint를 검증하고 HELLO/WELCOME으로 프로토콜 버전을 확인한다. 서버 identity는 재시작 후에도 유지된다.
- 같은 PC의 여러 클라이언트도 각각 별도의 플레이어로 접속한다.

## 소스 구조

| 위치·구성 | 역할 |
|---|---|
| `FinalGame/src/GameServer`, `ServerReceiver`, `GameLoop` | 연결·요청 검증·서버 갱신 |
| `GameWorld`, `GameRules`, `WorldSnapshot` | 전투 규칙·승패·공유 상태 |
| `EventLedger`, `LedgerEntry`, `LedgerReplica`, `GameSession` | 이벤트 기록·복제 검증 |
| `GameClient`, `ClientReceiver`, `GameClientPanel` | 접속·입력·채팅·Swing 화면 |
| `RoomClientPanel`, `RoomClientSession` | 기본 v7 인증·방 목록·생성·대기실과 요청·수신 상태 |
| `RoomService`, `RoomRuntime`, `RoomCodec` | 인증 세션, 방 생성·정리, 방 실행 순서와 v7 전송 |
| `ArenaRenderer` | v5의 캐릭터·적·총알·아이템 표현. 새 화면 디자인의 참고 코드 |
| `BoogiSprites`, `PlayerAnimation`, `PlayerSpriteRenderer` | 상상부기 공통 후드·걷기/공격 합성·독립 재생 주기 |
| `MovementInput`, `WorldPresentation` | 짧은 이동 입력 보관·화면 좌표 보간 |
| `ConnectionSettings`, `NetworkSecurity`, `IdentityStorage`, `BoundedLineReader`, `RateLimiter` | 중앙 설정·영속 TLS identity·입력 제한 |
| `FinalGame/test/` | 현재 기능의 자동 회귀 검사 |
| `FinalGame/run.ps1`, `package.ps1` | 소스 실행·Windows 배포 생성 |

현행 v5 화면은 `ArenaRenderer`와 `GameClientPanel`에 있다. M1부터 새 게임 화면은 `GameScreen` 구현으로 만들고, 병렬 작업 동안 v5 게임·화면 파일은 동결한다([파일 소유와 동결 규칙](docs/M0_IMPLEMENTATION.md)). 모든 Java 소스는 `FinalGame/src/`에 있다.

병렬 개발을 위한 [공통 계약](docs/CONTRACT.md)과 [MVP 완성 단계](docs/MVP_PLAN.md)를 별도로 정리했다. 로그인·대기실과 기본 게임의 통합 및 검증 범위는 [v7 클라이언트 검증](docs/V6_CLIENT_LOBBY.md)을 따른다.

A/B는 [M0 확정·작업 시작·기능별 모듈 검사 안내](docs/M0_HANDOFF.md)에서 공통 기준 커밋, 담당별 첫 작업, 현재 실행 가능한 검사와 추가할 검사를 확인한다.

## 실행과 검사

[실행 방법과 서버 지문 설정](RUN.md)을 따른다. 개발에는 JDK 21 이상이 필요하며, Windows 배포본은 Java 런타임을 포함한다.

```powershell
.\FinalGame\test\run-lobby.ps1
.\FinalGame\test\run-auth.ps1
.\FinalGame\test\run-room.ps1
.\FinalGame\test\run-weekly.ps1
.\FinalGame\test\run-m0.ps1
.\FinalGame\test\run-mvp-game.ps1
.\FinalGame\test\run-security.ps1
.\FinalGame\test\run-prototype.ps1
.\FinalGame\test\run-presentation.ps1
.\FinalGame\test\run-player-animation.ps1
```

기본 접속은 같은 PC 전용이다. LAN·다른 인터넷망 접속 조건은 실행 안내에 정리했다. 생성된 빌드·배포 파일과 서버 identity 파일은 저장소에 포함하지 않는다.

Railway 배포와 TCP Proxy/Volume 설정은 [RAILWAY.md](RAILWAY.md)를 참고한다.
