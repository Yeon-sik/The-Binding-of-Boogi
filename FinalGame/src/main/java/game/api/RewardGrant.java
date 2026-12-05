import java.util.Map;
import java.util.TreeMap;

/** 서버 게임 모듈이 확정한 획득. grantId는 경기 안에서 같은 획득에 항상 같은 값을 쓴다. */
public record RewardGrant(String grantId, String playerId, long gold, Map<String, Long> items) {
    // 보상 ID, 수령자, 골드와 아이템 수량을 검사한다.
    public RewardGrant {
        ContractIds.token(grantId, "reward ID");
        ContractIds.player(playerId);
        if (gold < 0) { throw new IllegalArgumentException("Negative gold reward"); }
        items = Map.copyOf(items);
        items.forEach((id, amount) -> {
            ContractIds.token(id, "item ID");
            if (amount <= 0) { throw new IllegalArgumentException("Item reward must be positive"); }
        });
        if (items.size() > 64 || (gold == 0 && items.isEmpty())) {
            throw new IllegalArgumentException("Empty or oversized reward");
        }
    }

    // TOKEN 식별자에는 =, ;가 없으므로 정렬한 표현을 유일하게 복원할 수 있다.
    String encodedItems() {
        return encodeItems(items);
    }

    // 보상 아이템을 ID 순서로 정렬해 저장 문자열로 바꾼다.
    static String encodeItems(Map<String, Long> items) {
        StringBuilder encoded = new StringBuilder();
        new TreeMap<>(items).forEach((id, amount) -> encoded.append(id).append('=').append(amount).append(';'));
        return encoded.toString();
    }

    // 저장 문자열을 아이템 ID별 보상 수량으로 복원한다.
    static Map<String, Long> decodeItems(String encoded) {
        Map<String, Long> items = new TreeMap<>();
        if (encoded.isEmpty()) { return items; }
        for (String entry : encoded.split(";")) {
            String[] parts = entry.split("=", -1);
            if (parts.length != 2 || items.put(parts[0], Long.parseLong(parts[1])) != null) {
                throw new IllegalArgumentException("Invalid stored items");
            }
        }
        return items;
    }
}
