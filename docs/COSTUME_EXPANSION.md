# 상상부기 코스튬 확장

## 현재 구현

- 황금 왕관과 민트 후드티는 각각 10골드입니다. 로그인 후 메인 메뉴 우측 하단 상점에서 구매하면 자동 착용합니다. 보유한 상품은 개별 착용·해제가 가능하며 방에 들어가면 장비가 고정됩니다. 기존 왕관 구매자는 착용 상태로 시작합니다. [정산과 저장](ACCOUNT_SETTLEMENT.md)
- 로그인할 때 내 착용 정보를 읽고, 방에 입장하면 두 플레이어의 착용 정보를 공유합니다. 클라이언트는 필요한 몸 프레임을 백그라운드에서 준비합니다. 기본 복장과 민트 후드티는 각각 대기·걷기 20장과 공격 80장을 공유하며, 다시 착용하거나 방을 바꿔도 캐시를 재사용합니다. [프레임 캐시](../FinalGame/src/MvpSprites.java)
- 왕관은 방향별 머리 부착점과 걷기의 0~1픽셀 상하 이동을 따릅니다. 후드티는 합성 전에 천 부분만 칠해 얼굴·손·등껍질과 공격 팔의 겹침 순서를 보존합니다. [왕관 렌더링](../FinalGame/src/MvpArenaRenderer.java) · [몸과 팔 합성](../FinalGame/src/MvpBoogiSprites.java)

## 다음 에셋을 만들 때

- **색상 추가**. 천 마스크의 행은 정면·왼쪽·오른쪽·뒤 순서입니다. 각 행의 64×64 칸은 대기 1장, 걷기 4장, 공격용 몸통 1장, 공격 팔 4장입니다. 같은 옷의 새 색상은 이 마스크와 기존 명암을 재사용합니다. [천 마스크](../FinalGame/assets/sprites/pixel-grid-v2/costumes/hoodie-mask.png)
- **형태 변경**. 후드를 벗기거나 더 작은 등껍질로 바꿀 때는 가려졌던 머리와 등을 먼저 그립니다. 신발은 걷기 자세별 발 윤곽에 맞춥니다. [기존 부위별 원본](../FinalGame/assets/sprites/pixel-grid-v2/attack-v1/README.md)

## 검증

- 로컬 TLS·SQLite로 구매, 중복 차감 방지, 착용·해제와 계정 저장을 확인합니다. [정산 테스트](../FinalGame/test/run-settlement.ps1)
- 두 클라이언트가 준비 전에 같은 착용 정보를 받고 이동·공격하는지 검사합니다. 화면 테스트는 양쪽 시점의 머리 부착 위치와 몸 프레임을 픽셀로 비교하고, 플레이 중 합성 횟수가 증가하면 실패합니다. [로비 테스트](../FinalGame/test/RoomClientAcceptanceTest.java) · [화면 테스트](../FinalGame/test/MvpAssetsScreenTest.java)
