package networkgame.game.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import networkgame.protocol.GameProtocol;

// v5 웨이브 전투에서 서버가 직접 관리하는 참가자, 몬스터, 투사체, 회복 아이템의 상태를 가진다.
public final class GameWorld { // GameServer 잠금 안에서만 변경하는 협동 전투 모델
    private static final class Fighter { // 서버가 소유하는 참가자 전투 상태
        private PlayerState position; // 좌상단 기준 확정 좌표
        private int hp = GameRules.PLAYER_HP; // 남은 체력
        private boolean ready; // 다음 라운드 준비 여부
        private boolean active; // 현재 라운드 참가 여부
        private long nextShot; // 다음 발사 허용 틱
        private long nextHurt; // 다음 피해 허용 틱
        private Fighter(PlayerState position) { this.position = position; } // 최초 위치 보관
    }

    private static final class Enemy { // 서버에서 추적·충돌하는 몬스터
        private final String id; // 라운드 안에서 유일한 ID
        private double x; // 중심 가로 좌표
        private double y; // 중심 세로 좌표
        private int hp = GameRules.MONSTER_HP; // 남은 체력
        private Enemy(String id, double x, double y) { this.id = id; this.x = x; this.y = y; } // 생성 위치 보관
    }

    private static final class Shot { // 서버에서 이동시키는 총알
        private final String id; // 라운드 안에서 유일한 ID
        private final String owner; // 발사자 ID
        private double x; // 중심 가로 좌표
        private double y; // 중심 세로 좌표
        private final double dx; // 틱당 가로 속도
        private final double dy; // 틱당 세로 속도
        private Shot(String id, String owner, double x, double y, double dx, double dy) { // 확정된 발사 정보 보관
            this.id = id; this.owner = owner; this.x = x; this.y = y; this.dx = dx; this.dy = dy;
        }
    }

    private final Map<String, Fighter> fighters = new LinkedHashMap<>(); // 접속자별 전투 상태
    private final Map<String, Enemy> enemies = new LinkedHashMap<>(); // 살아 있는 몬스터
    private final Map<String, Shot> shots = new LinkedHashMap<>(); // 비행 중인 총알
    private final Map<String, WorldSnapshot.Item> items = new LinkedHashMap<>(); // 아직 획득하지 않은 아이템
    private final EventLedger ledger; // 승인된 라운드 결과의 순서와 해시
    private long tick; // 서버 실행 이후 진행 틱
    private long roundStart; // 현재 라운드 시작 틱
    private long nextWave; // 다음 웨이브 생성 예정 틱
    private int enemyCounter; // 라운드 몬스터 ID 발급기
    private int shotCounter; // 라운드 총알 ID 발급기
    private int itemCounter; // 라운드 아이템 ID 발급기
    private int killCount; // 아이템 드롭 주기를 결정할 처치 수
    private int teamSize; // 라운드 시작 인원에 고정된 난이도

    public GameWorld(Consumer<String> publish) { ledger = new EventLedger(publish); } // 순서가 보장된 배포 경로 연결

    public void join(PlayerState position) { // 진행 중 접속자는 다음 라운드까지 관전
        if (fighters.size() >= GameProtocol.MAX_CLIENTS || fighters.containsKey(position.playerId())) {
            throw new IllegalArgumentException("잘못된 참가자 등록");
        }
        fighters.put(position.playerId(), new Fighter(position));
    }

    public void leave(String id) { // 퇴장한 참가자의 입력·공격 제거와 패배 판정
        Fighter fighter = fighters.remove(id); // 제거된 참가자
        shots.values().removeIf(shot -> shot.owner.equals(id));
        if (fighter != null && running() && fighter.active && fighter.hp > 0) {
            ledger.append("DOWN", id + ",LEFT");
            checkTeam();
        }
        maybeStart();
    }

    public boolean canMove(String id) { // 살아 있는 참가자와 로비 참가자만 이동 허용
        Fighter fighter = fighters.get(id); // 요청자 상태
        return fighter != null && (!running() || (fighter.active && fighter.hp > 0));
    }

