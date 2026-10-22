# SPEC.md

> 현재 실행·통신 기준: [Windows 배포 안내](WINDOWS_DISTRIBUTION.md)와 [배포·보안 기준](SECURITY_BASELINE.md).
> Phase 7 전 보안 확장으로 TLS 1.3 → `AUTH|1|token` → `AUTH_OK`가 기존 `WELCOME/STATE/READY` 앞에 추가되었다.
> 현재 게임 구현은 Phase 7이다. `MOVE` 좌표는 이동 목표이며 실제 좌표는 서버 GameLoop가 거리 제한을 적용해 갱신한다.
> 아래 Phase 0~6의 평문 Socket 실행 예시는 단계별 기록이며, 현재 서버에 인증 없이 접속하는 방식은 지원하지 않는다.

## 1. 문서 목적

이 문서는 `docs/GOAL.md`를 실제 코드로 구현하기 위한 **공유 기술 명세**다.

`docs/GOAL.md`가 "무엇을 만드는가"를 정의한다면, 이 문서는 다음을 정의한다.

- 어떤 실행 환경을 사용하는가
- 서버와 클라이언트의 책임은 무엇인가
- Socket과 Thread를 어떻게 사용한다
- 메시지를 어떤 형식으로 주고받는다
- 게임 상태를 누가 확정하는가
- 상태 변경 이벤트를 어떤 순서와 무결성 규칙으로 기록하는가
- 현재 Phase에서 무엇을 구현하고 무엇을 구현하지 않는다

이 문서는 프로젝트 진행에 따라 갱신되는 살아있는 명세다.

---

## 2. 기준 환경

### 경로 기준

```text
저장소 루트: Network-Game/
Java 프로젝트 루트: Network-Game/FinalGame/
문서 내 상대 경로의 기준: 저장소 루트
Java 소스 경로: FinalGame/src/
강의자료 경로: lecture/
공유 문서 경로: docs/
```

### Language

- Java

### Java Version

- JDK 21을 기준으로 한다.

### IDE

- Eclipse를 기본 개발 환경으로 사용한다.

### GUI

- Java Swing

### Network

- TCP/IP
- Java `ServerSocket`
- Java `Socket`

### Core I/O

초기 단계에서는 수업에서 사용하는 표준 Java Stream 구조를 우선한다.

예:

- `InputStream`
- `OutputStream`
- `InputStreamReader`
- `OutputStreamWriter`
- `BufferedReader`
- `BufferedWriter`

프로토콜은 초기에는 **한 줄 단위 문자열 메시지**를 기본으로 한다.

### Integrity

Blockchain-inspired 무결성 계층을 구현할 때는 Java 표준 라이브러리의 다음 기능을 사용한다.

- `java.security.MessageDigest`
- SHA-256

외부 블록체인 SDK나 암호화폐 라이브러리는 사용하지 않는다.

---

## 3. Architecture

최종 목표 구조는 다음과 같다. 각 책임은 해당 Phase에서 구현하며 Ledger/Hash 계층은 Phase 10에 추가한다.

```text
┌──────────────┐
│   Client A   │
│ Swing + I/O  │
│ Ledger Copy  │
└──────┬───────┘
       │ TCP Socket
       │
┌──────▼──────────────────────────────┐
│        Authoritative Server         │
│ ServerSocket                        │
│ Connection / Client Threads         │
│ Shared Game State                   │
│ Ordered Event Ledger                │
│ Hash-Chain Integrity                │
└──────▲──────────────────────────────┘
       │ TCP Socket
       │
┌──────┴───────┐
│   Client B   │
│ Swing + I/O  │
│ Ledger Copy  │
└──────────────┘
```

핵심 원칙:

```text
Client는 행동을 요청한다.
Server는 행동을 검증하고 상태 변경을 확정한다.
Server는 Phase 5부터 현재 기능의 최소 검증 후 상태를 확정한다.
Server는 Phase 9에서 Ledger 대상 승인 변경을 Ordered Event로 순서화한다.
Server는 확정 상태와 승인 Event를 Client에게 배포한다.
Client는 승인된 Event/State를 적용한다.
```

---

## 4. Server Responsibilities

서버의 책임은 Phase가 진행됨에 따라 확장한다.

### 초기

- 지정 Port에서 `ServerSocket` 생성
- 클라이언트 연결 요청 대기
- `accept()`를 통해 통신용 `Socket` 획득
- 데이터 수신 및 전송

### 다중 접속 이후

- 여러 클라이언트를 동시에 관리
- 클라이언트별 통신 Thread 관리
- 한 클라이언트에게 받은 데이터를 다른 클라이언트에 전달

### 게임 단계 — Phase 5~8

- 게임 명령 해석
- 연결에 배정한 플레이어와 요청의 `playerId`가 일치하는지 확인
- 현재 기능에 필요한 형식·값·상태 조건 검증
- 공유 게임 상태 관리
- 서버가 확정한 상태를 클라이언트에 전달

### Authority 완성 — Phase 9

- 아이템 획득 등 충돌 요청을 원자적으로 검증·승인하고 상태 변경
- Ledger 대상 승인 이벤트에 연속 증가하는 전역 `sequence` 부여
- 승인 이벤트를 발급 순서대로 각 클라이언트에 배포

### Ledger / Integrity — Phase 10

- Phase 9에서 순서화한 Ledger 대상 승인 이벤트를 Event Ledger에 append
- 새 Ledger Entry의 `previousHash`를 직전 Entry의 `hash`와 연결
- SHA-256으로 Entry Hash 계산
- 동일 Ledger를 복제하는 모든 클라이언트에 Entry를 sequence 순서대로 전파
- 서버의 Ledger를 authoritative ledger로 취급

서버는 공유 게임 상태와 승인 이벤트 이력의 **최종 권위자**다.

---

## 5. Client Responsibilities

클라이언트의 책임은 다음과 같다.

