# 생성 과정의 중간 원본

이 폴더의 이미지는 최종 캐릭터·아이템 이미지가 아닙니다. 얼굴 정리와 가슴 글자 제거 등 후속 수정 전 원본을 재출력용으로 보관합니다.

Google Docs와 동일한 최종 이미지는 한 단계 위 폴더의 `boogi-idle-8x.png`, `items-sheet-8x.png`입니다. 실제 게임용 원본은 `boogi-idle-64.png`, `items/*.png`입니다.

`items-shaded-generated.png`는 2026-11-05에 만든 아이템 음영 참고 시안입니다. `export-grid.ps1`은 여기서 재질별 음영색만 읽어 기존 32×32 아이템의 채색 영역에 적용합니다. 원래 투명 영역과 검은 선은 유지하며, 이 중간 시안을 직접 게임이나 문서에 넣지 않습니다. 해당 프롬프트는 `items-shading-prompts.json`에 기록합니다.

`character-idle-shaded.png`는 정면 대기의 명암 참고 원본입니다. 실제 64×64 픽셀 배치는 `boogi-idle-64.grid.txt`에 저장하며, `export-grid.ps1 -IdleOnly`로 정면 대기 원본과 확대본을 내보냅니다. 격자 색상 문자는 `KNSHBFfbrRgmoc` 순서로 기본 14색에 대응하고 `.`은 투명 픽셀입니다. 일반 재출력은 격자 파일을 그대로 읽으므로 도트가 다시 축소되거나 외곽선이 자동으로 변형되지 않습니다. 프롬프트는 `idle-redraw-prompts.json`에 기록합니다.

최신 걷기의 동작 원본은 `walk-motion-base/`의 64×64 PNG 16개이며, 이전 보행의 실루엣과 손발 위치를 그대로 사용합니다. `walk-material-repair-generated.png`는 파란색 계열의 명암을 정하기 위한 참고 시안입니다. 최종 격자는 `movement-grids/`, 프롬프트는 `walk-repair-prompts.json`에 저장합니다.
