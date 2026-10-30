# Network Game | 서버 권위형 2인 이상 협동 생존 게임

> Java 21과 Swing으로 구현한 네트워크 협동 게임으로, 서버가 이동·공격·피격·아이템·승패를 판정하고 여러 클라이언트에 상태를 동기화한다.

| 항목 | 내용 |
| --- | --- |
| 프로젝트 형태 | 네트워크 프로그래밍 팀 프로젝트 / 개인 서버·프로토콜 구현 중심 |
| 담당 범위 | 서버 권위 상태 관리, 네트워크 프로토콜, 보안, 이벤트 기록, 배포 구조 |
| 문서 기준 | `main@2bddb6c91faabd35800688295553c365e3c79953` |
| 주요 기술 | Java 21, Swing, TCP, TLS 1.3, SHA-256, Railway |
| Repository | [Yeon-sik/Network-Game](https://github.com/Yeon-sik/Network-Game) |
| 상세 문서 | [Project_Detail.md](./Project_Detail.md) |

## 30초 요약

- **문제**: 여러 플레이어가 같은 게임 세계를 공유할 때 각 클라이언트의 입력과 상태가 충돌하면 게임 결과를 신뢰하기 어렵다.
- **해결**: 서버를 authoritative source로 두고 이동·공격·피격·아이템·승패를 서버가 확정한 뒤 snapshot과 event를 클라이언트에 전달한다.
- **핵심 기능**: 준비 → 이동·조준·발사 → 아이템 → 3웨이브 승패 → 재시작의 전체 루프, 채팅, 상태 동기화, 이벤트 ledger, TLS 1.3 서버 인증, rate limiting, Windows 패키징, Railway 배포 설정을 포함한다.
- **기술적 차별점**: 단순 소켓 채팅이 아니라 authoritative game state, protocol version handshake, persistent server identity, SHA-256 연결 이벤트 기록까지 네트워크 정확성과 실패 경계를 함께 다룬다.
- **검증 경계**: 저장소에 자동 회귀 검사와 Railway 설정이 존재하며 관련 구현 기록이 남아 있다. 이번 문서 작업에서는 테스트나 실제 인터넷망 접속을 재실행하지 않았다.

## 문제와 해결

| 사용자/시스템 문제 | 해결 방식 |
| --- | --- |
| 클라이언트마다 게임 상태가 달라질 수 있다 | 서버가 world state와 승패를 확정하고 snapshot을 배포한다 |
| 메시지 순서·누락으로 경기 기록을 신뢰하기 어렵다 | 연속 event sequence와 SHA-256 연결 ledger를 유지한다 |
| 잘못된 서버에 접속할 위험이 있다 | TLS 1.3과 persistent server certificate fingerprint를 검증한다 |
| 과도한 입력이 서버를 압박할 수 있다 | bounded line reader와 rate limiter로 입력 경계를 둔다 |
| 로컬 시연과 외부 배포 환경이 다르다 | 로컬 실행과 Railway TCP Proxy/Volume 설정을 분리해 문서화한다 |

## 핵심 사용자 흐름

```text
서버 실행
  → 클라이언트 2명 이상 접속
  → HELLO/WELCOME 버전 확인 + 서버 인증
  → 전원 준비
  → 서버 권위형 3웨이브 게임 진행
  → 상태 snapshot / event 동기화
  → 승패 확정
  → 재시작 또는 종료
```

## 현재 경계

게임의 핵심 목적은 네트워크 프로그래밍 학습과 협동 상태 동기화다. 상용 게임 수준의 매치메이킹, 계정 시스템, 치트 방지 플랫폼, 대규모 동시 접속을 목표로 하지 않는다.