- 서버 IP와 Port를 이용해 연결
- 사용자 입력 처리
- 서버에 행동/명령 요청 전송
- 서버 메시지 수신
- 서버가 승인한 상태를 로컬 상태에 반영
- Swing 화면 갱신
- Ledger 단계에서는 서버가 전송한 승인 Entry를 순서대로 복제
- Ledger Entry의 `previousHash`와 `hash`를 검증하여 불일치 탐지
- 같은 sequence의 이벤트를 게임 상태에 이중 적용하지 않음
- Ledger 비대상 상태는 서버가 전송한 상태 메시지로 반영

클라이언트가 계산한 게임 결과를 authoritative state로 간주하지 않는다.

GUI 이벤트 처리와 네트워크 수신은 서로 장시간 블로킹시키지 않도록 분리한다.

---

## 6. Thread Model

### Phase 0~2

학습과 동작 확인을 위해 가능한 한 단순한 구조를 유지한다.

### Phase 3 이후

서버는 다중 클라이언트를 처리하기 위해 클라이언트별 서비스 Thread를 사용한다.

개념적 구조:

```text
Server Main / Accept
        │
        ├── ClientService Thread #1
        ├── ClientService Thread #2
        └── ClientService Thread #N
```

### GUI 단계 이후

다음 책임을 구분한다.

```text
Swing EDT
- GUI 이벤트
- 화면 갱신

Network Thread
- Socket read
- 서버 메시지 수신

GameLoop Thread
- 게임 상태 갱신
- Phase 7부터 50ms 이상의 간격으로 이동 목표 적용
```

Phase 7에서는 수신 Thread가 이동 목표만 저장하고 GameLoop가 좌표를 변경한다. 접속·퇴장·목표·좌표는 같은 서버 잠금으로 보호하며 실제 Socket 쓰기는 연결별 송신 Thread가 담당한다.

### 현재 Phase의 공유 자원과 동기화

동기화는 현재 Phase에서 실제로 공유되는 자원의 안전성을 위해 최소한으로 도입한다. Phase 4부터 연결 목록과 연결별 송신을, GUI/GameLoop 단계부터 공유 상태 접근을 검토한다. Phase 9~10에서는 승인·순서 부여·Ledger 연결 및 배포 순서의 일관성을 추가로 보장한다. Phase 3에서도 목록 등록·제거 등 공유 접근이 생기면 해당 자원을 보호한다.

| 단계 | 보호할 공유 자원 또는 작업 |
|---|---|
| Phase 3~4 | 연결 목록의 추가·삭제와 중계 대상 순회 |
| Phase 4 | 여러 서비스 Thread가 같은 연결에 보내는 메시지 전체 |
| Phase 6 | Network Thread와 EDT 사이의 상태 전달; Swing 갱신은 EDT에서 처리 |
| Phase 7~8 | GameLoop·Network Thread·EDT의 게임 상태 접근과 가시성 |
| Phase 9 | 충돌 요청 검증·승인·상태 변경·sequence 발급과 실제 배포 순서 |
| Phase 10 | Ledger append·previousHash 결정·Hash 계산과 Entry 배포 순서 |

Vector 같은 컬렉션의 개별 메소드 동기화가 추가·삭제·순회 전체를 자동으로 안전하게 만들지는 않는다. 보호 범위는 실제 복합 작업에 맞추고 네트워크 I/O 때문에 목록·게임 상태 전체가 오래 잠기지 않도록 한다. 구체적인 락·상태 전달 방식은 해당 Phase에서 확정한다.

### 연결별 메시지 송신

같은 연결의 Writer를 여러 Thread가 사용하면 메시지 본문·줄바꿈·flush를 포함한 송신 작업 전체가 서로 섞이지 않아야 한다.

```java
out.write(message);
out.write("\n");
out.flush();
```

각 호출의 내부 동기화 여부와 별개로 위 전체 작업을 연결별 공통 송신 경로에서 보호한다. 한 번의 write로 본문과 줄바꿈을 합쳐도 애플리케이션의 이벤트 배포 순서까지 자동으로 보장되지는 않는다.

### Phase 9 — 승인과 순서화

충돌하는 공유 상태의 확인·승인·변경은 원자적으로 처리한다. Ledger 대상 승인 이벤트 하나에 고유한 sequence 하나를 부여하며 발급 순서와 각 클라이언트의 수신 순서가 같아야 한다. Ledger 비대상 승인에는 이 sequence를 소비하지 않는다.

```text
Ledger 대상 이벤트 승인 → 고유한 sequence → 같은 순서의 배포
```

sequence를 락 안에서 발급하더라도 락 밖에서 여러 Thread가 따로 송신하면 42가 41보다 먼저 전달될 수 있다. 연결별 송신 락은 메시지 섞임을 막지만 sequence 순서 자체를 결정하지 않는다. 직렬 배포 경로 등으로 실제 송신 순서를 보장하고, 방식은 Phase 9에서 확정한다.

### Phase 10 — Ledger 연결

Phase 9의 순서를 유지하며 다음 불변성을 추가한다.

```text
Ledger 대상 승인 이벤트 하나
→ 고유한 sequence 하나
→ Ledger Entry 하나
→ 직전 Entry의 hash를 사용하는 previousHash 하나
→ sequence 순서의 append와 배포
```

Ledger append·Hash 연결·배포가 여러 서비스 Thread에서 충돌하거나 앞뒤가 바뀌지 않도록 한다. 완성된 체인의 중간 Entry를 임의로 변경하거나 건너뛰지 않는다.

---

## 7. Message Framing

초기 네트워크 메시지는 한 줄 단위 문자열을 기본으로 한다.

송신 예:

```java
out.write(message + "\n");
out.flush();
```

수신 예:

```java
String message = in.readLine();
```

메시지 경계는 줄바꿈으로 구분한다.

초기 단계에서는 별도의 직렬화 프레임워크, JSON 라이브러리, 바이너리 패킷 프레임워크를 사용하지 않는다.

