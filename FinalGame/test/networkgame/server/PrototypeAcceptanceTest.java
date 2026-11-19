package networkgame.server;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.SwingUtilities;

import networkgame.client.GameClient;
import networkgame.client.legacy.GameClientPanel;
import networkgame.game.legacy.EventLedger;
import networkgame.game.legacy.GameRules;
import networkgame.game.legacy.GameSession;
import networkgame.game.legacy.GameWorld;
import networkgame.game.legacy.LedgerEntry;
import networkgame.game.legacy.LedgerReplica;
import networkgame.game.legacy.PlayerState;
import networkgame.game.legacy.WorldSnapshot;

// v5 협동 전투의 원장, 충돌, 전체 경기, 실제 소켓과 Swing 화면을 검증한다.
public final class PrototypeAcceptanceTest { // 전투·순서·원장·실제 TLS 두 클라이언트의 통합 검증
    private static int passed; // 완료한 시험 묶음 수

    private PrototypeAcceptanceTest() { } // 실행용 테스트 객체 생성 방지

    public static void main(String[] args) throws Exception { // 결정적 모델 시험과 실제 연결 시험 실행
        Path artifacts = Path.of(args[0]); // 이번 실행의 검증 결과 위치
        Files.createDirectories(artifacts);
        System.setProperty("networkgame.dataDir", artifacts.resolve("data").toAbsolutePath().toString());
        if (args.length > 1 && args[1].equals("--gui-only")) {
            guiRound(artifacts);
            System.out.println("GUI_ARTIFACTS=" + artifacts.toAbsolutePath());
            return;
        }
        ledgerIntegrity();
        collisionAndLimits();
        directionalShots();
        modelRounds();
        if (args.length < 2 || !args[1].equals("--model-only")) {
            networkRound();
            guiRound(artifacts);
        }
        Files.writeString(artifacts.resolve("prototype-result.txt"), "PASS: " + passed + " groups\n"
                + (passed == 5 ? "Scope: deterministic engine, ledger integrity, local TLS clients, Swing controls/render\n"
                        : "Scope: deterministic engine and ledger integrity only\n")
                + "LAN and external networks were not tested by this suite.\n");
        System.out.println("ALL PROTOTYPE TESTS PASSED: " + passed);
        System.out.println("ARTIFACTS=" + artifacts.toAbsolutePath());
    }

