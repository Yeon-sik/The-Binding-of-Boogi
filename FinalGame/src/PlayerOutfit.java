import java.util.Objects;

/** 서버와 클라이언트가 공유하는 캐릭터 착용 상태. */
public record PlayerOutfit(boolean crown, Body body) {
    static final PlayerOutfit DEFAULT = new PlayerOutfit(false, Hoodie.BASIC);

    public enum Hoodie {
        BASIC("기본색"), MINT("민트색"), YELLOW("노란색");

        final String label;
        Hoodie(String label) { this.label = label; }
    }

    public record Body(Hoodie hoodie, boolean greenShell) {
        public Body { Objects.requireNonNull(hoodie); }
    }

    public PlayerOutfit { Objects.requireNonNull(body); }

    PlayerOutfit(boolean crown, Hoodie hoodie) { this(crown, hoodie, false); }
    PlayerOutfit(boolean crown, Hoodie hoodie, boolean greenShell) { this(crown, new Body(hoodie, greenShell)); }
    Hoodie hoodie() { return body.hoodie(); }
    boolean greenShell() { return body.greenShell(); }

    PlayerOutfit(boolean crown, boolean mint) { this(crown, mint ? Hoodie.MINT : Hoodie.BASIC); }
    boolean mintHoodie() { return hoodie() == Hoodie.MINT; }
}
