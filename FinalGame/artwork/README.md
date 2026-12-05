# 에셋 제작

[`assets/`](../assets/)는 게임이 읽고 배포본에 포함하는 이미지, 소리, 글꼴입니다. `artwork/`에는 편집용 격자, atlas, 생성 스크립트와 미리보기가 있습니다.

| 위치 | 역할 |
|---|---|
| [`sprites/`](sprites/CURRENT.md) | 부기, 몬스터, 보스, 방, 아이템의 원본과 스프라이트 내보내기 |
| [`ui/concepts/`](ui/concepts/) | 메뉴·지도·채팅·결과 화면의 시안과 구성 요소 |
| [`compose_audio.py`](../tools/compose_audio.py) | 게임의 배경 음악과 효과음을 WAV로 합성 |

## 그림을 다시 내보내기

저장소 루트에서 제작용 임시 폴더를 만듭니다. 생성 도구와 atlas는 이 폴더의 공통 에셋 경로를 기준으로 입력을 찾습니다. 예를 들어 부기의 걷기 프레임은 아래와 같이 내보냅니다.

```powershell
$assetWorkspace = & .\FinalGame\tools\prepare-artwork.ps1
& (Join-Path $assetWorkspace 'sprites/pixel-grid-v2/export-grid.ps1') -WalkingOnly
```

원본 격자와 제작 스크립트는 `artwork/`에서 편집합니다. 임시 폴더에서 내보낸 결과를 확인하고, 게임에서 사용할 파일은 `assets/`의 같은 상대 경로에 반영합니다. 편집 원본이나 문서에 사용할 미리보기는 `artwork/`에 반영합니다. 코드에서 새 리소스 경로를 사용할 때는 `assets/`에 해당 파일을 추가합니다.