    private static void ledgerIntegrity() { // 중복·순서·변조·누락·재현·새 라운드 경계 시험
        List<String> lines = new ArrayList<>(); // 서버가 등록한 실제 배포 순서
        EventLedger ledger = new EventLedger(lines::add); // 시험 원장
        ledger.startRound();
        ledger.append("START", "P1,P2"); ledger.append("WAVE", "1");
        ledger.append("KILL", "P1,M1"); ledger.append("PICKUP", "P2,I1");
        LedgerReplica replica = new LedgerReplica(); // 독립적으로 복제할 기록
        replica.begin(ledger.state().epoch());
        for (LedgerEntry entry : ledger.state().entries()) { check(replica.accept(LedgerEntry.parse(entry.message())), "first apply"); }
        check(replica.scores().get("P1").points() == 10 && replica.scores().get("P2").points() == 5, "replayed scores");
        LedgerEntry last = ledger.state().entries().getLast(); // 중복 재전송 대상
        check(!replica.accept(last) && replica.size() == 4 && replica.scores().get("P2").pickups() == 1, "duplicate ignored");
        reject(() -> replica.accept(LedgerEntry.create(last.epoch(), 4, "PICKUP", "P1,I1", last.previousHash())), "conflicting duplicate");
        reject(() -> replica.verifyHead(last.epoch(), 5, last.hash()), "truncated suffix detected by head");
        reject(() -> replica.begin("a".repeat(32)), "cannot reset active ledger");
        LedgerReplica missing = new LedgerReplica(); // 순서가 빠진 복제본
        missing.begin(last.epoch());
        reject(() -> missing.accept(ledger.state().entries().get(1)), "gap/out-of-order");
        LedgerEntry first = ledger.state().entries().getFirst(); // 변조할 첫 기록
        reject(() -> missing.accept(new LedgerEntry(first.epoch(), 1, "START", "P1,P3", first.previousHash(), first.hash())), "tampered payload");
        reject(() -> missing.accept(new LedgerEntry("b".repeat(32), 1, first.type(), first.payload(), first.previousHash(), first.hash())), "wrong epoch");
        ledger.append("WAVE", "2"); ledger.append("WAVE", "3"); ledger.append("END", "WIN,CLEARED");
        for (LedgerEntry entry : ledger.state().entries().subList(4, 7)) { replica.accept(entry); }
        check(replica.result().equals("WIN") && replica.head().equals(ledger.state().head()), "same final head and outcome");
        replica.begin("a".repeat(32));
        check(replica.size() == 0 && replica.scores().isEmpty(), "new round resets only after completion");
        GameSession session = new GameSession(); // 실제 클라이언트와 같은 수신 검증 경로
        ledger.replay(session::receive);
        WorldSnapshot snapshot = new WorldSnapshot(ledger.state().epoch(), 10, "WIN", 3, 0, 7,
                ledger.state().head(), List.of(new WorldSnapshot.Player("P1", 0, 0, 100, false, true, 1, 0, 10)),
                List.of(), List.of(), List.of()); // 원장 결과에 맞는 상태
        session.receive(snapshot.message());
        reject(() -> session.receive(snapshot.message().replace(",1,0,10", ",1,0,20")), "forged snapshot score");
        reject(() -> session.receive(snapshot.message().replace("|10|WIN", "|9|WIN")), "stale snapshot");
        check(lines.size() == 8, "one boundary and seven ordered events");
        pass("hash chain: replay, duplicate, conflict, tamper, gap, suffix checkpoint, reset, score consistency");
    }

    private static void collisionAndLimits() { // 고속 충돌·빗나감·프레임 최대치 검사
        check(GameWorld.collisionTime(0, 10, 100, 10, 50, 10, 5) == 0.45, "swept collision");
        check(GameWorld.collisionTime(0, 10, 100, 10, 50, 30, 5) == -1, "miss");
        check(GameWorld.collisionTime(50, 10, 50, 10, 50, 10, 5) == 0, "starts inside");
        List<WorldSnapshot.Player> players = new ArrayList<>(); // 최대 인원과 긴 ID
        List<WorldSnapshot.Monster> monsters = new ArrayList<>(); // 최대 몬스터
        List<WorldSnapshot.Bullet> bullets = new ArrayList<>(); // 최대 총알
        List<WorldSnapshot.Item> items = new ArrayList<>(); // 최대 아이템
        for (int i = 0; i < 16; i++) { players.add(new WorldSnapshot.Player("P12345678901234567" + (10 + i), 692, 392, 100, true, true, 36, 18, 450)); }
        for (int i = 1; i <= 12; i++) { monsters.add(new WorldSnapshot.Monster("M" + i, 720, 420, 40)); }
        for (int i = 1; i <= 32; i++) { bullets.add(new WorldSnapshot.Bullet("B9999" + i, 720, 420, players.getFirst().id())); }
        for (int i = 1; i <= 18; i++) { items.add(new WorldSnapshot.Item("I" + i, 720, 420)); }
        WorldSnapshot maximum = new WorldSnapshot("a".repeat(32), 999999999, "RUNNING", 3, 3600, 128,
                "b".repeat(64), players, monsters, bullets, items); // 보수적인 최대 상태
        check(WorldSnapshot.parse(maximum.message()).equals(maximum), "maximum frame round trip below 4096 bytes");
        reject(() -> WorldSnapshot.parse(maximum.message().replace("|RUNNING|", "|BROKEN|")), "unknown phase");
        reject(() -> WorldSnapshot.parse(maximum.message().replace(",692,", ",999,")), "out-of-bounds snapshot");
        pass("swept projectile collision and bounded maximum snapshot parsing");
    }

