import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;

/** 서버 상태의 변화마다 기존 섬광·스파크 에셋을 한 번 재생한다. */
final class MvpCombatEffects {
    private static final long FLASH_NS = 180_000_000L;
    private static final long BODY_FADE_NS = 300_000_000L;
    private record Flash(int x, int y, long time, boolean muzzle) { }
    private record Defeat(String kind, GameSnapshot.Facing facing, int x, int y, long time) { }
    private final ArrayList<Flash> flashes = new ArrayList<>();
    private final ArrayList<Defeat> defeats = new ArrayList<>();
    private GameSnapshot older;
    private GameSnapshot accepted;

    void reset() { flashes.clear(); defeats.clear(); older = null; accepted = null; }

    void accept(GameSnapshot before, GameSnapshot after, MvpRoomTemplate template, long now) {
        expire(now);
        if (before == null || before.stageId() != after.stageId()
                || !Objects.equals(before.roomVisit(), after.roomVisit())) { reset(); return; }
        if (accepted != null && (after.tick() < accepted.tick() || after.equals(accepted))) { return; }
        accepted = after;
        if (before.phase() != GameSnapshot.Phase.RUNNING || after.phase() == GameSnapshot.Phase.ABORTED) {
            older = null;
            if (after.phase() == GameSnapshot.Phase.ABORTED) { reset(); }
            return;
        }
        for (var player : after.players()) {
            var prior = before.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().orElse(null);
            if (prior != null && (Math.min(prior.hp(), player.maxHp()) > player.hp() || prior.shield() > player.shield()
                    || prior.items().contains(MvpItemCatalog.Item.UNDO_KEY.id) && !player.items().contains(MvpItemCatalog.Item.UNDO_KEY.id))) {
                flashes.add(new Flash(player.x() + MvpGameRules.PLAYER_SIZE / 2, player.y(), now, false));
            }
        }
        for (var prior : before.monsters()) {
            var monster = after.monsters().stream().filter(m -> m.entityId().equals(prior.entityId())).findFirst().orElse(null);
            if (prior.hp() <= 0 || monster != null && monster.hp() >= prior.hp()) { continue; }
            int x = monster == null ? prior.x() : monster.x(), y = monster == null ? prior.y() : monster.y();
            flashes.add(new Flash(x, y, now, false));
            if ((monster == null || monster.hp() == 0) && !MvpVscodeBossAttack.KIND_ID.equals(prior.kindId())
                    && !MvpClaudeBossAttack.KIND_ID.equals(prior.kindId()) && !MvpGameRules.CHASER.equals(prior.kindId())) {
                defeats.add(new Defeat(prior.kindId(), prior.attack() == null ? GameSnapshot.Facing.DOWN : prior.attack().facing(), x, y, now));
            }
        }
        if (after.phase() == GameSnapshot.Phase.RUNNING) {
            var fired = new HashSet<String>();
            for (var shot : after.bullets()) {
                if (before.bullets().stream().anyMatch(b -> b.entityId().equals(shot.entityId())) || !fired.add(shot.ownerId())) { continue; }
                var player = after.players().stream().filter(p -> p.playerId().equals(shot.ownerId())).findFirst().orElse(null);
                flashes.add(new Flash(player == null ? shot.x() : player.x() + MvpGameRules.PLAYER_SIZE / 2,
                        player == null ? shot.y() : player.y() + MvpGameRules.PLAYER_SIZE / 2, now, true));
            }
            // 방 정리나 변신으로 한꺼번에 회수한 탄에는 충돌 효과를 만들지 않는다.
            boolean cleared = !before.monsters().isEmpty() && after.monsters().isEmpty();
            for (var shot : before.bullets()) {
                if (cleared || after.bullets().stream().anyMatch(b -> b.entityId().equals(shot.entityId()))) { continue; }
                if (shot.hostile() && after.monsters().stream().noneMatch(m -> m.entityId().equals(shot.ownerId())
                        && !isTransforming(m))) { continue; }
                flashes.add(collision(shot, before, after, template, now));
            }
        }
        older = before;
    }

