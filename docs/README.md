# 개발 문서 안내

## 현재 실행과 구현

- [게임 실행과 Windows 릴리스](../RUN.md) · 로컬 v8, v7·v5 호환 실행, Railway 접속용 ZIP 빌드와 게시.
- [Railway 배포](../RAILWAY.md) · TCP Proxy, 영속 Volume, 서버 지문과 운영 확인.
- [공통 계약](CONTRACT.md) · v7·v8의 Java 타입, 게임 호출, 입력, 이벤트, 스냅샷 형식.
- [계정 자산 정산](ACCOUNT_SETTLEMENT.md) · SQLite 저장과 골드 지급, 서버 재시작 복구.
- [던전 구현과 개발 계획](DUNGEON_PLAN.md) · v8과 기본 로컬 연습의 랜덤 던전. 1스테이지는 6~7개 방, 2스테이지는 8~9개 방을 생성한다.
- [에셋 연결](ASSET_INTEGRATION.md) · 이동·공격 합성, 종이 탄환, 몬스터 이미지와 검사.

기본 서버와 GUI는 v8이다. 두 계정이 같은 방에서 준비하면 랜덤 던전이 시작된다. 서버 없이 탐험하려면 저장소 루트에서 `FinalGame/run-mvp-preview.ps1`을 실행한다. 검증 명령은 [실행 안내](../RUN.md#검증)를 따른다.

## 개발 기록

- [v6 클라이언트와 대기실](V6_CLIENT_LOBBY.md) · 최초 인증과 방 UI를 연결한 당시 기록.
- [고정 일반방과 임시 보스방](FIXED_ROOMS_IMPLEMENTATION.md) · 랜덤 던전 이전의 고정 지도 실험과 회귀 검사.
- [B1 전투 모듈](B1_IMPLEMENTATION.md)과 [B3 게임 화면](B3_IMPLEMENTATION.md) · 초기 전투 모듈과 로컬 화면의 구현 경계.
- [초기 MVP 계획](MVP_PLAN.md), [M0 인계](M0_HANDOFF.md), [M0 구현과 검사](M0_IMPLEMENTATION.md) · 당시의 A/B 소유 경계와 진행 기록.
