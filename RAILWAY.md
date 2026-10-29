# Railway 배포

저장소 루트를 Railway의 Root Directory로 사용합니다. Dockerfile과 railway.toml이 자동 빌드 및 실행을 설정합니다. Java 21 JDK 이미지의 keytool을 사용해 기존 TLS 인증서를 생성합니다.

1. GitHub 저장소를 Railway 서비스에 연결합니다.
2. Variables에서 PORT=5000, MAX_CLIENTS=8을 설정합니다.
3. 영구 Volume을 추가해 /data에 마운트합니다. 승인 기기와 서버 데이터가 여기에 저장됩니다.
4. Settings > Networking > TCP Proxy에서 내부 포트 5000을 지정합니다. HTTP 도메인과 HTTP healthcheck는 설정하지 않습니다.
5. 기기 인증은 유지됩니다. 각 클라이언트에서 내보낸 공개 .ngdevice 파일을 Railway 컨테이너의 /data/approved-devices/에 넣어야 접속할 수 있습니다. 개인 identity.key는 업로드하지 않습니다. Railway SSH 등으로 파일을 배치한 뒤 서버 로그의 등록 기기 수를 확인합니다.
6. 클라이언트에 TCP Proxy 도메인, 외부 포트, 서버 로그의 JOIN_CODE 전체를 입력합니다. 재시작할 때 접속 코드가 바뀝니다.

복제본은 1개로 유지합니다. 게임 상태는 메모리에 있으므로 재시작하면 초기화됩니다. 기본 로컬 실행은 여전히 127.0.0.1입니다. 클라우드 실행 스크립트에서만 --bind 0.0.0.0을 지정합니다.

장치 검사 없이 접속하는 모드는 이 설정에 포함하지 않았습니다. Railway에서의 실제 빌드 및 접속은 배포 후 확인해야 합니다.