    private static void modelRounds() { // 실제 전투 규칙으로 승리·패배·재시작·관전 검증
        GameWorld world = new GameWorld(ignored -> { }); // 시간 대기 없이 실제 규칙을 진행할 모델
        world.join(new PlayerState("P1", 80, 80));
        world.ready("P1", true);
        check(!world.running(), "one player cannot start");
        world.join(new PlayerState("P2", 150, 80));
        world.ready("P2", true);
        check(world.running() && world.snapshot().monsters().size() == 4, "two ready players start wave one");
        world.join(new PlayerState("P3", 220, 80));
        check(!world.canMove("P3") && "NOT_PLAYING".equals(world.attack("P3", 0, 0)), "late join spectator");
        check("BAD_AIM".equals(world.attack("P1", 300, 100)), "old coordinate aim rejected");
        check(world.attack("P1", -1, 0) == null && "COOLDOWN".equals(world.attack("P1", -1, 0)), "server shot cooldown");
        world.leave("P3");
        boolean pickup = false; // 회복 아이템 효과를 한 번 확인했는지 여부
        for (int t = 0; t < 2000 && world.running(); t++) {
            WorldSnapshot snapshot = world.snapshot(); // 이번 틱의 실제 상태
            for (WorldSnapshot.Player p : snapshot.players()) { fire(world, p, snapshot); }
            if (!pickup && !snapshot.items().isEmpty()) {
                WorldSnapshot.Item item = snapshot.items().getFirst(); // 두 참가자가 경쟁할 아이템
                world.position(new PlayerState("P1", Math.clamp(item.x() - 14, 0, 692), Math.clamp(item.y() - 14, 0, 392)));
                int before = world.ledger().state().size(); // 승인 전 순번
                check(world.pickup("P1", item.id()) == null, "valid pickup");
                check("ITEM_GONE".equals(world.pickup("P2", item.id())), "duplicate pickup rejected");
                check(world.ledger().state().size() == before + 1, "one sequence only for approved pickup");
                pickup = true;
            }
            world.update();
        }
        check(world.snapshot().phase().equals("WIN"), "bots clear all three waves: " + world.snapshot().phase());
        check(pickup && world.ledger().state().scores().values().stream().mapToInt(LedgerReplica.Score::kills).sum() == 18,
                "all 18 monsters killed and pickup recorded");
        GameSession replay = new GameSession(); // 늦게 접속한 클라이언트의 재현
        world.ledger().replay(replay::receive); replay.receive(world.snapshot().message());
        check(replay.ledger().scores().equals(world.ledger().state().scores()), "full replica matches server results");
        String previous = world.snapshot().epoch(); // 종료한 라운드 식별자
        world.ready("P1", true); world.ready("P2", true);
        check(world.running() && !world.snapshot().epoch().equals(previous), "restart with distinct round ledger");
        for (int t = 0; t < 1000 && world.running(); t++) { world.update(); }
        check(world.snapshot().phase().equals("LOSE") && !world.canMove("missing"), "no attacks causes team defeat");
        world.ready("P1", true); world.ready("P2", true);
        world.leave("P1"); world.leave("P2");
        check(world.snapshot().phase().equals("LOSE") && world.snapshot().players().isEmpty(), "all disconnect ends round");
        pass("real model: ready gate, cooldown, spectator, item once, 3-wave win, replay, restart, death and disconnect loss");
    }

    private static void fire(GameWorld world, WorldSnapshot.Player p, WorldSnapshot state) { // 실제 규칙을 사용하는 자동 조준 시험 입력
        if (!p.active() || p.hp() == 0) { return; }
        WorldSnapshot.Monster nearest = nearest(state, p); // 가장 가까운 실제 몬스터
        if (nearest != null) {
            int[] direction = direction(p, nearest);
            world.attack(p.id(), direction[0], direction[1]);
        }
    }

