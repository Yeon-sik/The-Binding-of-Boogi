import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LedgerReplica { // 순서·해시를 검증하고 원장 대상 결과만 재현하는 복제본
    public record Score(int kills, int pickups, int points) { } // 이벤트만으로 재현되는 플레이어 기록
    private String epoch; // 현재 복제 중인 라운드 ID
    private String head; // 마지막으로 검증한 해시
    private final List<LedgerEntry> entries = new ArrayList<>(); // 같은 순번 중복과 변조 비교용 기록
    private final Map<String, Score> scores = new LinkedHashMap<>(); // 라운드 참가자별 누적 기록
    private final Set<String> kills = new HashSet<>(); // 이미 처치된 몬스터 ID
    private final Set<String> pickups = new HashSet<>(); // 이미 획득된 아이템 ID
    private final Set<String> down = new HashSet<>(); // 사망하거나 퇴장한 참가자
    private int wave; // 승인된 현재 웨이브
    private String result = "LOBBY"; // 재현된 라운드 상태

    public void begin(String value) { // 최초 복제 또는 종료된 라운드 다음의 명시적 초기화
        if (!LedgerEntry.validEpoch(value) || value.equals(epoch)
                || (!entries.isEmpty() && result.equals("RUNNING"))) {
            throw new IllegalArgumentException("진행 중 원장 초기화 또는 잘못된 라운드 ID");
        }
        epoch = value;
        head = LedgerEntry.genesis(value);
        entries.clear();
        scores.clear();
        kills.clear();
        pickups.clear();
        down.clear();
        wave = 0;
        result = "LOBBY";
    }

    public boolean accept(LedgerEntry entry) { // 검증 성공한 다음 이벤트만 한 번 적용
        if (!entry.epoch().equals(epoch) || entry.sequence() < 1 || entry.sequence() > GameRules.MAX_EVENTS) {
            throw new IllegalArgumentException("원장 라운드 또는 순번 오류");
        }
        if (entry.sequence() <= entries.size()) {
            if (!entries.get(entry.sequence() - 1).equals(entry)) {
                throw new IllegalArgumentException("같은 순번의 내용 불일치");
            }
            return false;
        }
        if (entry.sequence() != entries.size() + 1 || !entry.previousHash().equals(head)
                || !LedgerEntry.create(epoch, entry.sequence(), entry.type(), entry.payload(), head).equals(entry)) {
            throw new IllegalArgumentException("원장 누락·순서 또는 해시 불일치");
        }
        apply(entry.type(), entry.payload());
        entries.add(entry);
        head = entry.hash();
        return true;
    }

    private void apply(String type, String payload) { // 결정적인 규칙으로 점수·웨이브·결과 재현
        String[] p = payload.split(",", -1); // 이벤트의 세부 값
        switch (type) {
            case "START" -> {
                require(entries.isEmpty() && p.length >= 2 && p.length <= GameProtocol.MAX_CLIENTS);
                Set<String> roster = new HashSet<>(); // 중복 없는 참가자 검증
                for (String id : p) {
                    require(id.matches("P[1-9][0-9]{0,18}") && roster.add(id));
                }
                for (String id : p) { scores.put(id, new Score(0, 0, 0)); }
                result = "RUNNING";
            }
            case "WAVE" -> {
                require(result.equals("RUNNING") && p.length == 1 && Integer.parseInt(p[0]) == wave + 1
                        && wave < GameRules.WAVES);
                wave++;
            }
            case "KILL", "PICKUP" -> {
                require(result.equals("RUNNING") && p.length == 2 && scores.containsKey(p[0]));
                boolean kill = type.equals("KILL"); // 이벤트가 처치인지 획득인지 구분
                require(p[1].matches(kill ? "M[1-9][0-9]{0,2}" : "I[1-9][0-9]{0,2}"));
                require((kill ? kills : pickups).add(p[1]));
                Score old = scores.get(p[0]); // 승인 전 기록
                scores.put(p[0], new Score(old.kills() + (kill ? 1 : 0), old.pickups() + (kill ? 0 : 1),
                        old.points() + (kill ? 10 : 5)));
            }
            case "DOWN" -> {
                require(result.equals("RUNNING") && p.length == 2 && scores.containsKey(p[0])
                        && (p[1].equals("HIT") || p[1].equals("LEFT")) && down.add(p[0]));
            }
            case "END" -> {
                require(result.equals("RUNNING") && p.length == 2
                        && ((p[0].equals("WIN") && p[1].equals("CLEARED") && wave == GameRules.WAVES)
                        || (p[0].equals("LOSE") && (p[1].equals("TEAM_DOWN") || p[1].equals("TIMEOUT")))));
                result = p[0];
            }
            default -> throw new IllegalArgumentException("알 수 없는 원장 이벤트");
        }
    }

    public void verifyHead(String expectedEpoch, int sequence, String hash) { // 인증된 서버 체크포인트로 끝부분 누락 검사
        require(expectedEpoch.equals(epoch) && sequence == entries.size() && hash.equals(head));
    }

    public void verifyWorld(WorldSnapshot world) { // 스냅샷과 재현된 기록·진행 상태가 같은지 검사
        verifyHead(world.epoch(), world.sequence(), world.hash());
        require(world.phase().equals(result) && world.wave() == wave);
        for (WorldSnapshot.Player player : world.players()) {
            Score score = scores.getOrDefault(player.id(), new Score(0, 0, 0)); // 관전자에게는 기록이 없음
            require(score.equals(new Score(player.kills(), player.pickups(), player.score())));
        }
    }

    // 현재 원장이 속한 경기의 에포크를 반환한다.
    public String epoch() { return epoch; } // 복제 중인 라운드 ID
    // 원장의 마지막 이벤트 해시를 반환한다.
    public String head() { return head; } // 검증한 마지막 해시
    // 원장에 반영된 이벤트 수를 반환한다.
    public int size() { return entries.size(); } // 검증된 연속 이벤트 수
    // 현재 웨이브 번호를 반환한다.
    public int wave() { return wave; } // 재현한 웨이브
    // 원장에 기록된 경기 결과를 반환한다.
    public String result() { return result; } // 재현한 결과
    // 플레이어 점수의 읽기 전용 사본을 반환한다.
    public Map<String, Score> scores() { return Map.copyOf(scores); } // 수정 불가능한 점수 사본
    // 확정 이벤트 목록의 읽기 전용 사본을 반환한다.
    public List<LedgerEntry> entries() { return List.copyOf(entries); } // 초기 복제용 기록 사본

    private static void require(boolean condition) { // 무결성 조건 위반 시 수신 중단
        if (!condition) { throw new IllegalArgumentException("원장 상태 검증 실패"); }
    }
}
