import java.util.Objects;

/** 서버와 클라이언트가 공유하는 캐릭터 착용 상태. */
public record PlayerOutfit(boolean crown, Body body, Rewards rewards, Mark mark) {
    static final PlayerOutfit DEFAULT = new PlayerOutfit(false, Hoodie.BASIC);

    public enum Mark {
        NONE("없음", 0), LEAF("새싹", 25), MOON("초승달", 50), SUN("태양", 100);
        final String label;
        final int percent;
        // 표식의 표시 이름과 필요한 도감 달성률을 보관한다.
        Mark(String label, int percent) { this.label = label; this.percent = percent; }
    }

    public enum Hoodie {
        BASIC("기본색"), MINT("민트색"), YELLOW("노란색");

        final String label;
        // 후드 종류의 표시 이름을 보관한다.
        Hoodie(String label) { this.label = label; }
    }

    public enum Shell {
        BASIC("기본 등딱지"), GREEN("초록 등딱지"), BLACK("검정 등딱지");

        final String label;
        // 등껍질 종류의 표시 이름을 보관한다.
        Shell(String label) { this.label = label; }
    }

    public record Body(Hoodie hoodie, Shell shell) {
        // 몸 외형에서 후드와 등껍질 값이 지정됐는지 확인한다.
        public Body {
            Objects.requireNonNull(hoodie);
            Objects.requireNonNull(shell);
        }

        // 초록 등껍질 선택 여부로 몸 외형을 만든다.
        public Body(Hoodie hoodie, boolean greenShell) { this(hoodie, greenShell ? Shell.GREEN : Shell.BASIC); }
    }

    public record Rewards(boolean goldenPaper, boolean violetAura, boolean starSteps) {
        static final Rewards NONE = new Rewards(false, false, false);
    }

    // 외형에 몸, 보상 장식, 표식 값이 지정됐는지 확인한다.
    public PlayerOutfit {
        Objects.requireNonNull(body);
        Objects.requireNonNull(rewards);
        Objects.requireNonNull(mark);
    }

    // 표식 없이 몸 외형과 보상 장식을 설정한다.
    PlayerOutfit(boolean crown, Body body, Rewards rewards) { this(crown, body, rewards, Mark.NONE); }
    // 지정한 표식을 장착한 외형을 반환한다.
    PlayerOutfit withMark(Mark value) { return mark == value ? this : new PlayerOutfit(crown, body, rewards, value); }
    // 보상 장식 없이 기본 외형을 만든다.
    PlayerOutfit(boolean crown, Body body) { this(crown, body, Rewards.NONE); }
    // 기본 등껍질과 지정한 후드로 외형을 만든다.
    PlayerOutfit(boolean crown, Hoodie hoodie) { this(crown, hoodie, false); }
    // 후드와 초록 등껍질 선택 여부로 외형을 만든다.
    PlayerOutfit(boolean crown, Hoodie hoodie, boolean greenShell) { this(crown, new Body(hoodie, greenShell)); }
    // 장착한 후드 종류를 반환한다.
    Hoodie hoodie() { return body.hoodie(); }
    // 초록 등껍질을 장착했는지 확인한다.
    boolean greenShell() { return body.shell() == Shell.GREEN; }

    // 민트 후드 선택 여부로 외형을 만든다.
    PlayerOutfit(boolean crown, boolean mint) { this(crown, mint ? Hoodie.MINT : Hoodie.BASIC); }
    // 민트 후드를 장착했는지 확인한다.
    boolean mintHoodie() { return hoodie() == Hoodie.MINT; }
}
