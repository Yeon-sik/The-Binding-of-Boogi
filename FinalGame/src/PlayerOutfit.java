/** 계정과 대기실이 공유하는 두 착용 슬롯. 기본 복장은 두 슬롯이 모두 비어 있다. */
public record PlayerOutfit(boolean crown, boolean mintHoodie, boolean woodenShell) {
    static final PlayerOutfit DEFAULT = new PlayerOutfit(false, false);

    public PlayerOutfit(boolean crown, boolean mintHoodie) { this(crown, mintHoodie, false); }
}