    private static int[] direction(WorldSnapshot.Player p, WorldSnapshot.Monster target) { // 시험 봇도 네 방향만 사용
        int dx = target.x() - p.x() - 14, dy = target.y() - p.y() - 14;
        return Math.abs(dx) >= Math.abs(dy) ? new int[] {dx < 0 ? -1 : 1, 0} : new int[] {0, dy < 0 ? -1 : 1};
    }

    private static void directionalShots() {
        for (int[] direction : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            GameWorld world = new GameWorld(ignored -> { });
            world.join(new PlayerState("P1", 0, 0)); world.join(new PlayerState("P2", 0, 0));
            world.ready("P1", true); world.ready("P2", true);
            for (int[] invalid : new int[][] {{0, 0}, {1, 1}, {2, 0}, {Integer.MIN_VALUE, 0}}) {
                check("BAD_AIM".equals(world.attack("P1", invalid[0], invalid[1])), "only cardinal directions accepted");
            }
            check(world.attack("P1", direction[0], direction[1]) == null, "cardinal shot accepted");
            var start = world.snapshot().bullets().getFirst();
            world.position(new PlayerState("P1", 500, 300)); // 발사 후 플레이어가 움직여도 탄도는 변하지 않는다.
            for (int tick = 1; tick <= 3; tick++) {
                world.update();
                var bullet = world.snapshot().bullets().getFirst();
                check(bullet.x() == start.x() + direction[0] * GameRules.BULLET_SPEED * tick
                        && bullet.y() == start.y() + direction[1] * GameRules.BULLET_SPEED * tick,
                        "straight trajectory while monsters and shooter move");
            }
        }
        System.out.println("[PASS] four straight shot directions, no homing, invalid/old coordinate aim rejected");
    }

    private static WorldSnapshot.Monster nearest(WorldSnapshot state, WorldSnapshot.Player p) { // 입력용 최근접 목표 선택
        return state.monsters().stream().min(java.util.Comparator.comparingDouble(
                m -> Math.hypot(m.x() - p.x() - 14, m.y() - p.y() - 14))).orElse(null);
    }

