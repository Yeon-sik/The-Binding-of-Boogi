# 적 투사체 이펙트

한성냥이의 침탄, VS Code 보스의 오류탄, 클로드의 쪽지에 연결한 발사·충돌 효과다. 내장 이미지 생성 도구로 제작한 원본과 전체 [프롬프트](prompts.json)를 보관한다. 게임용 PNG는 `FinalGame/assets/sprites/pixel-grid-v2/enemy-projectile-effects-v1/`에 있다.

| PNG | 표시 | 전체 길이 | 크기 |
|---|---|---:|---:|
| `nyang-release-sheet.png` | 침 발사 시 작은 녹색 분사 | 160ms | 32px |
| `nyang-impact-sheet.png` | 침탄 충돌 시 녹색 방울 | 280ms | 48px |
| `error-release-sheet.png` | 오류탄 발사 시 붉은 섬광·조각 | 160ms | 56px |
| `error-impact-sheet.png` | 오류탄 충돌 시 붉은 오류 파편 | 240ms | 72px |
| `note-release-sheet.png` | 쪽지 발사 시 종이 바람 | 160ms | 44px |
| `note-impact-sheet.png` | 쪽지 충돌 시 구겨지고 찢어지는 종이 | 280ms | 56px |

각 시트는 4열 × 2행, 8프레임이다. 셀 전체를 32×32 논리 픽셀로 캐시하며 방향은 오른쪽을 기준으로 회전한다. 원본 파일은 변경하지 않고, 표시 캐시에서만 알파 8 이하의 미세한 노이즈를 비운다.

발사 효과는 탄과 캐릭터 뒤에, 충돌 파편은 앞에 그린다. 작은 침탄도 발사 섬광에 가리지 않고 볼 수 있다.

확정 스냅샷의 탄 ID와 발사자 종류를 추적한다. 같은 위치에서 동시에 나오는 VS Code의 세 발과 클로드 2페이즈의 다섯 발은 발사 효과를 겹쳐 그리지 않는다. 클로드 1페이즈의 서로 다른 발사점은 각각 표시한다. 탄의 실제 비행에는 기존 투사체 에셋을 사용한다.

탄이 사라지면 관측된 이동 구간을 따라 플레이어·장애물·방 경계 중 먼저 닿는 위치에서 충돌 효과를 표시한다. 보호막이나 무적 시간에 막혀 HP가 줄지 않은 탄도 표시한다. 초기 한 번만 관측된 탄은 정확한 속도를 알 수 없으므로 마지막 좌표와 공개된 방향으로 표시한다. 피해·속도·피격 범위·네트워크 형식은 서버 규칙을 그대로 사용한다.

최초 접속 시 이미 날아가던 탄의 발사를 재생하지 않는다. 방·층 이동, 긴 수신 공백, 부활, 경기 종료 때 추적을 초기화한다. 방 정리와 클로드 변신으로 일괄 삭제한 탄에는 가짜 충돌을 만들지 않는다. 발사자가 죽은 뒤 남아 있는 침탄도 원래 종류로 추적한다. 기존 효과와 합쳐 최대 128개만 보관한다.

```powershell
.\FinalGame\run-mvp-preview.ps1 -RoomTemplate NYANG_CROSSFIRE
.\FinalGame\run-mvp-preview.ps1 -Boss
.\FinalGame\run-mvp-preview.ps1 -Claude
.\FinalGame\test\run-mvp-game.ps1
```

화면 검사는 `build/enemy-projectile-effects/screens-*`에 종류별 프레임 표, `enemy-projectiles-preview.gif`와 실제 전장 이미지를 만든다.
