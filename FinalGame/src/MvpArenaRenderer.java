import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** B 전용 그리기. 좌표·체력은 받은 스냅샷만 사용하고 표현용 방향·모션만 별도로 보관한다. */
final class MvpArenaRenderer {
    private static final Color INK = new Color(38, 48, 50);
    private static final Color SELF = new Color(42, 200, 172);
    private static final Color OTHER = new Color(247, 188, 81);
    private final MvpSprites sprites;
    private final Map<String, Pose> poses = new HashMap<>();
    private final Map<String, Long> bullets = new HashMap<>();
    private GameSnapshot previous;
    private int localDx;
    private int localDy;
    private MvpPlayerAnimation.Facing localAim;

    MvpArenaRenderer(MvpSprites sprites) { this.sprites = sprites; }

    void reset() { poses.clear(); bullets.clear(); previous = null; localDx = 0; localDy = 0; localAim = null; }

    void localInput(String playerId, int dx, int dy, MvpPlayerAnimation.Facing aim, long now) {
        localDx = dx; localDy = dy; localAim = aim;
        if (playerId != null) {
            Pose pose = poses.computeIfAbsent(playerId, ignored -> new Pose(now));
            pose.animation.movement(dx, dy, now);
            pose.animation.aim(aim);
        }
    }

    void accept(GameSnapshot next, String self, long now) {
        for (var player : next.players()) {
            Pose pose = poses.computeIfAbsent(player.playerId(), ignored -> new Pose(now));
            if (previous != null && !player.playerId().equals(self)) {
                previous.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().ifPresent(old ->
                        pose.move(player.x() - old.x(), player.y() - old.y(), now));
            }
        }
        for (var monster : next.monsters()) {
            Pose pose = poses.computeIfAbsent(monster.entityId(), ignored -> new Pose(now));
            if (previous != null) {
                previous.monsters().stream().filter(m -> m.entityId().equals(monster.entityId())).findFirst().ifPresent(old ->
                        pose.move(monster.x() - old.x(), monster.y() - old.y(), now));
            }
        }
        Set<String> nextBullets = new HashSet<>();
        for (var bullet : next.bullets()) {
            nextBullets.add(bullet.entityId());
            if (previous == null || bullets.containsKey(bullet.entityId())) { continue; }
            next.players().stream().filter(p -> p.playerId().equals(bullet.ownerPlayerId())).findFirst().ifPresent(owner -> {
                Pose pose = poses.get(owner.playerId());
                pose.animation.attack(MvpPlayerAnimation.Facing.of(bullet.x() - owner.x() - 14,
                        bullet.y() - owner.y() - 14), now);
            });
        }
        Set<String> alive = new HashSet<>();
        next.players().forEach(p -> alive.add(p.playerId()));
        next.monsters().forEach(m -> alive.add(m.entityId()));
        poses.keySet().retainAll(alive);
        bullets.keySet().retainAll(nextBullets);
        nextBullets.forEach(id -> bullets.putIfAbsent(id, now));
        previous = next;
    }

    MvpPlayerAnimation.Pose playerPose(GameSnapshot.Player player, String self, GameSnapshot.Phase phase, long now) {
        Pose pose = poses.computeIfAbsent(player.playerId(), ignored -> new Pose(now));
        boolean alive = player.hp() > 0 && phase == GameSnapshot.Phase.RUNNING;
        boolean local = player.playerId().equals(self);
        int dx = local ? localDx : now < pose.walkUntil ? pose.dx : 0;
        int dy = local ? localDy : now < pose.walkUntil ? pose.dy : 0;
        pose.animation.movement(alive ? dx : 0, alive ? dy : 0, now);
        pose.animation.aim(alive && local ? localAim : null);
        MvpPlayerAnimation.Pose frame = pose.animation.pose(now);
        return alive ? frame : new MvpPlayerAnimation.Pose(frame.facing(), -1, -1);
    }

    BufferedImage projectile(String id, long now) {
        return sprites.paper(Math.max(0, now - bullets.getOrDefault(id, now)));
    }

