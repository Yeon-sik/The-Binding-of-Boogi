import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** Per-client visual animation state; never changes server positions or combat rules. */
public final class PlayerSpriteRenderer {
    private static final long REMOTE_MOTION_TIMEOUT = 100_000_000L;
    private static final class Assets {
        private static final BoogiSprites SPRITES = load();
        // 플레이어 스프라이트를 읽어 그리기 자원을 준비한다.
        private static BoogiSprites load() {
            try { return new BoogiSprites(); }
            catch (IOException e) { throw new IllegalStateException("Cannot load player sprites", e); }
        }
    }
    private static final class Track {
        final PlayerAnimation animation = new PlayerAnimation();
        boolean positioned;
        int x;
        int y;
        int dx;
        int dy;
        long movedAt;
    }
    private final Map<String, Track> tracks = new HashMap<>();
    private final Map<String, Long> bullets = new HashMap<>();
    private String epoch;
    private String phase;
    private int dx;
    private int dy;
    private PlayerAnimation.Facing aim;

    // 경기가 바뀔 때 자세와 발사체 추적 상태를 비운다.
    public void reset() {
        tracks.clear(); bullets.clear(); epoch = null; phase = null;
        dx = 0; dy = 0; aim = null;
    }
    // 로컬 이동 방향을 캐릭터 자세 계산에 전달한다.
    public void direction(int x, int y) { dx = x; dy = y; }
    // 로컬 조준 방향을 캐릭터 자세 계산에 전달한다.
    public void aim(PlayerAnimation.Facing direction) { aim = direction; }

    // 지정한 캐릭터의 공격 애니메이션을 시작한다.
    public void attack(String id, PlayerAnimation.Facing direction, long now) {
        tracks.computeIfAbsent(id, ignored -> new Track()).animation.attack(direction, now);
    }

    // 서버 월드 상태를 읽어 캐릭터와 발사체의 화면 상태를 갱신한다.
    public void accept(WorldSnapshot world, String localId, long now) {
        boolean reset = !world.epoch().equals(epoch) || !world.phase().equals(phase);
        if (reset) { reset(); }
        epoch = world.epoch(); phase = world.phase();
        tracks.keySet().retainAll(world.players().stream().map(WorldSnapshot.Player::id).collect(Collectors.toSet()));
        for (var player : world.players()) {
            Track track = tracks.computeIfAbsent(player.id(), ignored -> new Track());
            if (track.positioned && (player.x() != track.x || player.y() != track.y)) {
                track.dx = Integer.signum(player.x() - track.x);
                track.dy = Integer.signum(player.y() - track.y);
                track.movedAt = now;
            }
            track.x = player.x(); track.y = player.y(); track.positioned = true;
        }
        for (var bullet : world.bullets()) {
            if (reset || bullets.containsKey(bullet.id()) || bullet.owner().equals(localId)) { continue; }
            Track owner = tracks.get(bullet.owner());
            if (owner != null && world.phase().equals("RUNNING")) {
                attack(bullet.owner(), PlayerAnimation.Facing.of(bullet.x() - owner.x - 14,
                        bullet.y() - owner.y - 14), now);
            }
        }
        bullets.keySet().retainAll(world.bullets().stream().map(WorldSnapshot.Bullet::id).collect(Collectors.toSet()));
        for (var bullet : world.bullets()) { bullets.putIfAbsent(bullet.id(), now); }
    }

    // 이동, 조준, 생존 상태에서 캐릭터의 현재 자세를 구한다.
    PlayerAnimation.Pose pose(WorldSnapshot.Player player, String localId, String worldPhase, long now) {
        Track track = tracks.computeIfAbsent(player.id(), ignored -> new Track());
        boolean alive = !worldPhase.equals("RUNNING") || player.active() && player.hp() > 0;
        boolean self = player.id().equals(localId);
        boolean remoteMoving = track.positioned && now - track.movedAt <= REMOTE_MOTION_TIMEOUT;
        track.animation.movement(!alive ? 0 : self ? dx : remoteMoving ? track.dx : 0,
                !alive ? 0 : self ? dy : remoteMoving ? track.dy : 0, now);
        track.animation.aim(self && alive ? aim : null);
        PlayerAnimation.Pose pose = track.animation.pose(now);
        return alive ? pose : new PlayerAnimation.Pose(pose.facing(), -1, -1);
    }

    // 전장 좌표에 캐릭터 자세를 픽셀 스프라이트로 그린다.
    public void paint(Graphics2D graphics, WorldSnapshot.Player player, String localId, String worldPhase, long now) {
        PlayerAnimation.Pose pose = pose(player, localId, worldPhase, now);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            boolean ghost = worldPhase.equals("RUNNING") && (!player.active() || player.hp() == 0);
            if (ghost) { g.setComposite(AlphaComposite.SrcOver.derive(0.35f)); }
            // Align native foot anchor (32,60) with the server hitbox's bottom centre.
            g.drawImage(Assets.SPRITES.frame(pose), player.x() + 14 - 32, player.y() + 28 - 60, null);
        } finally { g.dispose(); }
    }

    // 발사체가 나타난 뒤 경과 시간에 맞춰 종이 뭉치를 그린다.
    public void paintProjectile(Graphics2D graphics, WorldSnapshot.Bullet bullet, long now) {
        long age = Math.max(0, now - bullets.getOrDefault(bullet.id(), now));
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(Assets.SPRITES.projectileFrame(age), bullet.x() - 8, bullet.y() - 8, null);
        } finally { g.dispose(); }
    }
}