---

## 8. Application Protocol Policy

Protocol은 Phase 5부터 본격적으로 도입한다.

기본 원칙:

```text
COMMAND|ARG1|ARG2|...
```

예:

```text
MOVE|P1|120|300
```

의미:

```text
MOVE    명령 종류
P1      해당 연결에 서버가 배정한 플레이어 식별자
120     요청 x 좌표
300     요청 y 좌표
```

### Protocol Rules

1. 첫 필드는 명령 종류다.
2. 필드는 `|` 문자로 구분한다.
3. 서버와 클라이언트가 동일한 필드 순서를 사용한다.
4. 알 수 없는 명령을 받았을 때 프로그램 전체가 종료되지 않아야 한다.
5. 필요한 Protocol만 현재 Phase에서 추가한다.
6. 미래 기능의 Protocol을 미리 설계하지 않는다.
7. 클라이언트의 게임 명령은 기본적으로 **요청(Request)** 이며, 서버 승인 전에는 최종 상태로 간주하지 않는다.
8. 서버 승인 이벤트와 클라이언트 요청 메시지를 명확하게 구분한다.

### Phase 5의 MOVE 책임

- 서버가 연결마다 `P1`, `P2`, …를 배정하고 `WELCOME|playerId`로 알린다. 다른 연결의 `playerId`를 주장하는 요청은 거절한다. 재접속에는 새 ID를 배정한다.
- 요청의 x/y는 클라이언트가 제안한 캐릭터 좌상단의 정수 좌표다. 공간은 720×420, 캐릭터는 28×28이며 x는 0~692, y는 0~392를 허용한다. Phase 5 당시에는 거리 제한 없이 바로 반영했으며, 현재 Phase 7에서는 목표로 보관하고 틱별 이동 거리를 제한한다. 충돌 판정은 이후 단계다.
- 서버 확정 좌표는 `STATE|playerId|x|y`로 모든 연결에 배포한다. 잘못된 요청에는 요청자에게만 `ERROR|code`를 반환하고 상태를 변경하지 않는다.
- Phase 5~8에 필요한 최소 검증을 수행하되, 전역 이벤트 순서화·Ledger·Hash Chain은 후반 Phase까지 구현하지 않는다.

---

## 9. Protocol Registry

현재 확정된 Protocol은 다음과 같다.

| Command | Direction | Format | Phase | Status |
|---|---|---|---:|---|
| Plain Text | Client → Server | `<text>` | 1 | Implemented |
| Plain Text | 양방향 | `<text>` | 2 | Implemented |
| Plain Text Echo | Client → Server → 같은 Client | `<text>` (UTF-8, 줄바꿈 구분) | 3 | 이전 구현, 중계로 확장 |
| 일반 문자열 / 채팅 요청 | Client → Server | `<text>` 또는 `CHAT\|text` | 4 | Implemented |
| 채팅 중계 | Server → 모든 Clients (송신자 포함) | `CHAT\|playerId\|text` | 4 | Implemented |
| 식별자 배정 | Server → 새 Client | `WELCOME\|playerId` | 5 | Implemented |
| MOVE | Client → Server | `MOVE\|playerId\|x\|y` | 5, 7 | Implemented; Phase 7부터 마지막 이동 목표 |
| 서버 확정 좌표 / 초기 상태 | Server → Clients | `STATE\|playerId\|x\|y` | 5 | Implemented |
| 초기 상태 수신 완료 | Server → 새 Client | `READY` | 5 | Implemented |
| 요청 거절 | Server → 요청 Client | `ERROR\|code` | 5 | Implemented |
| 플레이어 연결 종료 | Server → 남은 Clients | `LEFT\|playerId` | 5 | Implemented |
| 연결 종료 요청 / 확인 | Client → Server / Server → 같은 Client | `bye` (대소문자 무관) / `BYE` | 4~6 | Implemented |
| APPROVED_EVENT | Server → Clients | TBD | 9 | Planned |
| LEDGER_ENTRY | Server → Clients | TBD | 10 | Planned |

공격, 총알, 몬스터, 아이템 관련 Protocol은 해당 Phase에 도달한 뒤 정의한다.

Ledger 메시지의 세부 필드 역시 Phase 10에 도달했을 때 실제 요구사항에 맞추어 확정한다.

---

## 10. Authoritative State Rules

서버가 최종 권위자라는 책임 방향은 Phase 5부터 적용한다. Phase 5~8에서는 현재 명령에 필요한 최소 검증 후 서버 확정 상태를 배포하고, Phase 9에서는 충돌 요청의 원자적 승인과 Ledger 대상 이벤트의 전역 순서화를 완성한다.

### Client Request

클라이언트는 다음과 같은 행동 의도를 서버에 보낸다.

```text
MOVE
ATTACK
PICKUP
...
```

클라이언트가 다음과 같은 결과를 일방적으로 확정해서는 안 된다.

```text
"내가 아이템을 획득했다"
"내 체력이 100이다"
"상대가 죽었다"
```

### Server Validation

서버는 현재 authoritative state를 기준으로 요청을 검증한다.

예:

```text
Client A ── PICKUP(item42) ──▶ Server
Client B ── PICKUP(item42) ──▶ Server

Server:
- 현재 item42가 존재하는가?
- 어느 요청이 먼저 승인 가능한가?
- 승인 후 item42 상태를 제거
- 승인 이벤트 생성
```

동일한 공유 자원에 대한 충돌은 서버가 결정한다. Phase 9에서는 상태 확인·승인·상태 변경을 다른 충돌 요청과 섞이지 않는 원자적 작업으로 처리하고, Ledger 대상 승인에 sequence를 발급하여 같은 순서로 배포한다.

---

## 11. Ordered Event Ledger

Blockchain-inspired 확장 계층이다.

### 11.1 Event

서버가 승인한 **게임 상태 변경**을 Event로 취급한다.

