import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 체력 변화는 서버 상태를 수신할 때 한 번 기록하고, 효과는 화면 시계로 재생한다. */
final class MvpDamageFeedback {
    private static final long NUMBER_NS = 720_000_000L, VIGNETTE_NS = 420_000_000L;
    private static final Color RED = new Color(255, 89, 83), OUTLINE = new Color(65, 13, 23);
    private static final BufferedImage CORNER = cornerTexture();
    private record Anchor(int x, int y) { }
    private record Hit(String target, String amount, Anchor impact, int lift, int side, int gap, long time) { }
    private final ArrayList<Hit> hits = new ArrayList<>();
    private final BooleanSupplier right;
    private long vignetteEnd;

    // 피해 숫자의 배치에 사용할 오른쪽 경계를 설정한다.
    MvpDamageFeedback(BooleanSupplier right) { this.right = right; }
    // 표시 중인 피해 숫자와 화면 가장자리 효과를 초기화한다.
    void reset() { hits.clear(); vignetteEnd = 0; }

    // 전후 스냅샷의 체력을 비교해 피해 표시와 피격 효과를 만든다.
    void accept(GameSnapshot before, GameSnapshot after, String self, long now, Consumer<MvpSound> sound) {
        hits.removeIf(hit -> now - hit.time() >= NUMBER_NS);
        if (before == null || before.phase() != GameSnapshot.Phase.RUNNING || after.phase() == GameSnapshot.Phase.ABORTED) { return; }
        for (var player : after.players()) {
            var prior = before.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().orElse(null);
            int lost = prior == null ? 0 : Math.min(prior.hp(), player.maxHp()) - player.hp();
            if (lost <= 0) { continue; }
            hit(player.playerId(), lost, playerAnchor(player), 0, 34, now);
            if (player.playerId().equals(self)) {
                vignetteEnd = now + VIGNETTE_NS;
                sound.accept(MvpSound.HURT);
            }
        }
        boolean monsterHit = false;
        for (var prior : before.monsters()) {
            var target = after.monsters().stream().filter(m -> m.entityId().equals(prior.entityId())).findFirst().orElse(null);
            int lost = prior.hp() - (target == null ? 0 : target.hp());
            if (lost <= 0) { continue; }
            monsterHit = true;
            var position = target == null ? prior : target;
            var impact = new Anchor(position.x(), position.y());
            int gap = MvpVscodeBossAttack.KIND_ID.equals(prior.kindId()) ? 54 : 34;
            // 여러 발이 같은 틱에 맞아도 한 발의 피해량과 마지막 타격의 남은 체력을 표시한다.
            int count = Math.min(GameSnapshot.MAX_BULLETS, 1 + (lost - 1) / MvpGameRules.SHOT_DAMAGE);
            for (int i = 0; i < count; i++) {
                int amount = i == count - 1 ? lost : MvpGameRules.SHOT_DAMAGE;
                hit(prior.entityId(), amount, impact, 10 * i, gap, now);
                lost -= amount;
            }
        }
        if (monsterHit) { sound.accept(MvpSound.HIT); }
    }

    // 피해량과 표시 기준 위치를 피해 숫자 목록에 추가한다.
    private void hit(String target, int damage, Anchor impact, int lift, int gap, long now) {
        hits.add(new Hit(target, Integer.toString(damage), impact, lift, right.getAsBoolean() ? 1 : -1, gap, now));
    }

    // 플레이어 위치에서 피해 숫자의 기준점을 구한다.
    private static Anchor playerAnchor(GameSnapshot.Player player) {
        return new Anchor(player.x() + MvpGameRules.PLAYER_SIZE / 2, player.y());
    }

    // 현재 화면에 그려진 대상의 좌표에서 피해 숫자 위치를 구한다.
    private static Anchor displayedAnchor(Hit hit, GameSnapshot frame) {
        for (var player : frame.players()) {
            if (player.playerId().equals(hit.target())) { return playerAnchor(player); }
        }
        for (var monster : frame.monsters()) {
            if (monster.entityId().equals(hit.target())) { return new Anchor(monster.x(), monster.y()); }
        }
        return hit.impact();
    }

    // 남은 피해 숫자를 시간에 따라 상승시키고 흐리게 그린다.
    void paintNumbers(Graphics2D graphics, Font font, GameSnapshot frame, long now) {
        hits.removeIf(hit -> now - hit.time() >= NUMBER_NS);
        if (hits.isEmpty()) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            var room = MvpRoomGrid.sizeOf(frame);
            g.setFont(font);
            var metrics = g.getFontMetrics();
            for (var hit : hits) {
                var anchor = displayedAnchor(hit, frame);
                double age = Math.clamp((double) (now - hit.time()) / NUMBER_NS, 0, 1);
                int width = metrics.stringWidth(hit.amount());
                int gap = hit.gap() + (int) (8 * age);
                int left = anchor.x() - gap - width, rightEdge = anchor.x() + gap;
                boolean useRight = left < 2 || hit.side() > 0 && rightEdge + width <= room.width() - 2;
                int x = Math.clamp(useRight ? rightEdge : left, 2, room.width() - width - 2);
                int y = Math.clamp(anchor.y() - hit.lift() - 8 - (int) (28 * age), metrics.getAscent() + 2, room.height() - 2);
                g.setComposite(AlphaComposite.SrcOver.derive((float) Math.min(1, (1 - age) / 0.4)));
                g.setColor(OUTLINE);
                g.drawString(hit.amount(), x - 1, y); g.drawString(hit.amount(), x + 1, y);
                g.drawString(hit.amount(), x, y - 1); g.drawString(hit.amount(), x, y + 1);
                g.setColor(RED); g.drawString(hit.amount(), x, y);
            }
        } finally { g.dispose(); }
    }

    // 피격 때 화면 가장자리 효과가 남은 시간을 밀리초로 구한다.
    int vignetteMillis(long now) { return vignetteEnd == 0 ? 0 : (int) Math.ceil(Math.max(0, vignetteEnd - now) / 1_000_000.0); }

    // 내 캐릭터가 피격되면 화면 모서리에 페이드 효과를 그린다.
    void paintCorners(Graphics2D graphics, int width, int height, long now) {
        if (vignetteEnd == 0 || now >= vignetteEnd) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            float alpha = (float) Math.clamp((double) (vignetteEnd - now) / VIGNETTE_NS, 0, 1);
            g.setComposite(AlphaComposite.SrcOver.derive(alpha));
            int w = (int) Math.ceil(width * 0.24), h = (int) Math.ceil(height * 0.31);
            g.drawImage(CORNER, 0, 0, w, h, null); g.drawImage(CORNER, width, 0, -w, h, null);
            g.drawImage(CORNER, 0, height, w, -h, null); g.drawImage(CORNER, width, height, -w, -h, null);
        } finally { g.dispose(); }
    }

    // 피격 화면 모서리에 사용할 투명도 그라데이션을 만든다.
    private static BufferedImage cornerTexture() {
        int size = 96;
        var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double strength = Math.max(0, 1 - Math.hypot(x, y) / (size - 1));
                image.setRGB(x, y, ((int) Math.round(198 * strength * strength) << 24) | 0xda182d);
            }
        }
        return image;
    }
}