    public void position(PlayerState state) { fighters.get(state.playerId()).position = state; } // GameLoop가 확정한 이동 반영
    public PlayerState position(String id) { return fighters.get(id).position; } // 현재 확정 좌표 조회
    public long tickNumber() { return tick; } // 입력 유효 기한에 사용할 틱 조회
    public boolean running() { return ledger.state().result().equals("RUNNING"); } // 진행 중 여부
    public EventLedger ledger() { return ledger; } // 신규 접속자의 초기 복제 원장

    public String ready(String id, boolean value) { // 준비 상태를 바꾸고 두 명 이상 전원 준비 시 시작
        if (running()) { return "ROUND_RUNNING"; }
        fighters.get(id).ready = value;
        maybeStart();
        return null;
    }

    private void maybeStart() { // 네트워크 접속 변화에도 동일한 시작 조건 적용
        if (running() || fighters.size() < 2 || fighters.values().stream().anyMatch(f -> !f.ready)) { return; }
        enemies.clear(); shots.clear(); items.clear();
        enemyCounter = 0; shotCounter = 0; itemCounter = 0; killCount = 0;
        teamSize = fighters.size();
        roundStart = tick;
        nextWave = 0;
        int slot = 0; // 시작 위치 배치 순서
        for (Map.Entry<String, Fighter> entry : fighters.entrySet()) {
            Fighter f = entry.getValue(); // 초기화할 참가자
            f.hp = GameRules.PLAYER_HP; f.active = true; f.ready = false;
            f.nextShot = tick; f.nextHurt = tick + GameRules.HURT_COOLDOWN;
            f.position = new PlayerState(entry.getKey(), 280 + (slot % 4) * 40, 140 + (slot / 4) * 40);
            slot++;
        }
        ledger.startRound();
        ledger.append("START", String.join(",", fighters.keySet()));
        spawnWave();
    }

    public String attack(String id, int dx, int dy) { // 상하좌우 중 한 방향으로 직선 발사
        Fighter f = fighters.get(id); // 요청한 참가자
        if (!running() || f == null || !f.active || f.hp <= 0) { return "NOT_PLAYING"; }
        if (!((dx == -1 || dx == 1) && dy == 0 || dx == 0 && (dy == -1 || dy == 1))) {
            return "BAD_AIM";
        }
        if (tick < f.nextShot) { return "COOLDOWN"; }
        if (shots.size() >= GameRules.MAX_BULLETS) { return "BULLET_LIMIT"; }
        double x = f.position.x() + GameProtocol.PLAYER_SIZE / 2.0; // 총구의 가로 좌표
        double y = f.position.y() + GameProtocol.PLAYER_SIZE / 2.0; // 총구의 세로 좌표
        String shotId = "B" + ++shotCounter; // 새 총알 ID
        shots.put(shotId, new Shot(shotId, id, x, y, dx * GameRules.BULLET_SPEED, dy * GameRules.BULLET_SPEED));
        f.nextShot = tick + GameRules.SHOT_COOLDOWN;
        return null;
    }

    public String pickup(String id, String itemId) { // 존재·거리 확인부터 제거·효과·기록까지 하나의 서버 잠금에서 처리
        Fighter f = fighters.get(id); // 획득을 요청한 참가자
        if (!running() || f == null || !f.active || f.hp <= 0) { return "NOT_PLAYING"; }
        WorldSnapshot.Item item = items.get(itemId); // 아직 남아 있는 아이템
        if (item == null) { return "ITEM_GONE"; }
        if (Math.hypot(f.position.x() + 14 - item.x(), f.position.y() + 14 - item.y()) > GameRules.PICKUP_DISTANCE) {
            return "TOO_FAR";
        }
        items.remove(itemId);
        f.hp = Math.min(GameRules.PLAYER_HP, f.hp + GameRules.HEAL);
        ledger.append("PICKUP", id + "," + itemId);
        return null;
    }

