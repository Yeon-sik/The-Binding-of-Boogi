# Phase 6 학습 요약

현재 구현은 **Phase 4 메시지 중계 → Phase 5 이동 Protocol → Phase 6 Swing GUI + Network**까지다. 구현·실행 성공과 자신의 이해도 통과는 따로 확인한다. 프로젝트 Phase와 강의 번호·주차는 서로 다르다.

## 1. 강의 기본기 — 반드시 설명하고 다시 작성할 내용

| 영역 | 알아야 할 내용 |
|---|---|
| 객체와 실행 단위 | 객체와 참조변수, 생성자, 멤버·지역변수, 같은 객체 참조와 복사, JVM과 Thread의 차이 |
| 연결 | IP·Port·localhost, ServerSocket과 Socket의 역할, accept의 반환값과 대기 조건 |
| Stream | 입력·출력 방향, byte와 문자·인코딩, InputStream → InputStreamReader → BufferedReader의 역할 |
| 메시지 경계 | write·줄바꿈·flush의 차이, readLine과 readUTF의 메시지 구분 방식, EOF와 예외 |
| Thread | Runnable·Thread, start와 run의 차이, 생성자·일반 메서드를 실행하는 Thread, blocking 위치 |
| GUI 통신 | JFrame·JTextField·JTextArea, ActionListener 등록과 실행, EDT와 수신 Thread의 역할 |
| 다중 접속·중계 | 연결별 Socket·서비스 객체, Vector의 요소와 참조 공유, WriteOne·WriteAll의 송신 대상 |
| 종료·공유 상태 | bye·EOF·Socket.close, volatile의 가시성, daemon과 JVM 종료, 공유 목록·메시지 송신 보호 |

12·13번 강의는 DataInputStream/DataOutputStream의 readUTF/writeUTF를, 현재 프로젝트는 BufferedReader/BufferedWriter의 줄 단위 통신을 사용한다. 서로 같은 메시지 형식으로 취급하지 않는다.

## 2. 프로젝트 적용 — Phase 5~6에서 추가한 내용

- **요청과 확정 구분:** 클라이언트는 MOVE를 요청하고, 서버가 연결의 playerId·필드 수·정수·좌표 범위를 확인한다. 거절하면 상태를 유지한다.
- **서버 상태 우선:** 클라이언트는 입력만으로 좌표를 바꾸지 않고 STATE를 받은 뒤 화면에 반영한다.
- **초기화와 종료:** WELCOME으로 ID를 받고 STATE들로 현재 접속자 상태를 구성한다. READY 후 입력을 활성화하고 LEFT 수신 시 해당 플레이어를 제거한다.
- **화면 상태 소유권:** 클라이언트의 표시 상태 Map과 Swing 컴포넌트는 EDT에서 변경한다. 네트워크 수신 결과는 invokeLater로 넘긴다.

### 이동 한 번의 전체 흐름

사용자 입력(EDT) → MOVE 요청 → 송신 큐/NetworkSender → 서버 수신·검증 → STATE 배포 → NetworkReceiver 수신 → invokeLater(EDT) → 좌표 반영·repaint

### 코드 읽는 순서

1. [GameServer](../../FinalGame/src/GameServer.java): main의 accept, 연결 등록·삭제, receive의 검증·배포.
2. [ServerReceiver](../../FinalGame/src/ServerReceiver.java): 연결별 수신 루프, 송신 큐, 종료 처리.
3. [GameClient](../../FinalGame/src/GameClient.java)와 [ClientReceiver](../../FinalGame/src/ClientReceiver.java): 연결·송신·수신 Thread.
4. [GameClientPanel](../../FinalGame/src/GameClientPanel.java): 이벤트 등록 → requestMove/sendChat → handleMessage → 화면 반영.

## 3. 강의 원본과 구분할 추가 구현

- 교수 12번 중계 서버는 서비스 Thread에서 수신 후 직접 전체 송신한다. 현재 서버는 연결마다 수신·송신 Thread를 각각 둔다. Thread 개수는 실행 중인 코드와 조건을 보고 계산한다.
- 현재 send의 성공은 **큐 등록 성공**이다. 실제 write/flush 완료나 서버의 이동 승인을 뜻하지 않는다.
- 송신 큐와 추가 Thread는 메시지 섞임·송신 순서·느린 연결을 처리하기 위한 확장이다. AtomicBoolean·CountDownLatch·Consumer·record의 세부 사용법은 기본 통신 흐름을 이해한 뒤 공부한다.
- 필요한 동기화와 EDT 전달은 이해하되, 색상·폰트·그래픽 효과·WindowBuilder 조작은 학습 우선순위를 낮춘다.

## 4. 스스로 답할 질문

1. accept가 반환한 Socket은 어느 프로그램의 객체이며 무엇을 담당하는가?
2. 줄바꿈 없이 flush만 하면 readLine은 무엇을 기다리는가? readUTF도 같은가?
3. UserService 생성자에서 로그인 수신을 기다리면 어느 Thread가 멈추며 다음 accept는 가능한가?
4. A의 메시지를 B에게 전달할 때 어느 객체의 출력 Stream에 쓰는가?
5. start 대신 run을 호출하거나 EDT에서 수신 무한루프를 실행하면 무엇이 달라지는가?
6. 다른 playerId 또는 범위 밖 좌표를 요청하면 서버 상태와 상대 화면은 어떻게 되는가?
7. 입력 이벤트, 큐 등록, 실제 송신, 서버 승인, 화면 반영은 각각 언제 일어나는가?
8. EOF·통신 예외·창 닫기 때 무엇을 정리해야 하며 volatile만으로 blocking 입력을 끝낼 수 있는가?

## 5. 학습 순서와 통과 기준

04~07번 연결·Stream·Thread → 11번 GUI 송수신 → 12·13번 다중 접속·중계 → 현재 프로젝트의 MOVE·화면 반영 → 추가 동시성 처리 순서로 읽는다. 14번 명령 처리와 게임 예제의 시험 포함 범위는 교수 공지·실제 수업자료를 따른다.

각 단계에서 **자기 말로 설명 → 조건을 바꾼 문제 해결 → 핵심 코드 재작성 → 실제 실행 확인**을 수행한다. GameLoop·공격/총알/몬스터·Ledger/Hash Chain은 후속 Phase에서 추가한다.

참고: [공유 목표](../GOAL.md) · [구현 명세](../SPEC.md) · [GUI 실행 안내](../PHASE6_GUI.md) · [12번 학습 책갈피](NO12_BOOKMARK.md)
