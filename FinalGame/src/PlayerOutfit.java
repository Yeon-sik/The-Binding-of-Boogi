import java.util.Objects;

/** 서버와 클라이언트가 공유하는 캐릭터 착용 상태. */
public record PlayerOutfit(boolean crown, Body body, Rewards rewards, Mark mark) {
    static final PlayerOutfit DEFAULT = new PlayerOutfit(false, Hoodie.BASIC);

    public enum Mark {
        NONE("없음", 0), LEAF("새싹", 25), MOON("초승달", 50), SUN("태양", 100);
        final String label;
        final int percent;
        Mark(String label, int percent) { this.label = label; this.percent = percent; }
    }

    public enum Hoodie {
        BASIC("기본색"), MINT("민트색"), YELLOW("노란색");

        final String label;
        Hoodie(String label) { this.label = label; }
    }

    public enum Shell {
        BASIC("기본 등딱지"), GREEN("초록 등딱지"), BLACK("검정 등딱지");

        final String label;
        Shell(String label) { this.label = label; }
    }

    public record Body(Hoodie hoodie, Shell shell) {
        public Body {
            Objects.requireNonNull(hoodie);
            Objects.requireNonNull(shell);
        }

        public Body(Hoodie hoodie, boolean greenShell) { this(hoodie, greenShell ? Shell.GREEN : Shell.BASIC); }
    }

    public record Rewards(boolean goldenPaper, boolean violetAura, boolean starSteps) {
        static final Rewards NONE = new Rewards(false, false, false);
    }

    public PlayerOutfit {
        Objects.requireNonNull(body);
        Objects.requireNonNull(rewards);
        Objects.requireNonNull(mark);
    }

    PlayerOutfit(boolean crown, Body body, Rewards rewards) { this(crown, body, rewards, Mark.NONE); }
    PlayerOutfit withMark(Mark value) { return mark == value ? this : new PlayerOutfit(crown, body, rewards, value); }
    PlayerOutfit(boolean crown, Body body) { this(crown, body, Rewards.NONE); }
    PlayerOutfit(boolean crown, Hoodie hoodie) { this(crown, hoodie, false); }
    PlayerOutfit(boolean crown, Hoodie hoodie, boolean greenShell) { this(crown, new Body(hoodie, greenShell)); }
    Hoodie hoodie() { return body.hoodie(); }
    boolean greenShell() { return body.shell() == Shell.GREEN; }

    PlayerOutfit(boolean crown, boolean mint) { this(crown, mint ? Hoodie.MINT : Hoodie.BASIC); }
    boolean mintHoodie() { return hoodie() == Hoodie.MINT; }
}
