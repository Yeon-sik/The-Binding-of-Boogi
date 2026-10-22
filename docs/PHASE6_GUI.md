# Phase 6 GUI 실행 안내

> 현재는 배포·보안 기반과 Phase 7 서버 GameLoop를 적용했다. 서버에 표시되는 접속 코드가 추가로 필요하며 통신은 TLS 1.3을 사용한다. 최신 실행 절차는 [Windows 배포 안내](WINDOWS_DISTRIBUTION.md), 게임 루프는 [SPEC](SPEC.md#phase-7--서버-gameloop), 보안·검증 범위는 [배포·보안 기준](SECURITY_BASELINE.md)을 따른다. 아래는 Phase 6 당시 기능 설명이며, 테스트 명령은 현재 누적 보안 시험으로 연결된다.

이 문서는 Phase 6에서 완료한 GUI를 설명한다. Phase 4의 메시지 중계, Phase 5의 서버 검증 이동, Phase 6의 Swing 화면을 함께 사용할 수 있다.

공부할 핵심 개념과 확인 질문은 [Phase 6 학습 요약](learning/PHASE6_STUDY.md)을 따른다.

## 실행

JDK 21 이상이 필요하다. 저장소 루트의 PowerShell 터미널에서 서버를 실행한다.

```powershell
./FinalGame/run.ps1 -Mode server
```

다른 터미널 두 개에서 클라이언트를 각각 실행한다.

```powershell
./FinalGame/run.ps1 -Mode client
```

각 창에서 `localhost`, `5000`을 확인하고 **접속**을 누른다. 주소나 포트는 접속 전에 화면에서도 바꿀 수 있다. JDK를 찾지 못하면 각 명령에 `-JdkHome 'JDK 설치 경로'`를 추가한다.

Eclipse에서는 JavaSE-21로 프로젝트를 가져온 뒤 `GameServer`를 한 번, `GameClient`를 두 번 Run As → Java Application으로 실행한다.

## 조작

- 청록색 캐릭터가 자신이며 노란색 캐릭터가 다른 접속자다.
- 방향키, WASD, 화면의 방향 버튼으로 이동한다. 채팅이나 주소를 입력할 때는 캐릭터가 이동하지 않는다.
- 이동 요청은 서버 확인 후 두 화면에 반영된다. 오른쪽에서 자신의 ID, 확정 좌표, 접속 인원을 확인한다.
- 채팅 입력 후 Enter 또는 **전송**을 누르면 모든 접속자에게 전달된다.
- **연결 해제**를 누르면 자신의 상태가 화면에서 사라지고 다른 창에서도 해당 플레이어가 제거된다. 다시 접속하면 새 ID와 현재 접속자들의 좌표를 받는다.
- 창을 닫아도 연결 자원이 정리된다. 서버는 실행 터미널에서 Ctrl+C로 종료한다.

## 검증

```powershell
./FinalGame/test/run-phase6.ps1
```

실제 TCP와 Swing 이벤트를 사용해 중계, 서버 검증, 두 화면의 이동·채팅 일치, 재접속과 종료를 확인한다. 로그와 화면 렌더링 PNG는 테스트가 출력한 경로에서 볼 수 있다. 자세한 Protocol과 Thread 책임은 [SPEC.md](SPEC.md)의 Phase 4~6 항목에 기록되어 있다.

Phase 6의 완료 범위는 접속·이동·채팅 GUI다. 현재는 Phase 7 GameLoop까지 추가했으며 공격·총알·몬스터 표시는 Phase 8의 범위다.