    // 대기 중에도 틱을 늘리고, 전투 중에는 제한 시간 만료를 다른 갱신보다 먼저 확인한다.
    public void update() { // 고정 틱 경로에서 투사체·추적·피해·웨이브·종료 순으로 진행
        tick++;
        if (!running()) { return; }
        if (tick - roundStart >= GameRules.ROUND_TICKS) { finish("LOSE", "TIMEOUT"); return; }
        updateShots();
        updateEnemies();
        checkTeam();
        if (!running()) { return; }
        if (enemies.isEmpty()) {
            if (ledger.state().wave() == GameRules.WAVES) { finish("WIN", "CLEARED"); }
            else if (nextWave == 0) { nextWave = tick + GameRules.WAVE_PAUSE; }
            else if (tick >= nextWave) { spawnWave(); }
        }
    }

    private void spawnWave() { // 난이도와 생성 위치를 서버가 고정하여 새 웨이브 시작
        int wave = ledger.state().wave() + 1; // 생성할 웨이브 번호
        int count = Math.min(GameRules.MAX_MONSTERS, 2 + wave * 2 + teamSize - 2); // 시작 인원 기준 몬스터 수
        nextWave = 0;
        ledger.append("WAVE", Integer.toString(wave));
        for (int index = 0; index < count; index++) {
            double angle = 2 * Math.PI * index / count; // 테두리에 분산할 각도
            String id = "M" + ++enemyCounter; // 중복되지 않는 몬스터 ID
            enemies.put(id, new Enemy(id, 360 + 320 * Math.cos(angle), 210 + 175 * Math.sin(angle)));
        }
    }

    private void updateShots() { // 선분 충돌로 고속 총알의 관통 누락 방지
        var iterator = shots.values().iterator(); // 제거 가능한 투사체 순회
        while (iterator.hasNext()) {
            Shot shot = iterator.next(); // 이동할 총알
            double endX = shot.x + shot.dx; // 다음 가로 좌표
            double endY = shot.y + shot.dy; // 다음 세로 좌표
            Enemy hit = null; // 경로상 첫 충돌 대상
            double first = Double.POSITIVE_INFINITY; // 가장 이른 충돌 비율
            for (Enemy enemy : enemies.values()) {
                double time = collisionTime(shot.x, shot.y, endX, endY, enemy.x, enemy.y, 17); // 원과 선분의 최초 교차
                if (time >= 0 && time < first) { first = time; hit = enemy; }
            }
            if (hit != null) {
                hit.hp -= GameRules.SHOT_DAMAGE;
                iterator.remove();
                if (hit.hp <= 0) {
                    enemies.remove(hit.id);
                    ledger.append("KILL", shot.owner + "," + hit.id);
                    killCount++;
                    if (killCount % 2 == 0 && itemCounter < GameRules.MAX_ITEMS) {
                        String id = "I" + ++itemCounter; // 이번 처치에서 생성할 회복 아이템
                        items.put(id, new WorldSnapshot.Item(id, (int) hit.x, (int) hit.y));
                    }
                }
            } else if (endX < 0 || endX > GameProtocol.WIDTH || endY < 0 || endY > GameProtocol.HEIGHT) {
                iterator.remove();
            } else { shot.x = endX; shot.y = endY; }
        }
    }

    // 한 틱에 투사체가 이동한 선분에서 목표에 처음 닿는 비율을 구한다.
    public static double collisionTime(double x, double y, double endX, double endY, double cx, double cy, double radius) { // 선분·원 교차의 최초 비율 또는 -1
        double dx = endX - x; // 선분 가로 길이
        double dy = endY - y; // 선분 세로 길이
        double ox = x - cx; // 원 중심 기준 시작 가로 위치
        double oy = y - cy; // 원 중심 기준 시작 세로 위치
        double c = ox * ox + oy * oy - radius * radius; // 시작점이 원 안에 있는지 판정
        if (c <= 0) { return 0; }
        double a = dx * dx + dy * dy; // 선분 길이 제곱
        if (a == 0) { return -1; }
        double b = 2 * (ox * dx + oy * dy); // 이차방정식 일차항
        double discriminant = b * b - 4 * a * c; // 교차 존재 판별식
        if (discriminant < 0) { return -1; }
        double t = (-b - Math.sqrt(discriminant)) / (2 * a); // 진입 교차점 비율
        return t >= 0 && t <= 1 ? t : -1;
    }

