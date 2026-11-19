package networkgame.game.legacy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;

import networkgame.net.NetworkSecurity;
import networkgame.protocol.GameProtocol;

// 지정된 틱의 v5 월드 상태를 담아 참가자들이 서버가 확정한 같은 전투를 그리게 한다.
public record WorldSnapshot(String epoch, long tick, String phase, int wave, int remaining,
        int sequence, String hash, List<Player> players, List<Monster> monsters,
        List<Bullet> bullets, List<Item> items) { // 한 시점의 서버 확정 상태와 원장 체크포인트
    public record Player(String id, int x, int y, int hp, boolean ready, boolean active,
            int kills, int pickups, int score) { } // 접속자 위치·전투 상태·기록
    public record Monster(String id, int x, int y, int hp) { } // 중심 좌표 기준의 몬스터
    public record Bullet(String id, int x, int y, String owner) { } // 중심 좌표와 발사자
    public record Item(String id, int x, int y) { } // 중심 좌표 기준 회복 아이템

    public WorldSnapshot { // 외부에서 목록을 변경할 수 없도록 고정
        players = List.copyOf(players);
        monsters = List.copyOf(monsters);
        bullets = List.copyOf(bullets);
        items = List.copyOf(items);
    }

    public String message() { // 개체 수 제한 안에서 전체 상태를 한 줄로 직렬화
        StringJoiner p = new StringJoiner(";"); // 플레이어 묶음
        StringJoiner m = new StringJoiner(";"); // 몬스터 묶음
        StringJoiner b = new StringJoiner(";"); // 총알 묶음
        StringJoiner i = new StringJoiner(";"); // 아이템 묶음
        for (Player v : players) {
            p.add(v.id() + "," + v.x() + "," + v.y() + "," + v.hp() + "," + (v.ready() ? 1 : 0)
                    + "," + (v.active() ? 1 : 0) + "," + v.kills() + "," + v.pickups() + "," + v.score());
        }
        for (Monster v : monsters) { m.add(v.id() + "," + v.x() + "," + v.y() + "," + v.hp()); }
        for (Bullet v : bullets) { b.add(v.id() + "," + v.x() + "," + v.y() + "," + v.owner()); }
        for (Item v : items) { i.add(v.id() + "," + v.x() + "," + v.y()); }
        String message = "WORLD|" + epoch + "|" + tick + "|" + phase + "|" + wave + "|" + remaining
                + "|" + sequence + "|" + hash + "|" + p + "|" + m + "|" + b + "|" + i; // 완성된 프레임
        if (!NetworkSecurity.validFrame(message)) { throw new IllegalStateException("상태 프레임 상한 초과"); }
        return message;
    }

    // WORLD 프레임을 플레이어, 몬스터, 투사체, 아이템 등으로 나눠 월드 상태를 복원한다.
    public static WorldSnapshot parse(String message) { // 수신 개체 수·ID·좌표·수치 범위 검증
        String[] f = message.split("\\|", -1); // 전체 상태의 구역
        if (f.length != 12 || !f[0].equals("WORLD") || !NetworkSecurity.validFrame(message)
                || !LedgerEntry.validEpoch(f[1]) || !LedgerEntry.validHash(f[7])
                || !Set.of("LOBBY", "RUNNING", "WIN", "LOSE").contains(f[3])) {
            throw new IllegalArgumentException("잘못된 상태 프레임");
        }
        long tick = Long.parseLong(f[2]); // 서버 진행 틱
        if (tick < 0) { throw new IllegalArgumentException("음수 틱"); }
        List<Player> players = new ArrayList<>(); // 검증한 플레이어
        List<Monster> monsters = new ArrayList<>(); // 검증한 몬스터
        List<Bullet> bullets = new ArrayList<>(); // 검증한 총알
        List<Item> items = new ArrayList<>(); // 검증한 아이템
        for (String[] p : rows(f[8], 9, GameProtocol.MAX_CLIENTS, "P[1-9][0-9]{0,18}")) {
            players.add(new Player(p[0], number(p[1], 0, GameProtocol.WIDTH - GameProtocol.PLAYER_SIZE),
                    number(p[2], 0, GameProtocol.HEIGHT - GameProtocol.PLAYER_SIZE), number(p[3], 0, GameRules.PLAYER_HP),
                    number(p[4], 0, 1) == 1, number(p[5], 0, 1) == 1, number(p[6], 0, 36),
                    number(p[7], 0, GameRules.MAX_ITEMS), number(p[8], 0, 450)));
        }
        for (String[] p : rows(f[9], 4, GameRules.MAX_MONSTERS, "M[1-9][0-9]{0,2}")) {
            monsters.add(new Monster(p[0], number(p[1], 0, GameProtocol.WIDTH),
                    number(p[2], 0, GameProtocol.HEIGHT), number(p[3], 1, GameRules.MONSTER_HP)));
        }
        for (String[] p : rows(f[10], 4, GameRules.MAX_BULLETS, "B[1-9][0-9]{0,5}")) {
            if (!p[3].matches("P[1-9][0-9]{0,18}")) { throw new IllegalArgumentException("잘못된 발사자"); }
            bullets.add(new Bullet(p[0], number(p[1], 0, GameProtocol.WIDTH), number(p[2], 0, GameProtocol.HEIGHT), p[3]));
        }
        for (String[] p : rows(f[11], 3, GameRules.MAX_ITEMS, "I[1-9][0-9]{0,2}")) {
            items.add(new Item(p[0], number(p[1], 0, GameProtocol.WIDTH), number(p[2], 0, GameProtocol.HEIGHT)));
        }
        return new WorldSnapshot(f[1], tick, f[3], number(f[4], 0, GameRules.WAVES),
                number(f[5], 0, GameRules.ROUND_TICKS), number(f[6], 0, GameRules.MAX_EVENTS), f[7],
                players, monsters, bullets, items);
    }

    private static List<String[]> rows(String value, int width, int max, String pattern) { // 목록 개수와 중복 ID를 먼저 제한
        List<String[]> rows = new ArrayList<>(); // 필드로 나눈 행 목록
        Set<String> ids = new HashSet<>(); // 구역 내 중복 확인용 ID
        if (value.isEmpty()) { return rows; }
        String[] records = value.split(";", -1); // 개체별 행
        if (records.length > max) { throw new IllegalArgumentException("개체 수 초과"); }
        for (String record : records) {
            String[] fields = record.split(",", -1); // 개체 속성
            if (fields.length != width || !fields[0].matches(pattern) || !ids.add(fields[0])) {
                throw new IllegalArgumentException("잘못된 개체 형식");
            }
            rows.add(fields);
        }
        return rows;
    }

    private static int number(String text, int min, int max) { // 제한된 정수 필드 해석
        int value = Integer.parseInt(text); // 수신한 정수
        if (value < min || value > max) { throw new IllegalArgumentException("수치 범위 초과"); }
        return value;
    }
}
