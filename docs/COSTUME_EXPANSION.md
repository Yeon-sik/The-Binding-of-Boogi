# 상상부기 코스튬 확장

## 현재 구현

- 상점 메모지의 **코스튬** 탭에서 `↑`·`↓`로 상의, 등딱지, 머리를 고르고 `←`·`→`로 아이템을 순환합니다. 상의는 바로 적용되고 등딱지와 머리는 미리 본 뒤 해금·착용 또는 해제합니다. 등딱지 미리보기는 뒷면을 보여줍니다.
- **업적** 탭은 누적 스테이지 진입, 몬스터 처치, 최종 클리어로 계산한 5개 업적을 세 줄씩 보여줍니다. 몬스터 25마리 처치는 나무 등딱지, 최종 클리어 1회는 황금 왕관을 해금합니다. 선택한 업적의 보상은 메모지 하단에 표시됩니다. [정산과 저장](ACCOUNT_SETTLEMENT.md)
- 로그인할 때 내 착용 정보를 읽고, 방에 입장하면 두 플레이어의 착용 정보를 공유합니다. 클라이언트는 필요한 몸 프레임을 백그라운드에서 준비합니다. 기본 복장과 민트 후드티는 각각 대기·걷기 20장과 공격 80장을 공유하며, 다시 착용하거나 방을 바꿔도 캐시를 재사용합니다. [프레임 캐시](../FinalGame/src/MvpSprites.java)
- 왕관은 방향별 머리 부착점과 걷기의 0~1픽셀 상하 이동을 따릅니다. [기본색 시트](../FinalGame/assets/sprites/pixel-grid-v2/costumes/hoodie-basic.png)와 [민트색 시트](../FinalGame/assets/sprites/pixel-grid-v2/costumes/hoodie-mint.png)를 각각 읽어 미리보기와 게임에 사용합니다. 민트 시트는 기존 천 마스크를 기준으로 상의의 네 가지 명암만 바꿉니다.

## 다음 에셋을 만들 때

- **색상 추가**. 천 마스크의 행은 정면·왼쪽·오른쪽·뒤 순서입니다. 각 행의 64×64 칸은 대기 1장, 걷기 4장, 공격용 몸통 1장, 공격 팔 4장입니다. 같은 옷의 새 색상은 이 마스크와 기존 명암을 재사용합니다. [천 마스크](../FinalGame/assets/sprites/pixel-grid-v2/costumes/hoodie-mask.png)
- **시트 갱신**. 원본 걷기·공격 프레임이나 천 마스크를 수정한 뒤 저장소 루트에서 `java .\FinalGame\tools\GenerateHoodieSheets.java`를 실행합니다. 기본·민트 상의와 나무 등딱지 조합 시트를 함께 갱신합니다. [시트 생성 코드](../FinalGame/tools/GenerateHoodieSheets.java)
- **형태 변경**. 후드를 벗기거나 더 작은 등껍질로 바꿀 때는 가려졌던 머리와 등을 먼저 그립니다. 신발은 걷기 자세별 발 윤곽에 맞춥니다. [기존 부위별 원본](../FinalGame/assets/sprites/pixel-grid-v2/attack-v1/README.md)

## 검증

- 로컬 TLS·SQLite로 신규 계정의 무료 색상 적용, 기본색 복원, 착용 상태 저장과 왕관 해금 조건을 확인합니다. [정산 테스트](../FinalGame/test/run-settlement.ps1)
- 두 클라이언트가 준비 전에 같은 착용 정보를 받고 이동·공격하는지 검사합니다. 화면 테스트는 양쪽 시점의 머리 부착 위치와 몸 프레임을 픽셀로 비교하고, 플레이 중 합성 횟수가 증가하면 실패합니다. [로비 테스트](../FinalGame/test/RoomClientAcceptanceTest.java) · [화면 테스트](../FinalGame/test/MvpAssetsScreenTest.java)
