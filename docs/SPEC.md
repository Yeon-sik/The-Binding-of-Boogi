# SPEC.md

## 1. 문서 목적

이 문서는 `GOAL.md`를 실제 코드로 구현하기 위한 **공유 기술 명세**다.

`GOAL.md`가 "무엇을 만드는가"를 정의한다면, 이 문서는 다음을 정의한다.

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

기본 구조는 다음과 같다.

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
Server는 확정된 변경을 Ordered Event로 기록한다.
Server는 승인 Event와 상태를 Client에게 배포한다.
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

### 게임 단계 이후

- 게임 명령 해석
- 공유 게임 상태 관리
- 필요한 상태를 클라이언트에 전달
- 아이템 획득 등 충돌 가능한 상태를 최종 검증

### Authority / Ledger 단계 이후

- 클라이언트의 행동 요청을 검증
- 승인된 상태 변경에 전역 순서 번호(`sequence`) 부여
- 승인된 상태 변경을 Event Ledger에 append
- 새 Ledger Entry의 `previousHash`를 직전 Entry의 `hash`와 연결
- SHA-256으로 Entry Hash 계산
- 승인된 Entry를 모든 관련 클라이언트에 전파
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
- Phase 7 이후 도입
```

GameLoop Thread는 Phase 7 이전에 선행 구현하지 않는다.

### Ledger 동시성 규칙

Ledger append와 authoritative shared state 변경은 서로 다른 ClientService Thread에서 동시에 발생할 수 있다.

따라서 Phase 9 이후에는 다음 불변성을 지켜야 한다.

```text
하나의 승인된 게임 이벤트
→ 하나의 고유한 sequence
→ 하나의 Ledger Entry
→ 하나의 결정된 previousHash
```

필요한 최소 수준의 동기화(`synchronized` 등)는 이 불변성을 지키기 위해서만 도입한다.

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
P1      플레이어 식별자
120     x 좌표
300     y 좌표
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

---

## 9. Protocol Registry

현재 확정된 Protocol은 다음과 같다.

| Command | Direction | Format | Phase | Status |
|---|---|---|---:|---|
| Plain Text | Client → Server | `<text>` | 1 | Current |
| Plain Text | 양방향 | `<text>` | 2 | Planned |
| Relay Message | Client → Server → Client | TBD | 4 | Planned |
| MOVE | Client → Server | `MOVE|playerId|x|y` | 5 | Planned |
| APPROVED_EVENT | Server → Clients | TBD | 9 | Planned |
| LEDGER_ENTRY | Server → Clients | TBD | 10 | Planned |

공격, 총알, 몬스터, 아이템 관련 Protocol은 해당 Phase에 도달한 뒤 정의한다.

Ledger 메시지의 세부 필드 역시 Phase 10에 도달했을 때 실제 요구사항에 맞추어 확정한다.

---

## 10. Authoritative State Rules

Phase 9 이후의 핵심 규칙이다.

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

동일한 공유 자원에 대한 충돌은 서버가 결정한다.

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
- `sequence`는 승인 이벤트마다 단조 증가한다.
- 동일 sequence를 두 Entry가 가져서는 안 된다.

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

### 의미

이 검증은 다음을 탐지하기 위한 것이다.

- Entry 누락
- 순서 뒤바뀜
- 과거 Entry 변경
- Payload 변경
- 잘못된 Hash

### 중요한 제한

Hash 검증이 서버 자체를 신뢰할 필요가 없게 만들어주는 것은 아니다.

서버는 여전히 authoritative server다.

이 구조의 목적은 **탈중앙 합의**가 아니라 **승인된 상태 변경 이력의 연결성과 무결성을 명시적으로 검증**하는 것이다.

---

## 13. State Convergence Model

최종적으로 클라이언트들은 서버가 승인한 동일한 상태 변경 순서를 적용하여 같은 공유 상태에 수렴하는 것을 목표로 한다.

```text
Initial State S0
    │
    ├─ Event #1 → S1
    ├─ Event #2 → S2
    ├─ Event #3 → S3
    └─ ...
```

동일한 초기 상태와 동일한 승인 이벤트 순서가 주어진 경우 가능한 한 동일한 공유 상태가 재현되도록 게임 로직을 설계한다.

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

**현재 구현 대상**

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
