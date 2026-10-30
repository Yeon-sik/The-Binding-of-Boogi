# Network Game | Project Detail

> 이 문서는 네트워크 협동 게임의 서버 권위 구조, 프로토콜, 보안 경계와 검증 범위를 설명한다. 빠른 소개는 [Project_Intro.md](./Project_Intro.md)를 참고한다.

| 항목 | 내용 |
| --- | --- |
| 문서 상태 | Active |
| 기준 source revision | `main@91f2e68fa597cb5e8f498083de3834ea38034ef9` |
| 구현 근거 | README, RUN, RAILWAY, tracked source/tests |
| 검증 등급 | Repository evidence 중심. 이번 문서 작업에서 테스트 재실행 없음 |

## 1. 시스템 목적

이 프로젝트는 여러 플레이어가 같은 세계를 공유하는 상황에서 **누가 게임 상태의 최종 권위를 가지는가**를 명확히 하는 데 초점을 둔다. 클라이언트가 자기 상태를 확정하지 않고 입력을 서버에 보내며, 서버가 world state를 갱신하고 결과를 모든 클라이언트에 배포한다.

## 2. 주요 구성

```text
Client input / chat
  → ServerReceiver
  → validation / rate limit
  → GameWorld + GameRules
  → GameLoop
  → WorldSnapshot + EventLedger
  → ClientReceiver
  → GameClientPanel / ArenaRenderer
```

주요 책임은 다음처럼 나뉜다.

- `GameServer`, `ServerReceiver`, `GameLoop`: 연결, 요청 검증, tick 갱신
- `GameWorld`, `GameRules`, `WorldSnapshot`: 전투 규칙과 canonical state
- `EventLedger`, `LedgerEntry`, `LedgerReplica`, `GameSession`: 이벤트 순번과 복제 검증
- `GameClient`, `ClientReceiver`, `GameClientPanel`: 입력, 접속, 채팅, UI
- `NetworkSecurity`, `IdentityStorage`, `BoundedLineReader`, `RateLimiter`: 인증과 입력 경계

## 3. 서버 권위와 동기화

클라이언트는 이동·공격 의도를 보내지만 실제 위치, projectile, 피격, 체력, 아이템 획득과 승패는 서버가 확정한다. 이 구조는 여러 클라이언트가 동시에 다른 결론을 내리는 것을 줄이고, 게임 규칙을 한 곳에서 적용할 수 있게 한다.

서버는 갱신된 world state를 snapshot으로 전달하고, 클라이언트는 그 상태를 화면에 반영한다. 같은 PC에서 여러 클라이언트를 실행해도 각 연결은 별도 player identity를 가진다.

## 4. 이벤트 일관성

경기 중 이벤트에는 연속 sequence와 이전 기록을 이어 받는 SHA-256 연결 값을 둔다. 클라이언트 replica는 전달받은 기록의 순서와 chain을 확인해 누락·순서 변경을 탐지할 수 있다.

이 구조는 블록체인 합의나 위변조 방지 플랫폼을 구현하려는 것이 아니라, **분산된 클라이언트가 같은 경기 기록을 소비하는 과정에서 일관성을 점검하기 위한 lightweight ledger**다.

## 5. 네트워크 보안

- TLS 1.3을 사용한다.
- 서버 인증서 fingerprint를 클라이언트가 검증한다.
- 서버 identity는 재시작 뒤에도 유지되도록 별도 저장한다.
- HELLO/WELCOME 단계에서 프로토콜 버전을 확인한다.
- line length와 request rate에 상한을 둔다.

이 보안 경계는 학습 프로젝트의 범위에서 잘못된 서버 연결과 비정상 입력을 줄이는 데 목적이 있다. 인터넷 규모의 DDoS 방어, 계정 인증, anti-cheat 플랫폼을 제공하는 것은 아니다.

## 6. 배포와 실행 경계

기본 실행은 같은 PC 또는 직접 연결 가능한 네트워크를 전제로 한다. Windows 배포본은 Java runtime을 포함하도록 패키징할 수 있다.

Railway 배포 설정은 TCP Proxy와 persistent Volume을 사용해 서버 프로세스와 identity를 운영 환경으로 옮기는 경로를 제공한다. 로컬 설정과 운영 포트 우선순위는 별도 문서로 분리돼 있다.

## 7. 검증 상태

### Repository verified

저장소에는 다음 검증 경로와 구현 근거가 존재한다.

- security regression script
- cooperative prototype regression script
- 서버 권위형 3-wave game flow
- TLS identity와 protocol handshake
- Railway deployment configuration
- Windows package script

### 미검증 또는 범위 밖

이번 문서 작성 시점에 다음을 독립적으로 재실행하지 않았다.

- 실제 Railway production endpoint 장시간 운영
- 다양한 NAT/방화벽 환경의 인터넷 접속
- 대규모 동시 접속 성능
- 패킷 손실·지연이 큰 환경의 장시간 안정성
- 상용 수준 anti-cheat와 계정 보안

## 8. 포트폴리오에서 보여주는 역량

이 프로젝트는 GUI 게임 자체보다 **서버 권위 상태 모델, TCP 프로토콜, TLS identity, 입력 검증, 배포 경계**를 한 흐름으로 묶었다는 점이 핵심이다. 모바일·웹 앱과 달리 네트워크 시스템 correctness를 설명할 수 있는 사례로 사용한다.