예:

```text
PLAYER_MOVED
ITEM_PICKED
MONSTER_DAMAGED
PLAYER_DIED
```

모든 네트워크 메시지를 Ledger에 기록할 필요는 없다.

단순 Ping, GUI 이벤트, 디버그 메시지가 아니라 **공유 게임 상태를 변경하는 승인 사건**을 주요 기록 대상으로 한다.

Phase 9에서 Ledger 대상 이벤트 집합을 정하고 그 집합에만 Ledger sequence를 발급한다. Phase 10에서도 같은 집합을 빠짐없이 기록한다. 나머지 승인 상태 변경은 서버 상태 메시지로 동기화하며 Ledger sequence를 소비하지 않는다.

### 11.2 Ledger Entry

개념적 Entry는 다음 정보를 가진다.

```text
sequence
command/eventType
payload
previousHash
hash
```

필요한 경우 다음 정보를 추가할 수 있다.

```text
playerId
timestamp
stateVersion
```

단, 필드는 실제 구현 단계에서 최소 필요 수준으로 확정한다.

### 11.3 Sequence

- 서버만 authoritative `sequence`를 발급한다.
- `sequence`는 **Ledger 대상 승인 이벤트마다 1씩 연속 증가**한다.
- 동일 sequence를 두 Entry가 가져서는 안 된다.
- Ledger에 들어가는 이벤트 집합과 sequence의 발급 범위를 일치시킨다. 승인 이벤트 중 일부만 기록하면서 그 밖의 이벤트에도 같은 sequence를 소비하는 구조는 사용하지 않는다.
- 전체 상태 버전이나 요청 식별자가 별도로 필요하면 `stateVersion`·요청 ID 등으로 구분하고 Ledger sequence와 혼용하지 않는다.

예:

```text
41 → 42 → 43 → 44
```

### 11.4 Hash Chain

첫 Entry를 제외한 모든 Entry는 직전 Entry의 Hash를 `previousHash`로 가진다.

개념적으로:

```text
Entry #41.hash
      ↓
Entry #42.previousHash
Entry #42.hash
      ↓
Entry #43.previousHash
```

Hash 계산에는 SHA-256을 사용한다.

개념적 입력:

```text
sequence + eventType + payload + previousHash
```

실제 계산 문자열의 canonical format은 Phase 10에서 확정하고 서버/클라이언트가 동일하게 사용한다.

### 11.5 Genesis Entry

첫 Entry는 `previousHash`가 존재하지 않으므로 프로젝트 내부에서 고정한 Genesis 규칙을 사용한다.

예:

```text
previousHash = "0"
```

정확한 값은 Phase 10에서 확정한다.

### 11.6 기록 대상과 순서의 검증

Ledger 대상 이벤트는 승인·sequence 발급·append·배포가 모두 같은 순서를 따라야 한다. 비대상 상태 변경 사이에서도 Ledger sequence는 연속이어야 하며, 같은 Ledger를 복제하는 클라이언트에는 필터링 없이 같은 Entry 순서를 전달한다. 대상 집합과 배포 방식의 구체 구현은 Phase 9~10에서 확정한다.

---

## 12. Replicated Ledger Rules

서버의 Ledger가 authoritative ledger다.

클라이언트는 서버가 전송한 승인 Entry를 순서대로 로컬에 append하여 replica를 유지할 수 있다.

### Client Verification

새 Entry를 받을 때 최소한 다음을 확인한다.

```text
new.sequence == last.sequence + 1
new.previousHash == last.hash
calculateHash(new) == new.hash
```

하나라도 맞지 않으면 Ledger가 정상적으로 연속되지 않은 것으로 판단한다.

첫 Entry 또는 재접속 후 시작점에는 별도로 확정한 Genesis·초기화 규칙을 적용한다. 이미 적용한 sequence를 다시 받았을 때 상태를 이중 적용하지 않으며, 중복·불일치·재동기화의 상세 처리 정책은 Phase 10에서 확정한다.

같은 승인 사건이 APPROVED_EVENT와 LEDGER_ENTRY 양쪽으로 전달되는 경우에도 게임 상태 반영은 한 번만 수행한다. Ledger Entry의 검증·복제와 이벤트의 상태 적용 여부는 구분하여 처리한다.

### 의미

이 검증은 다음 조건의 불일치를 탐지하기 위한 것이다.

- 후속 Entry를 받았을 때 드러나는 중간 Entry 누락·순서 뒤바뀜
- Entry 내용·Hash 재계산 또는 previousHash 연결의 불일치
- 이미 신뢰하는 기존 기록·Chain Head와 비교했을 때의 이력 불일치

### 중요한 제한

Hash 검증이 서버 자체를 신뢰할 필요가 없게 만들어주는 것은 아니다.

서버는 여전히 authoritative server다.

Hash Chain은 해시 연결의 불일치와 이미 신뢰하는 기록에 대한 변경을 탐지한다. 내용을 바꾸고 이후 Hash를 모두 다시 계산한 체인도 내부 검증을 통과할 수 있다. 정상적인 접두 이력만 받은 경우에도 기대하는 최종 위치를 모르면 마지막 구간의 누락을 판별할 수 없다.

전체 체인의 재작성이나 마지막 구간의 누락을 판별하려면 신뢰할 수 있는 기존 Chain Head, sequence 등의 비교 기준이 필요하다. Hash Chain 자체는 송신자 인증이나 악의적인 서버의 이력 재작성을 방지하지 않는다. 비교 기준의 보관·전달 방식과 누락 확인 시점은 Phase 10에서 확정하며, 새 인증·서명 기능을 현재 범위에 추가하는 요구는 아니다.

이 구조의 목적은 **탈중앙 합의**가 아니라 **승인된 상태 변경 이력의 연결성과 무결성을 명시적으로 검증**하는 것이다.

---

## 13. State Convergence Model