    void paint(Graphics2D g, GameSnapshot world, String self, long now, MvpDungeonView dungeon) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setColor(new Color(55, 74, 70));
        g.fillRect(0, 0, 720, 420);
        g.setColor(new Color(210, 201, 176));
        g.fillRect(10, 10, 700, 400);
        for (int y = 10; y < 410; y += 40) {
            for (int x = 10; x < 710; x += 40) {
                g.setColor(((x + y) / 40) % 2 == 0 ? new Color(216, 208, 185) : new Color(209, 200, 175));
                g.fillRect(x, y, Math.min(39, 710 - x), Math.min(39, 410 - y));
            }
        }
        if (dungeon != null) { paintDoors(g, dungeon); }
        g.setColor(new Color(56, 88, 77));
        if (dungeon != null && dungeon.currentRoom().kind() == MvpDungeonMap.Kind.BOSS) { g.setColor(new Color(114, 63, 54)); }
        g.fillRoundRect(282, 14, 156, 30, 4, 4);
        g.setFont(sprites.font(12));
        g.setColor(new Color(236, 232, 207));
        centered(g, world == null ? "과제 탈출" : dungeon == null ? "STAGE " + world.stageId()
                : world.stageId() + " · " + dungeon.currentRoom().label(), 360, 34);
        if (world == null) { overlay(g, "게임 대기 중", "두 플레이어가 준비하면 시작합니다."); return; }
        for (var pickup : world.pickups()) {
            int radius = MvpGameRules.GOLD_RADIUS;
            g.setColor(new Color(247, 193, 45));
            g.fillOval(pickup.x() - radius, pickup.y() - radius, radius * 2, radius * 2);
            g.setColor(new Color(115, 79, 13));
            g.setStroke(new BasicStroke(2));
            g.drawOval(pickup.x() - radius, pickup.y() - radius, radius * 2, radius * 2);
            g.setFont(sprites.font(10));
            centered(g, pickup.gold() + " G", pickup.x(), pickup.y() - radius - 5);
        }
        for (var bullet : world.bullets()) {
            BufferedImage paper = projectile(bullet.entityId(), now);
            if (paper != null) { g.drawImage(paper, bullet.x() - 8, bullet.y() - 8, null); }
            else { g.setColor(new Color(255, 228, 126)); g.fillOval(bullet.x() - 3, bullet.y() - 3, 6, 6); }
        }
        for (var monster : world.monsters()) {
            Pose pose = poses.getOrDefault(monster.entityId(), new Pose(now));
            shadow(g, monster.x(), monster.y() + 14);
            BufferedImage image = sprites.monster(MvpSprites.appearance(dungeon), pose.direction, now - pose.bornAt);
            if (image != null) { g.drawImage(image, monster.x() - 32, monster.y() + 14 - 58, 64, 64, null); }
            else { g.setColor(new Color(188, 75, 74)); g.fillOval(monster.x() - 14, monster.y() - 14, 28, 28); }
            health(g, monster.x() - 18, monster.y() + 20, 36, monster.hp(), monster.maxHp(), new Color(181, 68, 66));
        }
        for (var player : world.players()) {
            boolean local = player.playerId().equals(self);
            Color color = local ? SELF : OTHER;
            int cx = player.x() + 14;
            int feet = player.y() + 28;
            shadow(g, cx, feet);
            g.setColor(color); g.setStroke(new BasicStroke(local ? 2.5f : 1.5f));
            g.drawOval(cx - 19, feet - 8, 38, 13);
            BufferedImage image = sprites.player(playerPose(player, self, world.phase(), now));
            if (player.hp() == 0) { g.setComposite(AlphaComposite.SrcOver.derive(0.35f)); }
            if (image != null) { g.drawImage(image, cx - 32, feet - 60, 64, 64, null); }
            else { g.setColor(color); g.fillRoundRect(player.x(), player.y(), 28, 28, 8, 8); }
            g.setComposite(AlphaComposite.SrcOver);
            g.setFont(sprites.font(10)); g.setColor(INK);
            centered(g, player.playerId() + (local ? " 나" : ""), cx, feet - 59);
            health(g, cx - 18, feet + 12, 36, player.hp(), player.maxHp(), color.darker());
        }
        if (dungeon != null) { paintMap(g, dungeon); }
        switch (world.phase()) {
            case TRANSITION -> overlay(g, "스테이지 완료", "잠시 후 다음 스테이지로 이동합니다.");
            case CLEARED -> overlay(g, "과제 제출 완료", "모든 스테이지를 클리어했습니다.");
            case FAILED -> overlay(g, "과제에 파묻혔습니다", "다시 준비하고 도전하세요.");
            case ABORTED -> overlay(g, "경기 종료", "플레이어 이탈 또는 연결 종료로 취소되었습니다.");
            case RUNNING -> {
                if (world.players().stream().anyMatch(p -> p.playerId().equals(self) && p.hp() == 0)) {
                    overlay(g, "쓰러졌습니다", "동료의 플레이를 기다리는 중입니다.");
                }
            }
        }
    }

    private void paintDoors(Graphics2D g, MvpDungeonView dungeon) {
        for (MvpDungeonView.Door door : dungeon.doors()) {
            boolean horizontal = door.direction().dx != 0;
            int x = horizontal ? (door.direction().dx < 0 ? 0 : 690) : 320;
            int y = horizontal ? 170 : (door.direction().dy < 0 ? 0 : 390);
            int width = horizontal ? 30 : 80;
            int height = horizontal ? 80 : 30;
            g.setColor(door.open() ? new Color(54, 94, 77) : new Color(121, 67, 55));
            g.fillRect(x, y, width, height);
            g.setStroke(new BasicStroke(3));
            g.setColor(door.open() ? new Color(70, 225, 169) : new Color(68, 47, 41));
            g.drawRect(x + 2, y + 2, width - 4, height - 4);
            if (door.open()) {
                g.setFont(sprites.font(16));
                String arrow = switch (door.direction()) { case UP -> "↑"; case RIGHT -> "→"; case DOWN -> "↓"; case LEFT -> "←"; };
                centered(g, arrow, x + width / 2, y + height / 2 + 6);
            } else {
                g.drawLine(x + 7, y + 7, x + width - 7, y + height - 7);
                g.drawLine(x + width - 7, y + 7, x + 7, y + height - 7);
            }
        }
    }

    private void paintMap(Graphics2D g, MvpDungeonView dungeon) {
        int left = 566;
        int top = 52;
        g.setColor(new Color(29, 42, 39, 215)); g.fillRoundRect(left - 8, top - 31, 145, 110, 5, 5);
        g.setFont(sprites.font(9)); g.setColor(new Color(237, 229, 197)); g.drawString("MAP", left, top - 14);
        g.setStroke(new BasicStroke(3));
        for (MvpDungeonMap.Room room : MvpDungeonMap.ROOMS) {
            for (String target : room.exits().values()) {
                MvpDungeonMap.Room next = MvpDungeonMap.room(target);
                g.setColor(new Color(126, 131, 104));
                g.drawLine(left + room.mapX() * 40 + 13, top + room.mapY() * 32 + 9,
                        left + next.mapX() * 40 + 13, top + next.mapY() * 32 + 9);
            }
        }
        for (MvpDungeonView.Room room : dungeon.rooms()) {
            int x = left + room.mapX() * 40;
            int y = top + room.mapY() * 32;
            boolean current = room.id().equals(dungeon.currentRoomId());
            g.setColor(current ? SELF : room.cleared() ? new Color(109, 144, 99)
                    : room.visited() ? new Color(176, 146, 107) : new Color(72, 82, 72));
            g.fillRect(x, y, 27, 19);
            g.setStroke(new BasicStroke(current ? 2 : 1));
            g.setColor(room.kind() == MvpDungeonMap.Kind.BOSS ? new Color(255, 202, 106) : new Color(227, 222, 192));
            g.drawRect(x, y, 27, 19);
            g.setFont(sprites.font(9));
            centered(g, room.kind() == MvpDungeonMap.Kind.BOSS ? "B" : room.id().substring(room.id().length() - 1), x + 13, y + 13);
        }
    }

    private void overlay(Graphics2D g, String title, String message) {
        g.setColor(new Color(19, 31, 35, 210)); g.fillRoundRect(130, 161, 460, 98, 8, 8);
        g.setFont(sprites.font(22)); g.setColor(new Color(255, 236, 178)); centered(g, title, 360, 202);
        g.setFont(sprites.font(12)); g.setColor(new Color(226, 232, 222)); centered(g, message, 360, 234);
    }

    private static void shadow(Graphics2D g, int x, int y) {
        g.setColor(new Color(40, 48, 37, 45)); g.fillOval(x - 19, y - 5, 38, 12);
    }

    private static void health(Graphics2D g, int x, int y, int width, int hp, int maxHp, Color color) {
        g.setColor(new Color(63, 67, 58)); g.fillRect(x - 1, y - 1, width + 2, 6);
        g.setColor(new Color(226, 221, 201)); g.fillRect(x, y, width, 4);
        g.setColor(color); g.fillRect(x, y, (int) ((long) width * hp / maxHp), 4);
    }

    private static void centered(Graphics2D g, String text, int x, int baseline) {
        g.drawString(text, x - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    private static final class Pose {
        private final MvpPlayerAnimation animation = new MvpPlayerAnimation();
        private final long bornAt;
        private String direction = "down";
        private long walkUntil;
        private int dx;
        private int dy;

        private Pose(long now) { bornAt = now; }

        private void move(int dx, int dy, long now) {
            if (dx == 0 && dy == 0) { return; }
            face(dx, dy); this.dx = dx; this.dy = dy; walkUntil = now + 100_000_000L;
            animation.movement(dx, dy, now);
        }

        private void face(int dx, int dy) {
            if (dx == 0 && dy == 0) { return; }
            direction = Math.abs(dx) >= Math.abs(dy) ? (dx >= 0 ? "right" : "left") : (dy >= 0 ? "down" : "up");
        }
    }
}
