/** 클라이언트에서 현재 방의 원장과 스냅샷 체크포인트를 확인한다. */
final class RoomMatchReplica {
    private final String roomId;
    private MatchLedger ledger;
    private VerifiedSnapshot latest;

    RoomMatchReplica(String roomId) { this.roomId = ContractIds.room(roomId); }

    boolean accept(MatchLedger.Entry entry) {
        MatchLedger.Key key = entry.key();
        require(roomId.equals(key.room()));
        if (ledger == null || !ledger.key().equals(key)) {
            require((ledger == null || (latest != null && latest.game().phase().terminal()
                    && !key.match().equals(ledger.key().match())))
                    && entry.sequence() == 1 && entry.event() instanceof GameDomainEvent.MatchStarted);
            MatchLedger candidate = new MatchLedger(key);
            candidate.accept(entry);
            ledger = candidate;
            latest = null;
            return true;
        }
        return ledger.accept(entry);
    }

    boolean accept(VerifiedSnapshot snapshot) {
        require(ledger != null && ledger.key().equals(new MatchLedger.Key(
                snapshot.roomId(), snapshot.matchId(), snapshot.rulesVersion())));
        if (latest != null && snapshot.game().tick() < latest.game().tick()) { return false; }
        ledger.verify(snapshot);
        latest = snapshot;
        return true;
    }

    private static void require(boolean valid) {
        if (!valid) { throw new IllegalArgumentException("Unexpected match or checkpoint"); }
    }
}