    private void updateEnemies() { // 가장 가까운 생존 참가자를 추적하고 플레이어별 피격 간격 적용
        for (Enemy enemy : enemies.values()) {
            Fighter nearest = null; // 추적할 생존 참가자
            double distance = Double.POSITIVE_INFINITY; // 가장 가까운 거리
            for (Fighter f : fighters.values()) {
                if (!f.active || f.hp <= 0) { continue; }
                double candidate = Math.hypot(f.position.x() + 14 - enemy.x, f.position.y() + 14 - enemy.y); // 중심 사이 거리
                if (candidate < distance) { nearest = f; distance = candidate; }
            }
            if (nearest == null) { continue; }
            if (distance > 0) {
                double step = Math.min(distance, GameRules.MONSTER_SPEED + (ledger.state().wave() - 1) * 0.2); // 웨이브 추적 속도
                enemy.x += (nearest.position.x() + 14 - enemy.x) / distance * step;
                enemy.y += (nearest.position.y() + 14 - enemy.y) / distance * step;
            }
            if (Math.hypot(nearest.position.x() + 14 - enemy.x, nearest.position.y() + 14 - enemy.y) <= 28
                    && tick >= nearest.nextHurt) {
                nearest.hp = Math.max(0, nearest.hp - GameRules.CONTACT_DAMAGE);
                nearest.nextHurt = tick + GameRules.HURT_COOLDOWN;
                if (nearest.hp == 0) { ledger.append("DOWN", nearest.position.playerId() + ",HIT"); }
            }
        }
    }

    private void checkTeam() { // 전원 사망·퇴장하면 즉시 패배
        if (running() && fighters.values().stream().noneMatch(f -> f.active && f.hp > 0)) { finish("LOSE", "TEAM_DOWN"); }
    }

    private void finish(String result, String reason) { // 한 번만 결과 승인하고 다음 게임 준비 상태로 전환
        ledger.append("END", result + "," + reason);
        shots.clear();
        for (Fighter f : fighters.values()) { f.ready = false; }
    }

    public WorldSnapshot snapshot() { // 그림과 네트워크에 넘길 불변 상태 사본
        List<WorldSnapshot.Player> players = new ArrayList<>(); // 접속자별 표시 상태
        Map<String, LedgerReplica.Score> scores = ledger.state().scores(); // 원장으로 확정된 점수
        for (Map.Entry<String, Fighter> entry : fighters.entrySet()) {
            Fighter f = entry.getValue(); // 표시할 참가자
            LedgerReplica.Score score = scores.getOrDefault(entry.getKey(), new LedgerReplica.Score(0, 0, 0)); // 관전자 기본 기록
            players.add(new WorldSnapshot.Player(entry.getKey(), f.position.x(), f.position.y(), f.hp, f.ready, f.active,
                    score.kills(), score.pickups(), score.points()));
        }
        List<WorldSnapshot.Monster> monsters = enemies.values().stream()
                .map(e -> new WorldSnapshot.Monster(e.id, (int) e.x, (int) e.y, e.hp)).toList(); // 몬스터 표시 상태
        List<WorldSnapshot.Bullet> bullets = shots.values().stream()
                .map(s -> new WorldSnapshot.Bullet(s.id, (int) s.x, (int) s.y, s.owner)).toList(); // 총알 표시 상태
        int remaining = running() ? (int) Math.max(0, GameRules.ROUND_TICKS - (tick - roundStart)) : 0; // 남은 게임 틱
        return new WorldSnapshot(ledger.state().epoch(), tick, ledger.state().result(), ledger.state().wave(), remaining,
                ledger.state().size(), ledger.state().head(), players, monsters, bullets, new ArrayList<>(items.values()));
    }
}