Ledger 대상 상태는 서버가 승인한 동일한 이벤트 순서를 적용하여 재현하고, 나머지 상태는 서버 상태 메시지로 동기화하여 공유 상태에 수렴하는 것을 목표로 한다.

```text
Ledger 대상 Initial State S0
    │
    ├─ Event #1 → S1
    ├─ Event #2 → S2
    ├─ Event #3 → S3
    └─ ...
```

Ledger 대상 상태의 재현에는 다음 조건이 필요하다.

- 동일한 초기 상태
- 동일한 이벤트 적용 규칙과 승인 이벤트 순서
- 난수·시간 등에 따른 결과를 서버가 확정하여 승인 이벤트에 필요한 결과값을 포함
- 같은 sequence의 이벤트를 이중 적용하지 않음

Ledger에 기록하지 않는 이동·체력 등의 상태가 있다면 서버 확정 상태 메시지로 동기화한다. 어떤 상태를 Ledger로 재현하고 어떤 상태를 별도 메시지로 동기화할지는 실제 기능에 맞춰 Phase 9~10에서 확정한다. 중요 이벤트만 기록하는 Ledger만으로 전체 게임 상태를 재현한다고 약속하지 않는다.

같은 Ledger와 Chain Head는 이력 일치의 근거이며 상태 적용 코드의 정확성까지 입증하지 않는다. 최종 통합에서는 Ledger 대상 상태 재현과 비대상 상태의 동기화를 각각 검증한다.

실시간 렌더링의 미세한 차이까지 블록체인 방식으로 동기화하려 하지 않는다.

---

## 14. Explicit Non-Blockchain Scope

이 프로젝트는 다음을 구현하지 않는다.

- P2P Blockchain Network
- Mining
- Proof of Work
- Proof of Stake
- PBFT 등의 분산 합의
- Cryptocurrency
- Token
- Wallet
- Private Key 기반 자산 소유권
- Smart Contract

프로젝트 구조는 다음이다.

```text
Central Authoritative Server
+ Blockchain-inspired Ledger Integrity
```

---

## 15. Phase Specification

### Phase 0 — 서버 1 + 클라이언트 1 접속

#### Goal

한 개의 서버와 한 개의 클라이언트가 TCP Socket으로 연결된다.

#### Required

- IP / localhost
- Port
- `ServerSocket`
- `Socket`
- `accept()`

#### Done

- 서버가 실행된다.
- 서버가 연결 요청을 기다린다.
- 클라이언트가 서버에 접속한다.
- 서버가 접속을 수락한다.

---

### Phase 1 — 문자열 1개 송수신

**이전 구현 단계 — Phase 6에 누적**

#### Goal

클라이언트가 하나의 문자열을 서버에 보내고 서버가 정확하게 수신한다.

#### Required Concepts

- `Socket.getInputStream()`
- `Socket.getOutputStream()`
- Input / Output Stream
- Reader / Writer를 이용한 문자열 처리
- `flush()`

#### Required Behavior

```text
Server 실행
→ Client 연결
→ Client가 문자열 1개 전송
→ Server가 동일 문자열 수신 및 출력
```

#### Acceptance Test

예를 들어 Client가

```text
Hello Server
```

를 전송했을 때 Server에서 동일한 문자열을 확인할 수 있어야 한다.

#### Out of Scope

Phase 1에서는 다음을 구현하지 않는다.

- 서버 → 클라이언트 응답
- 반복 채팅
- 다중 클라이언트
- Thread 기반 다중 접속
- Swing GUI
- MOVE Protocol
- GameLoop
- 공격 / 총알 / 몬스터
- Server Authority
- Event Ledger
- Hash Chain
- SHA-256

Blockchain-inspired 기능은 기본 Socket/Stream/Thread/GUI 통신 구조를 학습하고 구현한 후에만 도입한다.

---

### Phase 2 — 양방향 메시지 송수신

연결의 양쪽에 BufferedReader/BufferedWriter를 구성하여 문자열을 반복 송수신한다. Phase 2는 완료된 단계로 두고 Phase 3에서 다중 연결로 확장한다.

### Phase 3 — 클라이언트 2개 동시 접속

**이전 구현 단계 — Phase 4~6으로 확장**

아래 내용은 Phase 3 당시의 echo 동작을 기록한다. 현재 코드는 중계와 게임 Protocol을 사용한다. 현재 실행·검증 명령은 Phase 6 항목을 따른다.

#### 연결 및 실행 책임

- `GameServer.main`: 포트 5000에서 `accept()`를 반복하고 연결마다 `ServerReceiver`와 서비스 Thread를 생성한다.
- `ServerReceiver`: 생성자는 Socket과 로그용 번호만 저장한다. `run()`에서 해당 연결의 Stream을 만들고 수신·응답한다.
- 각 서비스는 자신의 Socket/Reader/Writer만 사용한다. 다른 연결의 메시지·종료 상태를 공유하지 않는다.
- 로그용 번호는 main에서만 증가하며 게임 playerId가 아니다. 연결 목록은 아직 도입하지 않는다.
- 서버 콘솔의 수동 송신은 연결별 자동 echo 응답으로 전환한다. 받은 문자열을 보낸 연결에만 그대로 반환한다.
- 한 클라이언트의 `readLine()` 대기·EOF·예외·종료는 다른 서비스와 새 연결 접수에 영향을 주지 않는다.

#### 메시지와 종료