    private static void networkRound() throws Exception { // 실제 소켓에서 경쟁 승인·순서·중도 접속·승리·재시작 시험
        try (Fixture fixture = new Fixture(); Peer a = fixture.peer(); Peer b = fixture.peer()) {
            a.send("PLAY|" + b.id + "|1");
            await(() -> a.errors.contains("ERROR|PLAYER_MISMATCH"), 3000, "spoofed ready rejected");
            a.send("INPUT|" + a.id + "|2|0");
            await(() -> a.errors.contains("ERROR|BAD_ARGUMENT"), 3000, "invalid direction rejected");
            a.send("INPUT|" + a.id + "|1|0");
            Thread.sleep(500);
            int stopped = a.self().x(); // 만료된 방향 입력의 마지막 위치
            Thread.sleep(300);
            check(a.self().x() == stopped, "direction expires without keepalive");
            a.send("PLAY|" + a.id + "|1"); b.send("PLAY|" + b.id + "|1");
            await(() -> a.running() && b.running(), 4000, "network round started");
            long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos(); // 실제 전투 완료 기한
            boolean raced = false; // 아이템 경쟁 시험 완료 여부
            boolean joined = false; // 중도 접속 시험 완료 여부
            while (a.running() && System.nanoTime() < deadline) {
                a.fire(); b.fire();
                if (!raced && !a.world.items().isEmpty()) {
                    WorldSnapshot.Item item = a.world.items().getFirst(); // 같은 아이템을 두 명이 요청
                    int x = Math.clamp(item.x() - 14, 0, 692); // 접근할 가로 위치
                    int y = Math.clamp(item.y() - 14, 0, 392); // 접근할 세로 위치
                    a.send("MOVE|" + a.id + "|" + x + "|" + y); b.send("MOVE|" + b.id + "|" + x + "|" + y);
                    long approach = System.nanoTime() + Duration.ofSeconds(3).toNanos(); // 이동 완료 대기 기한
                    while (System.nanoTime() < approach && (distance(a.self(), item) > 35 || distance(b.self(), item) > 35)) {
                        a.fire(); b.fire(); Thread.sleep(50);
                    }
                    check(distance(a.self(), item) <= 35 && distance(b.self(), item) <= 35, "both reach item");
                    CountDownLatch start = new CountDownLatch(1); // 두 송신 요청 동시 해제
                    Thread first = Thread.ofVirtual().start(() -> pickupAfter(start, a, item.id())); // 첫 요청
                    Thread second = Thread.ofVirtual().start(() -> pickupAfter(start, b, item.id())); // 두 번째 요청
                    start.countDown(); first.join(); second.join();
                    await(() -> a.events.stream().filter(e -> e.type().equals("PICKUP") && e.payload().endsWith("," + item.id())).count() == 1
                            && (a.errors.contains("ERROR|ITEM_GONE") || b.errors.contains("ERROR|ITEM_GONE")), 4000, "one pickup wins race");
                    raced = true;
                }
                if (raced && !joined) {
                    String old; // 재접속과 비교할 ID
                    try (Peer spectator = fixture.peer()) {
                        check(!spectator.self().active(), "late peer spectates");
                        spectator.send("ATTACK|" + spectator.id + "|0|0");
                        await(() -> spectator.errors.contains("ERROR|NOT_PLAYING"), 3000, "spectator cannot attack");
                        check(spectator.world.sequence() >= 3, "late peer replays existing ledger");
                        old = spectator.id;
                    }
                    try (Peer reconnect = fixture.peer()) { check(!old.equals(reconnect.id) && !reconnect.self().active(), "reconnect gets new spectator ID"); }
                    joined = true;
                }
                Thread.sleep(50);
            }
            await(() -> a.world.phase().equals("WIN") && b.world.phase().equals("WIN"), 3000, "network 3-wave victory");
            check(raced && joined && a.events.equals(b.events), "identical complete event order on both clients");
            check(a.world.hash().equals(b.world.hash()), "identical final ledger head");
            check(a.events.size() < GameRules.MAX_EVENTS, "bounded replay fits writer queue");
            String oldEpoch = a.world.epoch(); // 재시작 전 라운드
            a.send("PLAY|" + a.id + "|1"); b.send("PLAY|" + b.id + "|1");
            await(() -> a.running() && b.running() && !a.world.epoch().equals(oldEpoch), 4000, "network restart");
            check(a.world.players().stream().allMatch(p -> p.hp() == 100 && p.score() == 0), "new match resets health and score");
            fixture.checkHealthy();
        }
        pass("TLS two players: input expiry, identity checks, atomic pickup race, late join/reconnect, win, equal ledgers, restart");
    }