    private static boolean isTransforming(GameSnapshot.Monster monster) {
        var time = MvpClaudeBossAttack.KIND_ID.equals(monster.kindId()) ? MvpClaudeBossAttack.timeline(monster.attack()) : null;
        return time != null && time.pattern() == MvpClaudeBossAttack.Pattern.TRANSFORM;
    }

    // 관측한 탄도로 벽 접촉점까지 진행해 섬광이 벽 안쪽에 붙도록 한다.
    private Flash collision(GameSnapshot.Bullet shot, GameSnapshot before, GameSnapshot after, MvpRoomTemplate template, long now) {
        var prior = older == null ? null : older.bullets().stream().filter(b -> b.entityId().equals(shot.entityId())).findFirst().orElse(null);
        double x = shot.x(), y = shot.y();
        if (prior != null && before.tick() > older.tick()) {
            double ticks = (double) Math.min(4, after.tick() - before.tick()) / (before.tick() - older.tick());
            double dx = (shot.x() - prior.x()) * ticks, dy = (shot.y() - prior.y()) * ticks;
            var room = MvpRoomGrid.sizeOf(after);
            double fraction = Math.min(1, template.shotContact(x, y, dx, dy));
            if (dx != 0) { fraction = Math.min(fraction, ((dx < 0 ? 0 : room.width()) - x) / dx); }
            if (dy != 0) { fraction = Math.min(fraction, ((dy < 0 ? 0 : room.height()) - y) / dy); }
            x += dx * Math.max(0, fraction); y += dy * Math.max(0, fraction);
        }
        return new Flash((int) Math.round(x), (int) Math.round(y), now, false);
    }

    private void expire(long now) {
        flashes.removeIf(flash -> now - flash.time() >= FLASH_NS);
        defeats.removeIf(defeat -> now - defeat.time() >= MvpSprites.BOSS_DEATH_DURATION_NANOS);
    }

    void paint(Graphics2D graphics, MvpSprites sprites, GameSnapshot frame, long now) {
        expire(now);
        if (flashes.isEmpty() && defeats.isEmpty()) { return; }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            var room = MvpRoomGrid.sizeOf(frame);
            g.clipRect(0, 0, room.width(), room.height());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for (var defeat : defeats) {
                long age = Math.max(0, now - defeat.time());
                if (age < BODY_FADE_NS) {
                    BufferedImage body = sprites.monster(defeat.kind(), MvpSprites.facingKey(defeat.facing()), 0);
                    g.setComposite(AlphaComposite.SrcOver.derive((float) (1.0 - (double) age / BODY_FADE_NS)));
                    draw(g, body, defeat.x(), defeat.y() + MvpGameRules.MONSTER_FEET_OFFSET - 6.0 * age / BODY_FADE_NS,
                            32, MvpGameRules.MONSTER_SPRITE_FOOT_Y, MvpGameRules.ACTOR_SPRITE_SCALE);
                }
                g.setComposite(AlphaComposite.SrcOver);
                var sparks = sprites.defeatSparks(age);
                if (sparks != null) { draw(g, sparks.image(), defeat.x(), defeat.y() + MvpGameRules.MONSTER_FEET_OFFSET, 72, sparks.footY(), 0.85); }
            }
            for (var flash : flashes) {
                double age = Math.clamp((double) (now - flash.time()) / FLASH_NS, 0, 1);
                g.setComposite(AlphaComposite.SrcOver.derive((float) (1 - age)));
                draw(g, flash.muzzle() ? sprites.combatMuzzle() : sprites.combatImpact(), flash.x(), flash.y(),
                        16, 17, (flash.muzzle() ? 0.85 : 1.3) + age * 0.35);
            }
        } finally { g.dispose(); }
    }

    private static void draw(Graphics2D g, BufferedImage image, double x, double y, int anchorX, int anchorY, double scale) {
        if (image == null) { return; }
        g.drawImage(image, (int) Math.round(x - anchorX * scale), (int) Math.round(y - anchorY * scale),
                (int) Math.round(image.getWidth() * scale), (int) Math.round(image.getHeight() * scale), null);
    }
}
