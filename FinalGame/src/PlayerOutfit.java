import java.util.Objects;

/** 서버와 클라이언트가 공유하는 캐릭터 착용 상태. */
public record PlayerOutfit(boolean crown, Hoodie hoodie) {
    static final PlayerOutfit DEFAULT = new PlayerOutfit(false, Hoodie.BASIC);

    public enum Hoodie {
        BASIC("기본색"), MINT("민트색"), YELLOW("노란색");

        final String label;
        Hoodie(String label) { this.label = label; }
    }

    public PlayerOutfit { Objects.requireNonNull(hoodie); }

    PlayerOutfit(boolean crown, boolean mint) { this(crown, mint ? Hoodie.MINT : Hoodie.BASIC); }
    boolean mintHoodie() { return hoodie == Hoodie.MINT; }
}
