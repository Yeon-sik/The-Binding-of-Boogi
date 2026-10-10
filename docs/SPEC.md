# SPEC.md

## 1. 문서 목적

이 문서는 `GOAL.md`를 실제 코드로 구현하기 위한 **공유 기술 명세**다.

`GOAL.md`가 "무엇을 만드는가"를 정의한다면, 이 문서는 다음을 정의한다.

- 어떤 실행 환경을 사용하는가
- 서버와 클라이언트의 책임은 무엇인가
- Socket과 Thread를 어떻게 사용한다
- 메시지를 어떤 형식으로 주고받는다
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

---

## 3. Architecture

기본 구조는 다음과 같다.

```text
┌──────────────┐
│   Client A   │
│ Swing + I/O  │
└──────┬───────┘
       │ TCP Socket
       │
┌──────▼───────────────────────┐
│            Server            │
│ ServerSocket                 │
│ Connection / Client Threads  │
│ Shared Game State            │
└──────▲───────────────────────┘
       │ TCP Socket
       │
┌──────┴───────┐
│   Client B   │
│ Swing + I/O  │
└──────────────┘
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

서버가 수행하지 않아도 되는 책임을 지나치게 서버에 집중시키지 않는다.

---

## 5. Client Responsibilities

클라이언트의 책임은 다음과 같다.

- 서버 IP와 Port를 이용해 연결
- 사용자 입력 처리
- 서버에 명령 전송
- 서버 메시지 수신
- 수신한 상태를 로컬 상태에 반영
- Swing 화면 갱신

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

Phase가 진행되며 필요한 명령을 이 문서에 추가한다.

---

## 9. Protocol Registry

현재 확정된 Protocol은 다음과 같다.

| Command | Direction | Format | Phase | Status |
|---|---|---|---:|---|
| Plain Text | Client → Server | `<text>` | 1 | Current |
| Plain Text | 양방향 | `<text>` | 2 | Planned |
| Relay Message | Client → Server → Client | TBD | 4 | Planned |
| MOVE | Client → Server → Client | `MOVE|playerId|x|y` | 5 | Planned |

공격, 총알, 몬스터, 아이템 관련 Protocol은 해당 Phase에 도달한 뒤 정의한다.

---

## 10. Phase Specification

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

---

### Phase 2 — 양방향 메시지 송수신

- Client → Server
- Server → Client
- 순차적 양방향 메시지 교환

Phase 1 완료 후 구체화한다.

---

### Phase 3 — 클라이언트 2개 동시 접속

- 여러 Client 접속
- Thread
- Client별 서비스 처리

Phase 2 완료 후 구체화한다.

---

### Phase 4 — 메시지 Relay

한 클라이언트가 보낸 메시지를 서버가 다른 클라이언트에게 전달한다.

이 단계에서 기존 다중 클라이언트 채팅 구조를 게임 네트워크 구조의 기반으로 사용한다.

---

### Phase 5 — 게임 Protocol

직접 정의한 애플리케이션 메시지를 사용한다.

최초 기준:

```text
MOVE|P1|x|y
```

---

### Phase 6 — Swing + Network

- Swing에 두 캐릭터 표시
- 네트워크로 전달된 좌표를 화면에 반영
- GUI Event와 Network I/O 책임 분리

---

### Phase 7 — GameLoop

- 별도 GameLoop Thread 도입
- 게임 상태의 주기적 갱신

---

### Phase 8 — 공격 / 총알 / 몬스터

- 이동 이외 게임 상태 공유
- 필요한 상태 동기화 규칙 도입

---

### Phase 9 — Server Authority

최소한 아이템 획득처럼 동시에 발생할 수 있는 핵심 게임 상태는 서버가 최종 판정한다.

예:

```text
Client A: 아이템 획득 요청
Client B: 아이템 획득 요청
        ↓
Server가 현재 상태 확인
        ↓
하나의 요청만 승인
        ↓
결과를 Client들에게 전파
```

---

### Phase 10 — 완성 및 확장

핵심 네트워크 구조가 안정된 뒤 필요한 기능을 확장한다.

확장 기능은 핵심 Socket 구조를 대체해서는 안 된다.

---

## 11. GUI Policy

Swing은 네트워크 프로그램을 시각적으로 표현하기 위해 사용한다.

GUI에서 중요한 것은 다음 구조다.

- 사용자 입력 이벤트
- 입력을 Network 송신으로 연결
- 서버 데이터 수신
- 수신된 데이터를 화면에 반영
- EDT와 Network Thread의 역할 분리

시각 디자인 자체는 네트워크 동작보다 우선하지 않는다.

---

## 12. Error Handling Policy

최소한 다음 상황을 처리한다.

- 서버가 실행되지 않은 상태에서 Client 접속
- Client 연결 종료
- `readLine()`이 `null`을 반환하는 경우
- Socket I/O 예외
- 잘못된 Protocol 형식

현재 Phase에서 발생할 수 없는 예외 처리를 과도하게 미리 구현하지 않는다.

---

## 13. Implementation Constraints

1. 현재 Phase만 구현한다.
2. 미래 Phase의 구조를 미리 완성하지 않는다.
3. Socket/Stream/Thread의 핵심 동작을 외부 프레임워크로 감추지 않는다.
4. 복잡한 디자인 패턴은 실제 필요가 생기기 전 도입하지 않는다.
5. 코드가 짧다는 이유만으로 핵심 네트워크 동작을 생략하지 않는다.
6. 리팩터링은 현재 동작을 검증한 뒤 수행한다.
7. 새 Protocol 또는 구조적 결정이 생기면 이 문서를 먼저 갱신한다.

---

## 14. Extension Boundary

다음 개념은 수업에서 학습한 구조를 확장하기 위해 사용할 수 있다.

- Application Protocol
- Game State
- Game State Synchronization
- Game Loop
- Server Authority
- State Machine
- 책임 분리

단, 이것들은 수업 핵심 기술을 대체하는 기술이 아니라 그 위에 쌓는 응용 개념으로 취급한다.

---

## 15. Decision Log

### D-001 — TCP 사용

프로젝트의 핵심 통신은 Java TCP Socket으로 구현한다.

### D-002 — 초기 Protocol은 문자열 기반

초기에는 한 줄 단위 문자열 통신을 사용한다.

### D-003 — 단계적 구현

Phase를 건너뛰어 최종 게임 구조를 먼저 구현하지 않는다.

### D-004 — GUI는 Swing

GUI는 Java Swing을 사용한다.

### D-005 — 핵심 상태는 점진적으로 서버 검증 구조로 확장

초기에는 단순 Relay 구조로 시작하고, Phase 9에서 아이템 획득 등의 충돌 가능한 상태에 Server Authority를 적용한다.