- Socket 문자열은 양쪽 모두 UTF-8이며 한 줄이 한 메시지다. 빈 줄도 유효한 메시지다.
- `write(message + "\n")`와 `flush()` 후 상대가 `readLine()`으로 읽는다.
- 대소문자를 구분하지 않는 `bye`를 받으면 원문을 응답한 다음 그 연결만 닫는다.
- 정상 EOF이면 해당 서비스가 끝나고 Socket을 닫는다. IOException도 해당 서비스에서 처리한다.
- 서버는 계속 접속을 받으며 IDE의 Terminate 또는 실행 터미널의 Ctrl+C로 종료한다.
- 클라이언트는 수신 Thread와 콘솔 송신 Thread를 분리한다. main은 수신 Thread의 `join()`을 기다린다.
- 콘솔 송신 Thread는 daemon이다. 서버 종료 후 키보드 대기가 남아도 JVM 종료를 막지 않는다. daemon 설정이 키보드 대기 자체를 해제하는 것은 아니다.
- 수신 종료 시 `volatile running=false`로 가시성을 보장하고 Socket을 닫는다. 콘솔 EOF 시에는 `shutdownOutput()`으로 송신 종료를 알리고 마지막 서버 응답을 계속 수신한다.

#### Acceptance Test

JDK 21 이상, 비어 있는 로컬 포트 5000이 필요하다. 저장소 루트의 PowerShell에서 실행한다.

```powershell
./FinalGame/test/run-phase3.ps1 -JdkHome 'C:/Program Files/Java/jdk-21.0.12.1'
```

다른 환경에서는 설치한 JDK 경로를 전달한다. `JAVA_HOME`이 설정되어 있으면 인수를 생략할 수 있다. 테스트는 임시 디렉터리에 컴파일하여 기존 `bin/` 산출물을 변경하지 않으며, 시작한 서버·클라이언트 프로세스를 정리한다. 실행 로그와 컴파일 결과의 임시 경로는 마지막에 출력한다.

검증 항목:

1. A가 아무 메시지도 보내지 않은 상태에서 B가 접속하고 응답을 받는다.
2. B의 메시지가 A에게 전달되지 않는다.
3. A의 줄바꿈 없는 메시지는 수신 대기하며 그동안 B는 응답을 받는다.
4. 한글, 연속 메시지, 빈 줄을 동일하게 응답한다.
5. A의 bye, 별도 연결의 EOF·강제 종료 이후에도 B의 통신과 새 접속이 가능하다.
6. 실제 GameClient의 메시지·bye 응답, 콘솔 EOF 후 마지막 응답과 정상 종료를 확인한다.
7. 실제 GameClient의 stdin을 열어둔 채 서버를 종료해도 클라이언트가 종료된다.

수동 확인: Eclipse에서 GameServer를 한 번 실행하고 GameClient를 두 번 실행한다. A는 대기시키고 B에서 문자열을 전송해 같은 문자열이 돌아오는지 확인한다. A에서 bye를 입력한 뒤 B의 송수신과 세 번째 GameClient 접속을 확인한다.

#### 범위

클라이언트 간 중계·연결 목록은 Phase 4, MOVE는 Phase 5, Swing은 Phase 6, GameLoop는 Phase 7에서 추가했다. Ledger·Hash Chain은 현재 구현에 포함하지 않는다.

### Phase 4 — 여러 클라이언트의 메시지 중계

**구현·실행 검증 완료, Phase 6에 누적**

- 각 연결의 서비스는 자신의 Reader에서 수신하며 다른 사용자의 입력을 기다리지 않는다.
- `GameServer`가 연결과 플레이어 상태를 `LinkedHashMap`으로 보관한다.
- 일반 문자열을 받으면 서버가 송신자의 playerId를 붙여 `CHAT|playerId|text`로 모든 접속자에게 중계한다. 송신자도 같은 결과를 받는다.
- `CHAT|text`는 명시적인 채팅 요청이다. text에는 `|`가 포함될 수 있다. GUI에서 `bye`를 채팅으로 보내도 종료되지 않는다.
- 빈 일반 문자열도 중계한다. `|`가 있는 알 수 없는 명령은 거절한다.
- Socket 입출력은 UTF-8, 한 줄 단위다. `write` → 줄바꿈 → `flush`를 모두 수행한다.
- `bye` 또는 EOF는 해당 연결만 종료한다. `bye`는 `BYE`를 응답하고 닫으며, EOF도 이미 등록된 응답을 최대 1초 동안 전송한 뒤 닫는다.

#### 연결 목록과 송신 보호

- 등록·삭제·상태 변경·대상 순회는 `GameServer`의 같은 모니터에서 수행한다.
- 모니터 안에서는 연결별 송신 큐에 `offer`한다. `readLine`·`write`·`flush`로 다른 연결을 기다리지 않는다.
- 각 `ServerReceiver`의 `ClientSender` Thread 하나만 해당 Writer를 사용한다. 여러 서비스가 같은 연결로 보내도 메시지 본문·줄바꿈·flush가 섞이지 않는다.
- 연결별 송신 큐는 최대 256개다. 초과한 느린 연결은 Socket을 닫고 해당 서비스가 목록에서 제거한다.
- 이 큐는 현재 상태와 초기 스냅샷의 순서를 지키는 통신 경로다. Ledger sequence나 이벤트 기록은 도입하지 않는다.

### Phase 5 — 이동 요청과 서버 확정 상태

**구현·실행 검증 완료, Phase 6에 누적**

#### 접속과 초기화

새 연결은 다음 순서로 받는다.

```text
WELCOME|P2
STATE|P1|100|120
STATE|P2|152|80
READY
```

- 기존 접속자의 현재 확정 좌표와 자신의 시작 좌표를 받는다. 클라이언트는 `READY` 후 입력을 활성화한다.
- 서버의 시작 위치는 접속 인원 기준 슬롯 n에 대해 x=`80 + (n % 8) * 72`, y=`80 + ((n / 8) % 3) * 100`이다. 다른 플레이어와의 충돌/겹침 판정은 아직 없다.
- 등록과 스냅샷의 큐 등록은 같은 모니터 안에서 수행한다. 접속 도중의 이동이 초기 상태 뒤에서 오래된 좌표로 덮이지 않는다.
- 기존 연결에는 새 플레이어의 `STATE`를 전달한다. 종료 시 남은 연결에는 `LEFT`를 전달한다.

#### 이동과 거절