    private static void pickupAfter(CountDownLatch start, Peer peer, String item) { // 같은 시점에 획득 요청 송신
        try { start.await(); peer.send("PICKUP|" + peer.id + "|" + item); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static double distance(WorldSnapshot.Player player, WorldSnapshot.Item item) { // 아이템까지의 중심 거리
        return Math.hypot(player.x() + 14 - item.x(), player.y() + 14 - item.y());
    }

    private static void fireKeys(GameClientPanel panel) {
        WorldSnapshot state = panel.worldSnapshot();
        var self = state.players().stream().filter(p -> p.id().equals(panel.localPlayerId())).findFirst().orElseThrow();
        var target = nearest(state, self);
        if (target == null) { return; }
        int[] direction = direction(self, target);
        String key = direction[0] == 1 ? "RIGHT" : direction[0] == -1 ? "LEFT" : direction[1] == 1 ? "DOWN" : "UP";
        var event = new java.awt.event.ActionEvent(panel, 0, "test");
        panel.getActionMap().get("hold-" + key).actionPerformed(event);
        panel.getActionMap().get("release-" + key).actionPerformed(event);
    }

    private static void guiRound(Path artifacts) throws Exception { // 실제 Swing 접속·준비·발사·퇴장·화면 출력 시험
        try (Fixture fixture = new Fixture()) {
            GameClientPanel a = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.fingerprint())); // 첫 화면
            GameClientPanel b = edt(() -> new GameClientPanel("127.0.0.1", fixture.server.port(), fixture.server.fingerprint())); // 두 번째 화면
            try {
                edt(() -> { button(a, "connect").doClick(); button(b, "connect").doClick(); return null; });
                awaitEdt(() -> a.isReady() && b.isReady(), 8000, "GUI connected");
                edt(() -> { button(a, "readyGame").doClick(); button(b, "readyGame").doClick(); return null; });
                awaitEdt(() -> a.worldSnapshot().phase().equals("RUNNING") && b.worldSnapshot().phase().equals("RUNNING"), 4000, "GUI ready starts game");
                long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos(); // 첫 처치 표시 기한
                while (System.nanoTime() < deadline && edt(() -> a.worldSnapshot().players().stream().mapToInt(WorldSnapshot.Player::kills).sum() < 2)) {
                    edt(() -> { fireKeys(a); fireKeys(b); return null; });
                    Thread.sleep(400);
                }
                check(edt(() -> a.worldSnapshot().players().stream().mapToInt(WorldSnapshot.Player::kills).sum() >= 2), "GUI attacks kill monsters");
                render(a, artifacts.resolve("prototype-client-a.png")); render(b, artifacts.resolve("prototype-client-b.png"));
                edt(() -> { a.disconnect(); return null; });
                awaitEdt(() -> b.worldSnapshot().players().size() == 1, 4000, "surviving GUI sees departure");
                fixture.checkHealthy();
            } finally { edt(() -> { a.disconnect(); b.disconnect(); return null; }); }
        }
        pass("two Swing panels: connect, ready, attack, shared kills, readable render, disconnect");
    }

