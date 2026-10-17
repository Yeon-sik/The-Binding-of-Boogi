# 12번 다중 클라이언트 채팅 학습 책갈피

기록일: 2026-10-17

현재 위치는 `JavaChatServer`의 `UserService` 생성자 진입 부분이다. 다음 학습은 **클라이언트가 닉네임을 보내고 서버가 읽는 연결 과정**부터 시작한다. 이 부분은 설명을 받았지만 아직 학습하지 않았다.

## 학습 범위

- 자료: `lecture/네트워크프로그래밍 12_서버-클라이언트 채팅 프로그램 (다중 클라이언트 구현)_실습 파일`
- 주요 파일: `JavaChatServer 소스 코드.txt`
- Phase 2 완료를 전제로 12번 강의 학습을 시작했다. 이 기록에서 Phase 2의 실행이나 재작성 능력을 다시 검증한 것은 아니다.
- 서버 실행, 생성자의 화면 구성, 접속 대기 스레드까지 흐름을 설명했다.
- `UserService`의 로그인 처리와 이후 메시지 중계는 아직 학습 완료로 보지 않는다.

## 내가 설명한 흐름과 보정한 내용

### 1. 서버 실행

```text
main 실행
→ EventQueue.invokeLater()로 GUI 생성 작업 등록
→ EDT에서 Runnable의 run() 실행
→ new JavaChatServer()로 객체 생성 및 생성자 실행
→ 생성자가 끝나면 frame 변수에 객체 참조 저장
→ frame.setVisible(true)로 창 표시
```

처음에는 EventQueue의 역할을 모르는 상태였다. EDT는 Swing의 GUI 이벤트와 화면 갱신을 담당하는 스레드라는 설명을 받았다. `Runnable` 객체를 만드는 것만으로 새 스레드가 실행되는 것은 아니다.

### 2. 생성자와 서버 시작 버튼

생성자는 프레임, 패널, 스크롤 영역, 텍스트 영역, 포트 입력란, 버튼을 구성한다. 버튼 리스너를 등록하는 것과 버튼 동작을 실행하는 것은 시점이 다르다.

```text
생성자 실행: 화면 구성 및 리스너 등록
버튼 클릭: actionPerformed() 실행
  → ServerSocket 생성
  → 서버 실행 문구 출력
  → 버튼과 포트 입력란 비활성화
  → AcceptServer 객체 생성
  → accept_server.start()
```

위 흐름은 서버 소켓이 정상 생성되는 경우를 기준으로 한다.

`textArea`는 멤버변수라서 자동으로 화면에 표시되는 것이 아니다. 생성자에서 만든 `JTextArea` 객체를 `scrollPane.setViewportView(textArea)`로 화면에 붙이고, `AppendText()`도 같은 객체를 참조해 내용을 추가한다.

### 3. AcceptServer

```text
접속 대기 문구 출력
→ socket.accept()에서 접속 대기
→ 접속한 클라이언트와 통신할 서버 측 Socket 받기
→ new UserService(client_socket)로 객체 생성 및 생성자 실행
→ 생성자가 끝나면 UserVec에 new_user 추가
→ 참가자 수 출력
→ new_user.start()
→ 다음 접속을 받기 위해 반복
```

- `socket` 변수의 타입은 `ServerSocket`이다.
- `accept()`가 반환하는 `client_socket`은 특정 클라이언트와 통신할 서버 측 `Socket`이다.
- 벡터에 저장하는 것은 이름 문자열이 아니라 `UserService` 객체다.
- `@Override`가 없어도 정확한 시그니처의 `run()`은 재정의된다. `@Override`는 재정의가 맞는지 컴파일러가 검사하게 해준다.
- `AcceptServer`에는 정상 종료를 위한 반복문 탈출 처리가 없다. 창을 닫으면 `EXIT_ON_CLOSE` 설정으로 프로그램 전체가 종료된다.

## 답변으로 확인한 이해

`new_user.start()`를 지워도 `new UserService(client_socket)`는 실행된다. 따라서 정상적인 로그인 처리가 끝난다는 전제에서 생성자 동작, 벡터 등록, 사용자 입장과 참가자 수 출력까지 진행된다. 이 과정은 AcceptServer 스레드에서 실행된다.

하지만 `UserService.run()`은 실행되지 않는다. 클라이언트에서 채팅을 입력하고 전송할 수는 있어도, 서버에서 해당 사용자의 후속 메시지를 읽고 중계하는 작업이 수행되지 않는다.

```java
new_user.start(); // 새 스레드를 시작하여 그 스레드에서 run() 실행
new_user.run();   // 현재 스레드에서 일반 메서드처럼 run() 실행
```

`run()`을 직접 호출하면 AcceptServer 스레드가 사용자 메시지 수신 반복문을 실행하게 되어 다음 `accept()`로 돌아가지 못한다는 설명을 받았다.

## 다음에 시작할 부분

현재 읽기 시작한 코드는 다음 구간이다.

```java
public UserService(Socket client_socket) {
    this.client_socket = client_socket;
    this.user_vc = UserVec;
    // 다음 학습: 스트림 구성과 첫 로그인 메시지 수신
}
```

다음 질문부터 하나씩 확인한다.

1. 전달받은 Socket과 ServerSocket은 어떻게 다른가?
2. `this.user_vc = UserVec`는 같은 벡터를 참조하는 것인가, 복사하는 것인가?
3. 클라이언트 입력란의 닉네임은 어디에 저장되고 어느 코드에서 전송되는가?
4. 클라이언트의 출력 스트림과 서버의 입력 스트림은 어떻게 연결되는가?
5. `DataInputStream`과 `readUTF()`는 무엇을 읽으며 언제 기다리는가?
6. 받은 문자열에서 `split(" ")`와 `msg[1]`로 무엇을 꺼내는가?

이 질문들은 아직 이해도 확인을 마치지 않았다. 직전의 닉네임 전달 설명을 이해했다고 가정하지 말고, 클라이언트와 서버 양쪽 코드를 연결하는 부분부터 다시 진행한다.

## 아직 하지 않은 검증

- 이번 학습에서 직접 실행한 결과 확인
- 핵심 코드를 원본 없이 재작성
- 로그인 처리와 메시지 중계 흐름 설명
- 12번 학습 완료 및 다음 강의로 진행할지 판정