```text
Client P1 → MOVE|P1|100|120
Server → 모든 Clients: STATE|P1|100|120
```

필드 수, 해당 연결에 배정한 ID, 32비트 정수 파싱, 좌표 범위를 확인한다. 확인 후에만 서버 상태를 변경하고 배포한다.

| 오류 코드 | 의미 |
|---|---|
| BAD_FORMAT | MOVE 필드 수가 4개가 아님 |
| PLAYER_MISMATCH | 연결의 playerId와 요청 ID가 다름 |
| BAD_COORDINATE | 좌표가 정수가 아니거나 정수 범위를 넘음 |
| OUT_OF_BOUNDS | x가 0~692 또는 y가 0~392를 벗어남 |
| UNKNOWN_COMMAND | 알 수 없는 구조화된 명령 |

거절된 요청의 상태는 유지하며 다른 클라이언트에는 상태 메시지를 보내지 않는다. 서버가 보내는 `STATE`를 클라이언트가 요청으로 보내도 거절한다.

### Phase 6 — Swing GUI + Network

**구현·실행 검증 완료, Phase 7에 누적**

#### 화면과 입력

- `GameClient.main`: 기본 실행은 Swing GUI다. 생성과 표시는 EDT에서 수행한다.
- `GameClientPanel`: 서버 주소·포트 입력, 접속·연결 해제, 공유 공간, 자신의 ID·좌표·접속 인원, 방향 버튼, 채팅 입력과 수신 기록을 제공한다.
- 자신의 캐릭터는 청록색과 '나' 표시, 다른 캐릭터는 노란색과 playerId로 구분한다.
- 방향키/WASD와 버튼은 현재 서버 확정 좌표를 기준으로 16px 이동을 요청한다. 캐릭터 전체가 공간 안에 있도록 요청 좌표를 제한한다.
- 채팅/주소/포트에 텍스트를 입력할 때는 WASD와 방향키로 캐릭터가 이동하지 않는다.
- 입력만으로 좌표를 변경하지 않는다. 서버에서 `STATE`를 받은 뒤 상태를 바꾸고 `repaint()`한다.
- 창 닫기는 Socket을 닫는다. 연결 해제·서버 EOF/예외 시 상태를 비우고 입력을 비활성화하며 재접속을 허용한다. 이전 연결이 EDT에 남긴 콜백은 새 연결에 적용하지 않는다.

#### Thread와 상태 소유권

| 실행 흐름 | 책임 |
|---|---|
| 서버 main | `ServerSocket` / `accept`, 연결별 서비스 생성 |
| 서버 ClientService | 연결의 `readLine`, 요청 처리, 종료·목록 제거 |
| 서버 ClientSender | 연결별 송신 큐 → `write` + 줄바꿈 + `flush` |
| 클라이언트 EDT | Swing 생성, 사용자 이벤트, 로컬 표시 상태 Map 변경, 화면 그리기 |
| 클라이언트 Connection | Socket 연결과 Stream 준비 (연결 timeout 3초) |
| 클라이언트 NetworkSender | 송신 큐 → `write` + 줄바꿈 + `flush` |
| 클라이언트 NetworkReceiver | `readLine`, 불변 문자열을 `SwingUtilities.invokeLater`로 EDT에 전달 |

클라이언트의 연결·수신·송신 I/O로 EDT를 막지 않는다. 송신 큐는 256개이며 GUI는 큐가 가득 차면 입력 내용을 유지하고 재시도 안내를 표시한다. Network Thread와 EDT가 변경 가능한 게임 상태 Map을 공유하지 않는다. `PlayerState`는 불변 record이며 Map은 EDT에서만 접근한다.

#### 실행

JDK 21 이상. Eclipse는 프로젝트를 JavaSE-21로 설정한다. PowerShell에서는 저장소 루트에서 다음을 각각 실행한다.

```powershell
# 터미널 1: 서버
./FinalGame/run.ps1 -Mode server

# 터미널 2, 3: 클라이언트 각각 실행
./FinalGame/run.ps1 -Mode client
```

GUI에서 주소와 포트를 확인하고 '접속'을 누른다. 두 창 모두 두 캐릭터가 표시되며 각 창에서 이동·채팅을 확인할 수 있다. 다른 PC에 접속하려면 `-ServerHost <서버 주소>`, 다른 포트를 사용하려면 양쪽에 `-Port <포트>`를 지정한다.

`JAVA_HOME` 또는 PATH의 JDK를 사용하며, 둘 다 없으면 Windows의 `C:/Program Files/Java/jdk-21*`를 찾는다. 필요하면 `-JdkHome '설치 경로'`를 전달한다. 실행/테스트 스크립트는 임시 폴더에 컴파일하므로 기존 `bin/`을 변경하지 않는다.

콘솔 통신은 `./FinalGame/run.ps1 -Mode console`로 사용할 수 있다. 내부 실행 명령은 `GameClient --console localhost 5000`이며 `WELCOME`로 받은 playerId를 MOVE 요청에 사용한다.

#### Acceptance Test

```powershell
./FinalGame/test/run-phase6.ps1
# JDK 경로를 지정하려면:
./FinalGame/test/run-phase6.ps1 -JdkHome 'C:/Program Files/Java/jdk-21.0.12.1'
```