    private static void render(GameClientPanel panel, Path output) throws Exception { // 실제 컴포넌트 배치와 그리기 결과 저장
        BufferedImage image = edt(() -> {
            panel.setSize(panel.getPreferredSize()); layout(panel);
            check(button(panel, "readyGame").getHeight() >= 20, "ready button remains usable");
            check(button(panel, "pickup").getHeight() >= 20, "pickup button remains usable");
            BufferedImage result = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB); // 렌더 대상
            Graphics2D graphics = result.createGraphics(); // 화면 그리기 컨텍스트
            try { panel.printAll(graphics); } finally { graphics.dispose(); }
            return result;
        });
        ImageIO.write(image, "png", output.toFile());
    }

    private static void layout(Container container) { // 자식까지 실제 레이아웃 계산
        container.doLayout();
        for (Component component : container.getComponents()) { if (component instanceof Container child) { layout(child); } }
    }

    private static JButton button(Container container, String name) { // 테스트용 이름으로 버튼 탐색
        for (Component component : container.getComponents()) {
            if (component instanceof JButton button && name.equals(button.getName())) { return button; }
            if (component instanceof Container child) {
                JButton found = button(child, name); // 하위 영역에서 찾은 버튼
                if (found != null) { return found; }
            }
        }
        return null;
    }

    private static <T> T edt(Callable<T> action) throws Exception { // Swing 검증을 EDT에서 실행
        AtomicReference<T> result = new AtomicReference<>(); // 반환할 결과
        AtomicReference<Throwable> failure = new AtomicReference<>(); // EDT 오류 전달
        SwingUtilities.invokeAndWait(() -> {
            try { result.set(action.call()); } catch (Throwable e) { failure.set(e); }
        });
        if (failure.get() != null) { throw new AssertionError("EDT failure", failure.get()); }
        return result.get();
    }

    private static void awaitEdt(Callable<Boolean> condition, int timeout, String label) throws Exception { // 제한 시간 동안 UI 상태 대기
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout); // 검증 마감 시각
        while (System.nanoTime() < deadline) { if (edt(condition)) { return; } Thread.sleep(30); }
        throw new AssertionError(label);
    }

    private static void await(BooleanSupplier condition, int timeout, String label) throws Exception { // 비동기 네트워크 상태의 제한된 대기
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout); // 검증 마감 시각
        while (System.nanoTime() < deadline) { if (condition.getAsBoolean()) { return; } Thread.sleep(20); }
        throw new AssertionError(label);
    }

    private static void reject(Runnable action, String label) { // 잘못된 데이터가 조용히 적용되지 않는지 검사
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("accepted invalid input: " + label);
    }

    private static void check(boolean value, String label) { if (!value) { throw new AssertionError(label); } } // 검증 실패 중단
    private static void pass(String label) { passed++; System.out.println("[PASS] " + label); } // 검증 묶음 결과 출력

    private static final class Fixture implements AutoCloseable { // 시험 전용 loopback 서버와 종료 책임
        private final GameServer server; // 실제 서버
        private final Thread thread; // 수신 대기 Thread
        private final AtomicReference<Throwable> failure = new AtomicReference<>(); // 서버 오류
        private Fixture() throws Exception { // 임시 포트에 서버 실행
            server = new GameServer("127.0.0.1", 0, 8);
            thread = new Thread(() -> { try { server.serve(); } catch (Throwable e) { failure.set(e); } }, "PrototypeServer");
            thread.start();
        }
        private Peer peer() throws Exception { return new Peer(server); } // 새 실제 클라이언트 연결
        private void checkHealthy() { check(failure.get() == null, "server thread healthy: " + failure.get()); } // 서버 생존 검사
        @Override
        public void close() { // 시험에서 생성한 서버만 종료
            server.close();
            try { thread.join(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    private static final class Peer implements AutoCloseable { // GUI와 같은 GameClient를 쓰는 자동 입력 참가자
        private final GameClient client; // 인증과 원장 검증을 수행하는 실제 클라이언트
        private final List<LedgerEntry> events = new CopyOnWriteArrayList<>(); // 검증을 통과한 기록
        private final List<String> errors = new CopyOnWriteArrayList<>(); // 서버가 거절한 요청
        private volatile WorldSnapshot world; // 마지막으로 전달된 상태
        private volatile String id; // 서버 배정 ID
        private volatile boolean ready; // 초기 동기화 완료
        private long lastShot; // 자동 입력 발사 간격
        private Peer(GameServer server) throws Exception { // 비동기 콜백을 설치한 뒤 TLS 접속
            client = new GameClient("127.0.0.1", server.port(), server.fingerprint(), this::receive,
                    reason -> { ready = false; });
            client.connect();
            await(() -> ready && world != null, 8000, "peer initial sync");
        }
        private void receive(String message) { // 시험에 필요한 승인된 메시지 수집
            if (message.startsWith("WELCOME|")) { id = message.split("\\|", -1)[2]; }
            if (message.startsWith("WORLD|")) { world = WorldSnapshot.parse(message); }
            if (message.startsWith("LEDGER|")) { events.clear(); }
            if (message.startsWith("EVENT|")) { events.add(LedgerEntry.parse(message)); }
            if (message.startsWith("ERROR|")) { errors.add(message); }
            if (message.equals("READY")) { ready = true; }
        }
        private WorldSnapshot.Player self() { return world.players().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow(); } // 내 확정 상태
        private boolean running() { return ready && world != null && world.phase().equals("RUNNING"); } // 진행 여부
        private void send(String message) { check(client.send(message), "send queue accepts request"); } // 실제 송신 큐 사용
        private void fire() { // 서버 틱보다 보수적인 속도로 최근접 적에 발사
            if (!running() || self().hp() == 0 || System.nanoTime() - lastShot < 400_000_000L) { return; }
            WorldSnapshot.Monster target = nearest(world, self()); // 현재 목표
            if (target != null) {
                int[] direction = direction(self(), target);
                send("ATTACK|" + id + "|" + direction[0] + "|" + direction[1]); lastShot = System.nanoTime();
            }
        }
        @Override
        public void close() { client.close(); } // 시험 연결 정리
    }
}