- Java 21 대상으로 `-Xlint:all -Werror` 컴파일한다.
- 테스트가 서버 JVM을 별도로 띄우고 임의의 로컬 포트를 사용하므로 실행 중인 사용자 서버를 건드리지 않는다.
- 한글·빈 줄·줄 경계·구분자가 있는 채팅, A→서버→A/B 중계를 확인한다.
- ID 위조·형식 오류·정수 오버플로·좌표 범위·알 수 없는 명령을 거절하고, 경계 좌표·후속 정상 요청·늦은 접속 스냅샷을 확인한다.
- 동시 송신의 줄 단위 무결성, bye/EOF/reset 격리, 재접속을 확인한다.
- 실제 Swing 패널 두 개의 키 Action·버튼·Enter 이벤트, 동일 상태 표시, 재접속, 창 닫기, EDT 밖 화면 변경 여부를 확인한다. JFrame을 사용할 수 없는 headless 환경에서는 패널과 연결 해제를 검증한다.
- 제어 가능한 TCP 상대가 확정 좌표를 보류하거나 잘못된 메시지를 보내도 입력이 반환되고 상태를 임의 확정하지 않는지 확인한다. 서버 EOF와 접속 실패 후 화면 복구도 확인한다.
- 실제 콘솔 클라이언트의 bye·stdin EOF 마지막 응답과 서버 종료 시 입력 대기 중 JVM 종료를 확인한다.
- Swing 렌더링 PNG와 실행 로그의 경로를 출력한다. 프로세스는 테스트 종료 시 정리한다.

과거 명령 `run-phase3.ps1`은 현재 누적 테스트를 실행하는 호환 진입점이다. Phase 3 당시의 순수 echo 테스트는 커밋 `0124abe`에서 확인할 수 있다.

#### 이후 범위

Phase 6은 접속·이동·채팅 GUI의 기반을 완료한다. GameLoop는 Phase 7, 공격·총알·몬스터의 상태와 표현은 Phase 8, 충돌 요청의 원자적 승인·Ledger 이벤트 순서화는 Phase 9, Ledger·Hash Chain은 Phase 10에서 구현한다. 현재 실행 성공을 개인 학습 이해도 통과로 기록하지 않는다.

### Phase 7 — 서버 GameLoop

**현재 구현 단계 — 구현·로컬 실행 검증 완료**

#### 입력과 갱신의 분리

```text
ClientService: MOVE의 ID·정수·영역 검증 → 해당 연결의 마지막 이동 목표 저장
ServerGameLoop: 최소 50ms 대기 → 목표를 향해 최대 16px 이동 → 변경된 STATE만 송신 큐에 등록
ClientSender: 큐의 STATE를 TLS로 전송
클라이언트 NetworkReceiver → EDT: 서버 확정 위치와 화면 갱신
```

- `GameLoop`는 `serve()`에서 시작하는 전용 Thread다. 인증 대기·Socket 수신·EDT와 분리되어 입력이 없어도 실행된다.
- 한 번 갱신한 후 최소 50ms를 기다리므로 최대 20회/초다. 느린 틱이나 일시 정지 뒤에 밀린 갱신을 몰아서 실행하지 않는다. 처리 시간에 따라 실제 갱신 빈도는 더 낮을 수 있다.
- `MOVE|playerId|x|y`와 `STATE|playerId|x|y` 형식은 유지한다. 먼 좌표를 요청하면 중간 좌표를 거쳐 도착하며, 도착 전 새 요청은 이전 목표를 덮어쓴다. 입력을 횟수만큼 누적하여 이동하지 않는다.
- 이동 상한은 틱당 직선 거리 16px, 이론상 초당 320px다. 대각선도 같은 거리 상한을 적용한다. 정수 좌표 계산에서 소수 부분은 버리므로 상한을 넘지 않으며 목표를 지나치지 않는다.
- 목표는 연결당 하나만 보관한다. 도착하면 제거하고 정지한 플레이어의 동일한 STATE는 계속 보내지 않는다. 잘못된 요청은 기존 목표를 변경하지 않는다.
- 접속·퇴장·목표 갱신·틱 처리는 `GameServer`의 동일한 잠금으로 순서가 정해진다. 새 참가자는 일관된 초기 상태를 `READY` 전에 받고, `LEFT` 뒤에 그 플레이어의 이동 상태가 다시 전송되지 않는다.
- 실제 송신은 기존의 제한된 큐와 ClientSender를 사용한다. 느린 연결의 Socket 쓰기가 게임 루프를 직접 막지 않는다.
- 서버 종료는 게임 루프의 대기를 깨우고 Thread를 정리한다. 갱신 중 예기치 않은 실행 오류가 발생하면 서버와 연결도 종료한다.

#### 실행과 호환성

기존 GUI의 방향키/WASD·버튼 입력과 접속 코드 방식은 그대로 사용한다. `run.ps1`은 현재 소스를 컴파일한다. 배포 버전은 **0.7.0**이며 이전 EXE에는 새 서버 동작이 자동 적용되지 않는다. 새 배포 폴더의 서버를 다시 실행해야 한다. 서버를 재시작하면 접속 코드가 바뀐다. 방화벽에서 EXE 경로를 지정했다면 새 서버 경로도 반영해야 한다.

#### 검증

`./FinalGame/test/run-security.ps1`의 **15개 검증 묶음**을 통과했다. 기존 TLS·인증·입력 제한·동시 접속·Swing·heartbeat 회귀 시험과 함께 아래 동작을 실제로 확인했다.

- 네트워크 입력 없이 틱 실행, 느린 갱신 후 몰아 실행 방지, 정상·오류 종료.
- 같은 목표 20회 연속 요청 시 순간 이동·속도 배수 증가 방지, 대각선 거리 상한, 목표 도착 후 정지.
- 두 TLS 클라이언트가 모든 중간 좌표를 같은 순서로 수신, 최신 목표로 교체.
- 이동 중 퇴장 후 상태 재등장 방지, 재접속 시 새 ID·깨끗한 목표, 남은 클라이언트 통신 유지.

이 시험은 같은 PC의 임의 loopback 포트에서 진행했다. LAN 접속은 사전 배포본에 대한 사용자 확인이며, Phase 7 배포본의 다른 PC 재시험과 다른 인터넷망 시험은 별도다.

#### 다음 범위

Phase 8에서 공격·총알·몬스터를 같은 서버 갱신 경로에 추가한다. 충돌 요청의 원자적 승인과 Ledger 전역 sequence는 Phase 9, Hash Chain은 Phase 10이다.
