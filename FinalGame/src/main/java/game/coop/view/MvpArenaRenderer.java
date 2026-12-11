import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** B 전용 그리기. 좌표·체력은 받은 스냅샷만 사용하고 표현용 방향·모션만 별도로 보관한다. */
final class MvpArenaRenderer {
    private java.util.Map<String, String> names = java.util.Map.of();

    // 플레이어 이름을 교체하고 변경 여부를 반환한다.
    boolean setNames(java.util.Map<String, String> next) {
        if (names.equals(next)) { return false; }
        names = java.util.Map.copyOf(next);
        return true;
    }

    // 플레이어 ID에 해당하는 화면 표시 이름을 구한다.
    String name(String id) { return id == null ? "참가자" : names.getOrDefault(id, "참가자"); }

    private static final Color INK = new Color(38, 48, 50);
    private static final Color LABEL_LIGHT = new Color(236, 232, 207);
    private static final Color SELF = new Color(42, 200, 172);
    private static final Color OTHER = new Color(247, 188, 81);
    private static final BasicStroke HITBOX_OUTLINE = new BasicStroke(3f);
    private static final BasicStroke HITBOX_LINE = new BasicStroke(1f);
    private static final Color AURA_HALO = new Color(0x529365d8, true);
    private static final BufferedImage AURA_SPARK = sparkleSprite(0xffb882ef);
    private static final BufferedImage STEP_SPARK = sparkleSprite(0xff65dcd5);
    private static final int ROOM_BORDER = MvpRoomArt.BORDER;
    private static final int DOOR_DEPTH = 30;
    private static final int PLAYER_SPRITE_FOOT_Y = 60;
    private static final double BOSS_SPRITE_SCALE = MvpVscodeBossAttack.SPRITE_SCALE;
    private static final long WALK_HOLD_NANOS = 100_000_000L;
    private static final double MONSTER_WALK_SMOOTHING = 0.25;
    private static final double MONSTER_AXIS_SWITCH_RATIO = 1.5;
    private static final long CHAT_BUBBLE_NANOS = 4_000_000_000L;
    private static final int CHAT_BUBBLE_LINES = 3;
    private static final int CHAT_BUBBLE_TEXT_WIDTH = 210;
    private static final long SIGNAL_NANOS = 3_000_000_000L;
    private static final long SIGNAL_PULSE_NANOS = 900_000_000L;
    private static final Color SIGNAL_GATHER = new Color(72, 222, 190);
    private static final Color SIGNAL_HELP = new Color(240, 96, 88);
    private static final Color SIGNAL_FOCUS = new Color(247, 188, 81);
    private final MvpSprites sprites;
    private final Map<String, Pose> poses = new HashMap<>();
    private final Map<String, Long> bullets = new HashMap<>();
    private final MvpPaperEffects paperEffects = new MvpPaperEffects();
    private final Map<String, ChatBubble> chatBubbles = new HashMap<>();
    private final List<SignalMark> signals = new ArrayList<>();
    /** 재접속을 기다리는 참가자와 유예가 끝나는 표시 시각. */
    private Map<String, Long> awayUntil = Map.of();
    private final Map<MvpDungeonMap.Direction, DoorMotion> doorMotions = new HashMap<>();
    private Map<String, PlayerOutfit> outfits = Map.of();

    // 플레이어별 장착 외형을 읽기 전용으로 보관한다.
    void setOutfits(Map<String, PlayerOutfit> players) { outfits = Map.copyOf(players); }

    private GameSnapshot previous;
    private BossDefeat bossDefeat;
    private int localDx;
    private int localDy;
    private MvpPlayerAnimation.Facing localAim;

    // 전장을 그릴 때 사용할 스프라이트를 연결한다.
    MvpArenaRenderer(MvpSprites sprites) { this.sprites = sprites; }

    private void paintPaperEffects(Graphics2D graphics, GameSnapshot world, long now, boolean behind) {
        if (world == null) { return; }
        var room = MvpRoomGrid.sizeOf(world);
        Graphics2D layer = (Graphics2D) graphics.create();
        try {
            layer.clipRect(0, 0, room.width(), room.height());
            sprites.paperArt().paint(layer, paperEffects.active(now), now, behind, world.players());
        } finally { layer.dispose(); }
    }

    // 보낸 플레이어 위에 띄울 채팅 말풍선을 등록한다.
    void showChat(String playerId, String text, long now) {
        chatBubbles.put(playerId, new ChatBubble(text, now));
    }

    // 전장의 채팅 말풍선을 모두 지운다.
    void clearChat() { chatBubbles.clear(); }

    /** 같은 참가자의 이전 신호는 새 신호로 바꾼다. 좌표는 서버가 정한 방 좌표다. */
    void showSignal(TeamSignal signal, long now) {
        signals.removeIf(mark -> mark.signal().playerId().equals(signal.playerId()));
        signals.add(new SignalMark(signal, now));
    }

    // 팀원별 재접속 유예 종료 시점을 계산한다.
    void showPresence(Map<String, Integer> seconds, long now) {
        Map<String, Long> next = new HashMap<>();
        seconds.forEach((playerId, remaining) -> next.put(playerId, now + remaining * 1_000_000_000L));
        awayUntil = Map.copyOf(next);
    }

    // 팀 신호와 재접속 표시를 초기화한다.
    void clearTeam() {
        signals.clear();
        awayUntil = Map.of();
    }

    // 전장 개체와 연출의 화면 추적 상태를 초기화한다.
    void reset() {
        resetActors();
        paperEffects.reset();
    }

    private void resetActors() {
        poses.clear(); bullets.clear(); doorMotions.clear(); signals.clear();
        previous = null; bossDefeat = null; localDx = 0; localDy = 0; localAim = null;
    }

    // 화면 추적을 초기화하고 문 상태를 복원한 뒤 보스 처치 연출을 시작한다.
    void resetForBossClear(long now) {
        GameSnapshot before = previous;
        var doors = Map.copyOf(doorMotions);
        resetActors();
        doorMotions.putAll(doors);
        if (before == null || before.phase() != GameSnapshot.Phase.RUNNING) { return; }
        before.monsters().stream().filter(monster -> monster.kindId().equals(MvpGameRules.CHASER)
                || monster.kindId().equals(MvpVscodeBossAttack.KIND_ID) || monster.kindId().equals(MvpClaudeBossAttack.KIND_ID)).findFirst()
                .ifPresent(monster -> bossDefeat = new BossDefeat(monster.x(), monster.y() + monsterFeetOffset(monster), now,
                        monster.kindId().equals(MvpClaudeBossAttack.KIND_ID)));
    }

    // 보스 처치 연출이 끝날 때까지 남은 밀리초를 구한다.
    int bossDefeatMillisRemaining(long now) {
        if (bossDefeat == null) { return 0; }
        long duration = bossDefeat.claude() ? MvpClaudeBossAttack.DEATH_DURATION_MS * 1_000_000L : MvpSprites.BOSS_DEATH_DURATION_NANOS;
        long remaining = duration - Math.max(0, now - bossDefeat.startedAt());
        return (int) Math.ceilDiv(Math.max(0, remaining), 1_000_000L);
    }

    // 내 캐릭터의 이동과 조준 입력을 화면 자세에 바로 반영한다.
    void localInput(String playerId, int dx, int dy, MvpPlayerAnimation.Facing aim, long now) {
        localDx = dx; localDy = dy; localAim = aim;
        if (playerId != null) {
            Pose pose = poses.computeIfAbsent(playerId, ignored -> new Pose(now));
            updatePlayerGait(pose, true, now);
            pose.animation.aim(aim);
        }
    }

    // 스냅샷을 받아 개체 움직임과 공격, 문 및 보스 연출을 갱신한다.
    void accept(GameSnapshot next, String self, long now) {
        accept(next, self, now, MvpRoomTemplate.OPEN);
    }

    void accept(GameSnapshot next, String self, long now, MvpRoomTemplate template) {
        paperEffects.accept(next, template, now);
        boolean trackLocalMotion = next.dungeon() != null && next.dungeon().layout() != null;
        for (var player : next.players()) {
            Pose pose = poses.computeIfAbsent(player.playerId(), ignored -> new Pose(now));
            boolean local = player.playerId().equals(self);
            if (previous != null) {
                previous.players().stream().filter(p -> p.playerId().equals(player.playerId())).findFirst().ifPresent(old -> {
                    if (!local || trackLocalMotion) { pose.movePlayer(player.x() - old.x(), player.y() - old.y(), local, now); }
                    boolean revived = old.items().contains(MvpItemCatalog.Item.UNDO_KEY.id)
                            && !player.items().contains(MvpItemCatalog.Item.UNDO_KEY.id);
                    if (Math.min(old.hp(), player.maxHp()) > player.hp() || old.shield() > player.shield() || revived) {
                        pose.hitAt = now;
                        pose.hitUntil = now + (revived ? 40 : MvpGameRules.HURT_COOLDOWN) * MvpGameRules.TICK_NANOS;
                    }
                });
            }
        }
        for (var monster : next.monsters()) {
            Pose pose = poses.computeIfAbsent(monster.entityId(), ignored -> new Pose(now));
            if (previous != null) {
                previous.monsters().stream().filter(old -> old.entityId().equals(monster.entityId()) && monster.hp() < old.hp())
                        .findFirst().ifPresent(old -> pose.hitAt = now);
            }
            if (monster.attack() != null && !(monster.kindId().equals(MvpClaudeBossAttack.KIND_ID) && MvpClaudeBossAttack.idle(monster.attack()))) {
                pose.direction = monster.attack().facing();
                pose.stopMonsterWalk(now);
            } else if (previous != null) {
                boolean cardinal = monster.kindId().equals(MvpSangchiMovement.KIND_ID);
                previous.monsters().stream().filter(m -> m.entityId().equals(monster.entityId())).findFirst().ifPresent(old -> {
                    pose.moveMonster(monster.x() - old.x(), monster.y() - old.y(), cardinal, now);
                });
            }
        }
        Set<String> nextBullets = new HashSet<>();
        for (var bullet : next.bullets()) {
            nextBullets.add(bullet.entityId());
            if (bullet.hostile() || previous == null || bullets.containsKey(bullet.entityId())) { continue; }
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

    // 플레이어의 현재 이동과 공격 자세를 계산한다.
    MvpPlayerAnimation.Pose playerPose(GameSnapshot.Player player, String self, GameSnapshot.Phase phase, long now) {
        Pose pose = poses.computeIfAbsent(player.playerId(), ignored -> new Pose(now));
        boolean alive = player.hp() > 0 && phase == GameSnapshot.Phase.RUNNING;
        boolean local = player.playerId().equals(self);
        if (alive) { updatePlayerGait(pose, local, now); }
        else { pose.animation.movement(0, 0, now); }
        pose.animation.aim(alive && local ? localAim : null);
        MvpPlayerAnimation.Pose frame = pose.animation.pose(now);
        return alive ? frame : new MvpPlayerAnimation.Pose(frame.facing(), -1, -1);
    }

    // 이동이 관측된 시간에 맞춰 플레이어의 걷기 자세를 갱신한다.
    private void updatePlayerGait(Pose pose, boolean local, long now) {
        if (now < pose.walkUntil) {
            pose.animation.movement(pose.dx, pose.dy, now);
        } else if (local) {
            pose.animation.movement(localDx, localDy, now);
        } else {
            pose.animation.movement(0, 0, now);
        }
    }

    // 지정한 발사체의 일반 종이 뭉치 프레임을 구한다.
    BufferedImage projectile(String id, long now) { return projectile(id, now, false); }

    // 발사체의 경과 시간과 외형에 맞는 종이 뭉치 프레임을 구한다.
    private BufferedImage projectile(String id, long now, boolean golden) {
        return sprites.paper(Math.max(0, now - bullets.getOrDefault(id, now)), golden);
    }

    // HUD가 가리는 영역 없이 전장을 그린다.
    void paint(Graphics2D g, GameSnapshot world, String self, long now, MvpDungeonView dungeon) {
        paint(g, world, self, now, dungeon, 0, 0);
    }

    // 바닥, 문, 개체와 전투 연출을 화면에 그린다.
    void paint(Graphics2D g, GameSnapshot world, String self, long now, MvpDungeonView dungeon,
               int hudRight, int hudBottom) {
        paint(g, world, self, now, dungeon, hudRight, hudBottom, true);
    }

    void paint(Graphics2D g, GameSnapshot world, String self, long now, MvpDungeonView dungeon,
               int hudRight, int hudBottom, boolean effectsVisible) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        MvpRoomGrid.Size room = MvpRoomGrid.sizeOf(world);
        MvpRoomTemplate template = dungeon == null ? MvpRoomTemplate.OPEN : dungeon.currentRoom().template();
        MvpRoomArt roomArt = room.equals(MvpRoomGrid.DUNGEON) ? sprites.roomArt() : null;
        if (roomArt == null) { paintFloor(g, room); }
        else if (sprites.doorArt() != null) { roomArt.paintFloor(g, template); }
        else { roomArt.paintBackground(g, template); }
        sprites.pitArt().paint(g, template);
        if (effectsVisible) { paintPaperEffects(g, world, now, true); }
        if (dungeon != null) {
            if (sprites.doorArt() != null) { sprites.doorArt().paintWalls(g, room); }
            paintBlocks(g, dungeon.currentRoom().template(), roomArt);
            paintDoors(g, dungeon, room, roomArt, now);
        }
        DungeonLayout.Kind roomKind = dungeon == null ? DungeonLayout.Kind.NORMAL : dungeon.currentRoom().kind();
        boolean bossRoom = roomKind == DungeonLayout.Kind.BOSS;
        if (world == null) { overlay(g, room, "게임 대기 중", "두 플레이어가 준비하면 시작합니다."); return; }
        if (dungeon != null && dungeon.currentRoom().kind() == DungeonLayout.Kind.SHOP
                && world.players().stream().anyMatch(p -> p.potions() >= 0)) {
            paintPotionStand(g, room.centerX(), room.centerY());
        }
        boolean exitOpen = dungeon != null && dungeon.stageExitOpen(world.phase());
        if (exitOpen || bossRoom && world.phase() == GameSnapshot.Phase.TRANSITION) {
            paintStageExit(g, room, exitOpen ? MvpStageExit.label(world.stageId()) : null);
        }
        if (!world.itemOffers().isEmpty()) { MvpItemArt.offers(g, sprites, world, self, room); }
        for (var monster : world.monsters()) {
            if (monster.kindId().equals(MvpVscodeBossAttack.KIND_ID)) { paintBossGround(g, monster, room); }
            if (monster.kindId().equals(MvpClaudeBossAttack.KIND_ID) && sprites.claudeArt() != null) { sprites.claudeArt().paintGround(g, monster, room); }
        }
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
            if (!bullet.hostile() || bullet.facing() == GameSnapshot.Facing.UP) { paintBullet(g, bullet, world, now); }
        }
        for (var monster : world.monsters()) { paintMonster(g, monster, dungeon, bossRoom, now, world.tick(), room); }
        if (bossRoom && bossDefeat != null) {
            MvpSprites.BossFrame frame = bossDefeat.claude() && sprites.claudeArt() != null
                    ? sprites.claudeArt().death(now - bossDefeat.startedAt()) : sprites.bossDeath(now - bossDefeat.startedAt());
            int feet = bossDefeat.feet();
            shadow(g, bossDefeat.x(), feet);
            paintActor(g, frame.image(), bossDefeat.x(), feet, frame.footY(), BOSS_SPRITE_SCALE);
        }
        for (var bullet : world.bullets()) {
            if (bullet.hostile() && bullet.facing() != GameSnapshot.Facing.UP) { paintBullet(g, bullet, world, now); }
        }
        for (var player : world.players()) {
            boolean local = player.playerId().equals(self);
            Long awayDeadline = awayUntil.get(player.playerId());
            Color color = local ? SELF : OTHER;
            int cx = player.x() + MvpGameRules.PLAYER_SIZE / 2;
            int feet = player.y() + MvpGameRules.PLAYER_SIZE;
            shadow(g, cx, feet);
            g.setColor(color); g.setStroke(new BasicStroke(local ? 2.5f : 1.5f));
            g.drawOval(cx - 19, feet - 8, 38, 13);
            MvpPlayerAnimation.Pose pose = playerPose(player, self, world.phase(), now);
            PlayerOutfit outfit = outfits.getOrDefault(player.playerId(), PlayerOutfit.DEFAULT);
            if (player.hp() > 0 && player.items().contains(MvpItemCatalog.Item.NAMELESS_TEAMMATE.id)) {
                g.setComposite(AlphaComposite.SrcOver.derive(0.4f));
                paintOutfit(g, outfit, new MvpPlayerAnimation.Pose(pose.facing(), pose.walkFrame(), -1),
                        Math.clamp(cx - 30, 8, room.width() - 8), feet, MvpGameRules.ACTOR_SPRITE_SCALE * 0.75);
                g.setComposite(AlphaComposite.SrcOver);
            }
            if (player.shield() > 0 && player.hp() > 0) {
                g.setColor(new Color(119, 216, 222, 180)); g.drawOval(cx - 35, feet - 75, 70, 84);
            }
            Pose damagePose = poses.get(player.playerId());
            long hitAge = damagePose == null || damagePose.hitAt == Long.MIN_VALUE ? -1 : now - damagePose.hitAt;
            var reaction = sprites.playerHit(pose, outfit, hitAge);
            boolean blinking = damagePose != null && damagePose.hitAt != Long.MIN_VALUE && now >= damagePose.hitAt && now < damagePose.hitUntil
                    && reaction == null
                    && (Math.max(0, now - damagePose.hitAt) / 90_000_000L) % 2 == 0;
            if (player.hp() == 0 || awayDeadline != null || blinking) { g.setComposite(AlphaComposite.SrcOver.derive(0.35f)); }
            paintRewardEffects(g, outfit, cx, feet, MvpGameRules.ACTOR_SPRITE_SCALE, now);
            boolean painted = reaction == null ? paintOutfit(g, outfit, pose, cx, feet, MvpGameRules.ACTOR_SPRITE_SCALE)
                    : paintOutfit(g, outfit, pose, reaction.image(), cx, feet, MvpGameRules.ACTOR_SPRITE_SCALE, reaction.hoodX(), reaction.hoodY());
            if (!painted) {
                int size = scaled(MvpGameRules.PLAYER_SIZE, MvpGameRules.ACTOR_SPRITE_SCALE);
                g.setColor(color);
                g.fillRoundRect(cx - size / 2, feet - size, size, size, 12, 12);
            }
            g.setComposite(AlphaComposite.SrcOver);
        }
        if (effectsVisible) { paintPaperEffects(g, world, now, false); }
        MvpRoomArt.paintFences(g, template.fences());
        // 두 캐릭터가 붙어도 이름이 그림이나 상대 이름 뒤에 가려지지 않게 마지막에 표시한다.
        java.awt.Rectangle previousName = null;
        for (var player : world.players()) {
            boolean local = player.playerId().equals(self);
            Long awayDeadline = awayUntil.get(player.playerId());
            int cx = player.x() + MvpGameRules.PLAYER_SIZE / 2;
            int feet = player.y() + MvpGameRules.PLAYER_SIZE;
            PlayerOutfit outfit = outfits.getOrDefault(player.playerId(), PlayerOutfit.DEFAULT);
            String name = name(player.playerId()) + (local ? " 나" : "");
            if (awayDeadline != null) {
                name += " · 연결 끊김 " + Math.max(0, (awayDeadline - now + 999_999_999L) / 1_000_000_000L) + "초";
            }
            previousName = paintPlayerName(g, name, cx, nameBaseline(feet, outfit), room.width(),
                    roomArt != null, previousName, hudRight, hudBottom);
        }
        paintSignals(g, world, room, now);
        if (!bossRoom || bossDefeatMillisRemaining(now) == 0) {
            switch (world.phase()) {
                case FAILED -> overlay(g, room, "과제에 파묻혔습니다", "다시 준비하고 도전하세요.");
                case ABORTED -> overlay(g, room, "경기 종료", "플레이어 이탈 또는 연결 종료로 취소되었습니다.");
                case RUNNING -> {
                    if (world.players().stream().anyMatch(p -> p.playerId().equals(self) && p.hp() == 0)) {
                        overlay(g, room, "쓰러졌습니다", "동료의 플레이를 기다리는 중입니다.");
                    }
                }
            }
        }
        paintChatBubbles(g, world, room.width(), now);
    }

    /** 신호는 3초 동안 표시한다. 집중은 대상 몬스터, 도와줘는 보낸 참가자를 따라간다. */
    private void paintSignals(Graphics2D g, GameSnapshot world, MvpRoomGrid.Size room, long now) {
        signals.removeIf(mark -> now - mark.receivedAt() >= SIGNAL_NANOS);
        if (signals.isEmpty()) { return; }
        var composite = g.getComposite();
        var stroke = g.getStroke();
        g.setFont(sprites.font(11));
        FontMetrics metrics = g.getFontMetrics();
        for (SignalMark mark : signals) {
            TeamSignal signal = mark.signal();
            int x = signal.x();
            int y = signal.y();
            if (signal.targetId() != null) {
                var target = world.monsters().stream().filter(monster -> monster.entityId().equals(signal.targetId())
                        && monster.hp() > 0).findFirst().orElse(null);
                if (target == null) { continue; }
                x = target.x();
                y = target.y();
            } else if (signal.kind() == TeamSignal.Kind.HELP) {
                var sender = world.players().stream().filter(player -> player.playerId().equals(signal.playerId()))
                        .findFirst().orElse(null);
                if (sender != null) {
                    x = sender.x() + MvpGameRules.PLAYER_SIZE / 2;
                    y = sender.y() + MvpGameRules.PLAYER_SIZE / 2;
                }
            }
            long age = now - mark.receivedAt();
            float fade = (float) Math.min(1.0, (SIGNAL_NANOS - age) / (SIGNAL_NANOS / 3.0));
            Color color = switch (signal.kind()) {
                case GATHER -> SIGNAL_GATHER;
                case HELP -> SIGNAL_HELP;
                case FOCUS -> SIGNAL_FOCUS;
            };
            double pulse = (age % SIGNAL_PULSE_NANOS) / (double) SIGNAL_PULSE_NANOS;
            g.setComposite(AlphaComposite.SrcOver.derive(fade * (float) (1 - pulse)));
            g.setColor(color);
            g.setStroke(new BasicStroke(3f));
            int ring = 12 + (int) Math.round(pulse * 26);
            g.drawOval(x - ring, y - ring, ring * 2, ring * 2);
            g.setComposite(AlphaComposite.SrcOver.derive(fade));
            g.setStroke(new BasicStroke(2.5f));
            if (signal.kind() == TeamSignal.Kind.FOCUS) {
                g.drawOval(x - 13, y - 13, 26, 26);
                g.drawLine(x - 19, y, x - 8, y); g.drawLine(x + 8, y, x + 19, y);
                g.drawLine(x, y - 19, x, y - 8); g.drawLine(x, y + 8, x, y + 19);
            } else {
                g.fillOval(x - 5, y - 5, 10, 10);
            }
            String label = name(signal.playerId()) + " " + signal.kind().label;
            int width = metrics.stringWidth(label) + 14;
            int left = Math.max(ROOM_BORDER, Math.min(room.width() - ROOM_BORDER - width, x - width / 2));
            int top = Math.max(ROOM_BORDER, y - 48);
            g.setColor(new Color(19, 31, 35, 225));
            g.fillRoundRect(left, top, width, 19, 6, 6);
            g.setColor(color);
            g.drawRoundRect(left, top, width, 19, 6, 6);
            g.drawString(label, left + 7, top + 14);
        }
        g.setComposite(composite);
        g.setStroke(stroke);
    }

    // 공개 스냅샷의 플레이어와 몬스터 충돌 범위를 표시한다.
    static void paintHitboxes(Graphics2D graphics, GameSnapshot world) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            for (var player : world.players()) {
                if (player.hp() > 0) {
                    hitbox(g, player.x(), player.y(), MvpGameRules.PLAYER_SIZE, Color.CYAN);
                }
            }
            for (var monster : world.monsters()) {
                if (monster.hp() > 0) {
                    int radius = (int) Math.round(MvpGameRules.monsterHitRadius(monster.kindId()));
                    hitbox(g, monster.x() - radius, monster.y() - radius, 2 * radius, Color.ORANGE);
                }
            }
        } finally { g.dispose(); }
    }

    // 전장에 색을 구분한 충돌 범위 테두리를 그린다.
    private static void hitbox(Graphics2D g, int left, int top, int size, Color colour) {
        g.setStroke(HITBOX_OUTLINE);
        g.setColor(INK);
        g.drawRect(left, top, size, size);
        g.setStroke(HITBOX_LINE);
        g.setColor(colour);
        g.drawRect(left, top, size, size);
    }

    // 보스방의 계단과 현재 상호작용 문구를 그린다.
    private void paintStageExit(Graphics2D g, MvpRoomGrid.Size room, String label) {
        int size = MvpStageExit.SIZE;
        int left = MvpStageExit.centerX(room) - size / 2;
        int top = MvpStageExit.centerY(room) - size / 2;
        Object antialias = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(new Color(15, 13, 21, 150));
        g.fillRect(left + 4, top + 5, size, size);
        g.setColor(new Color(187, 145, 72));
        g.fillRect(left, top, size, size);
        g.setColor(new Color(45, 35, 39));
        g.fillRect(left + 3, top + 3, size - 6, size - 6);
        g.setColor(new Color(16, 15, 24));
        g.fillRect(left + 7, top + 7, size - 14, size - 14);
        for (int step = 0; step < 5; step++) {
            int inset = 8 + step * 3;
            int y = top + 8 + step * 7;
            g.setColor(new Color(125 - step * 13, 112 - step * 12, 107 - step * 11));
            g.fillRect(left + inset, y, size - inset * 2, 5);
            g.setColor(new Color(153 - step * 14, 137 - step * 13, 120 - step * 12));
            g.fillRect(left + inset, y, size - inset * 2, 1);
        }
        g.setColor(new Color(250, 220, 136));
        g.fillRect(left + size / 2 - 2, top + size - 11, 4, 5);
        g.fillRect(left + size / 2 - 5, top + size - 8, 10, 2);
        g.fillRect(left + size / 2 - 3, top + size - 6, 6, 2);
        if (label != null) {
            g.setFont(sprites.font(12));
            int labelWidth = g.getFontMetrics().stringWidth(label) + 16;
            g.setColor(new Color(34, 28, 34, 235));
            g.fillRect(MvpStageExit.centerX(room) - labelWidth / 2, top - 25, labelWidth, 20);
            g.setColor(new Color(250, 220, 136));
            centered(g, label, MvpStageExit.centerX(room), top - 10);
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, antialias);
    }

    // 시간이 지난 말풍선을 지우고 남은 말풍선을 배치해 그린다.
    private void paintChatBubbles(Graphics2D g, GameSnapshot world, int roomWidth, long now) {
        chatBubbles.values().removeIf(bubble -> now - bubble.receivedAt() >= CHAT_BUBBLE_NANOS);
        if (chatBubbles.isEmpty()) { return; }
        g.setFont(sprites.font(14));
        var layouts = new ArrayList<ChatBubbleLayout>(2);
        for (GameSnapshot.Player player : world.players()) {
            ChatBubble bubble = chatBubbles.get(player.playerId());
            if (bubble != null) { layouts.add(layoutChatBubble(g.getFontMetrics(), player, bubble.text(), roomWidth)); }
        }
        if (layouts.size() == 2) { separateChatBubbles(layouts.getFirst(), layouts.getLast(), roomWidth); }
        for (ChatBubbleLayout layout : layouts) { paintChatBubble(g, layout); }
    }

    // 채팅 문구와 캐릭터 위치로 말풍선의 크기와 위치를 정한다.
    private ChatBubbleLayout layoutChatBubble(FontMetrics metrics, GameSnapshot.Player player,
            String text, int roomWidth) {
        int textWidth = Math.min(CHAT_BUBBLE_TEXT_WIDTH, roomWidth / 2 - 24);
        var lines = new ArrayList<String>(CHAT_BUBBLE_LINES);
        String rest = text;
        for (int row = 0; row < CHAT_BUBBLE_LINES && !rest.isEmpty(); row++) {
            if (row == CHAT_BUBBLE_LINES - 1) {
                lines.add(fitChatLine(metrics, rest, textWidth));
                break;
            }
            int end = fittingChatPrefix(metrics, rest, textWidth);
            lines.add(rest.substring(0, end));
            rest = rest.substring(end).stripLeading();
        }
        int width = lines.stream().mapToInt(metrics::stringWidth).max().orElse(0) + 16;
        int height = metrics.getHeight() * lines.size() + 8;
        int center = player.x() + MvpGameRules.PLAYER_SIZE / 2;
        int feet = player.y() + MvpGameRules.PLAYER_SIZE;
        int left = Math.clamp(center - width / 2, 4, roomWidth - width - 4);
        int bottom = nameBaseline(feet, outfits.getOrDefault(player.playerId(), PlayerOutfit.DEFAULT)) - 16;
        return new ChatBubbleLayout(lines, center, new Rectangle(left, Math.max(3 - MvpDoorArt.VIEW_MARGIN, bottom - height), width, height));
    }

    // 두 말풍선이 겹치면 읽기 쉽게 배치를 조정한다.
    private static void separateChatBubbles(ChatBubbleLayout first, ChatBubbleLayout second, int roomWidth) {
        Rectangle left = first.bounds();
        Rectangle right = second.bounds();
        if (!left.intersects(right)) { return; }
        if (first.center() > second.center()) {
            left = second.bounds();
            right = first.bounds();
        }
        int divider = Math.clamp((first.center() + second.center()) / 2, left.width + 8, roomWidth - right.width - 8);
        left.x = Math.min(left.x, divider - left.width - 4);
        right.x = Math.max(right.x, divider + 4);
    }

    // 계산된 위치에 말풍선 테두리와 채팅을 그린다.
    private static void paintChatBubble(Graphics2D g, ChatBubbleLayout layout) {
        Rectangle box = layout.bounds();
        FontMetrics metrics = g.getFontMetrics();
        int bottom = box.y + box.height;
        int tail = Math.clamp(layout.center(), box.x + 8, box.x + box.width - 8);
        g.setColor(LABEL_LIGHT);
        g.fillRoundRect(box.x, box.y, box.width, box.height, 10, 10);
        g.fillPolygon(new int[] {tail - 5, tail + 5, layout.center()},
                new int[] {bottom - 2, bottom - 2, bottom + 6}, 3);
        g.setColor(INK);
        int y = box.y + 4 + metrics.getAscent();
        for (String line : layout.lines()) {
            g.drawString(line, box.x + 8, y);
            y += metrics.getHeight();
        }
    }

    // 길이가 넘치는 채팅 한 줄을 잘라 말줄임표를 붙인다.
    static String fitChatLine(FontMetrics metrics, String text, int width) {
        if (metrics.stringWidth(text) <= width) { return text; }
        String ellipsis = "…";
        if (metrics.stringWidth(ellipsis) > width) { return ""; }
        int end = fittingChatPrefix(metrics, text, width - metrics.stringWidth(ellipsis));
        return text.substring(0, end).stripTrailing() + ellipsis;
    }

    // 지정한 폭에 들어가는 채팅의 문자 개수를 구한다.
    private static int fittingChatPrefix(FontMetrics metrics, String text, int width) {
        int start = 0;
        int end = text.codePointCount(0, text.length());
        while (start < end) {
            int middle = (start + end + 1) / 2;
            int offset = text.offsetByCodePoints(0, middle);
            if (metrics.stringWidth(text.substring(0, offset)) <= width) { start = middle; }
            else { end = middle - 1; }
        }
        return text.offsetByCodePoints(0, start);
    }

    // 상점의 물약 진열대와 구매 안내를 그린다.
    private void paintPotionStand(Graphics2D g, int x, int y) {
        g.setColor(new Color(36, 34, 49)); g.fillRect(x - 62, y - 42, 124, 80);
        g.setColor(new Color(127, 110, 132)); g.drawRect(x - 62, y - 42, 124, 80);
        g.setColor(new Color(204, 151, 101)); g.fillRect(x - 5, y - 36, 10, 5);
        g.setColor(new Color(226, 219, 209));
        g.fillRect(x - 6, y - 31, 12, 8); g.fillRoundRect(x - 12, y - 25, 24, 21, 8, 8);
        g.setColor(new Color(193, 53, 74)); g.fillRoundRect(x - 10, y - 20, 20, 14, 6, 6);
        g.setColor(new Color(255, 222, 214)); g.fillRect(x - 6, y - 22, 3, 7);
        g.setFont(sprites.font(14)); g.setColor(LABEL_LIGHT);
        centered(g, "회복 포션", x, y + 13);
        g.setFont(sprites.font(12)); g.setColor(new Color(250, 206, 110));
        centered(g, MvpGameModule.HEAL_PRICE + " G  ·  체력 +" + MvpGameModule.SHOP_HEAL, x, y + 30);
    }

    // 전장 크기에 맞춰 기본 바닥을 그린다.
    private static void paintFloor(Graphics2D g, MvpRoomGrid.Size room) {
        g.setColor(new Color(55, 74, 70));
        g.fillRect(0, 0, room.width(), room.height());
        int left = ROOM_BORDER;
        int top = ROOM_BORDER;
        int right = room.width() - ROOM_BORDER;
        int bottom = room.height() - ROOM_BORDER;
        g.setColor(new Color(210, 201, 176));
        g.fillRect(left, top, right - left, bottom - top);

        // 타일형 방에서는 배치 좌표 (0, 0)과 바닥 패턴의 기준점을 공유한다.
        boolean tiled = room.equals(MvpRoomGrid.DUNGEON);
        int tileSize = tiled ? MvpRoomGrid.TILE_SIZE : 40;
        int start = tiled ? 0 : ROOM_BORDER;
        for (int y = start, row = 0; y < bottom; y += tileSize, row++) {
            for (int x = start, column = 0; x < right; x += tileSize, column++) {
                int tileX = Math.max(left, x);
                int tileY = Math.max(top, y);
                g.setColor((column + row) % 2 == 0 ? new Color(216, 208, 185) : new Color(209, 200, 175));
                g.fillRect(tileX, tileY, Math.min(x + tileSize - 1, right) - tileX,
                        Math.min(y + tileSize - 1, bottom) - tileY);
            }
        }
    }

    // 왕관을 고려해 캐릭터 머리 위의 이름 높이를 계산한다.
    private static int nameBaseline(int feet, PlayerOutfit outfit) {
        return feet - scaled(outfit.crown() ? 65 : 59, MvpGameRules.ACTOR_SPRITE_SCALE);
    }

    // 전장 경계, 다른 이름과 HUD를 고려해 플레이어 이름을 그린다.
    private java.awt.Rectangle paintPlayerName(Graphics2D g, String name, int x, int y, int roomWidth,
                                               boolean darkFloor, java.awt.Rectangle previous, int hudRight, int hudBottom) {
        g.setFont(sprites.font(10));
        var metrics = g.getFontMetrics();
        int inset = Math.clamp(hudRight, 2, roomWidth / 2);
        int width = Math.min(metrics.stringWidth(name), roomWidth - inset - 2);
        int top = Math.max(2, y - metrics.getAscent());
        int left = Math.clamp(x - width / 2, top < hudBottom ? inset : 2, roomWidth - width - 2);
        var bounds = new java.awt.Rectangle(left, top, width, metrics.getHeight() + 1);
        if (previous != null && previous.intersects(bounds)) {
            int above = previous.y - bounds.height;
            bounds.y = above >= 2 ? above : previous.y + previous.height;
            if (bounds.y < hudBottom) { bounds.x = Math.max(left, inset); }
        }
        left = bounds.x;
        int baseline = bounds.y + metrics.getAscent();
        g.setColor(INK);
        if (darkFloor || bounds.y < ROOM_BORDER || left < ROOM_BORDER || left + width > roomWidth - ROOM_BORDER) {
            MvpNameText.draw(g, name, left + 1, baseline + 1, width);
            g.setColor(LABEL_LIGHT);
        }
        MvpNameText.draw(g, name, left, baseline, width);
        return bounds;
    }

    // 발사체 소유자와 외형에 맞는 스프라이트를 그린다.
    private void paintBullet(Graphics2D g, GameSnapshot.Bullet bullet, GameSnapshot world, long now) {
        boolean claudeShot = bullet.hostile() && world.monsters().stream().anyMatch(monster ->
                monster.entityId().equals(bullet.ownerId()) && monster.kindId().equals(MvpClaudeBossAttack.KIND_ID));
        if (claudeShot && sprites.claudeArt() != null) {
            int width = MvpClaudeBossAttack.PAPER_WIDTH, height = MvpClaudeBossAttack.PAPER_HEIGHT;
            g.drawImage(sprites.claudeArt().projectile(), bullet.x() - width / 2, bullet.y() - height / 2, width, height, null);
            return;
        }
        boolean bossShot = bullet.hostile() && world.monsters().stream().anyMatch(monster ->
                monster.entityId().equals(bullet.ownerId()) && monster.kindId().equals(MvpVscodeBossAttack.KIND_ID));
        BufferedImage image = bossShot ? (sprites.vscodeArt() == null ? null : sprites.vscodeArt().projectile())
                : bullet.hostile() ? sprites.nyangSpit(bullet.facing())
                : projectile(bullet.entityId(), now, outfits.getOrDefault(bullet.ownerPlayerId(), PlayerOutfit.DEFAULT).rewards().goldenPaper());
        int size = bossShot ? MvpVscodeBossAttack.SHOT_SIZE : bullet.hostile() ? MvpNyangAttack.SHOT_SIZE : 16;
        if (image != null) { g.drawImage(image, bullet.x() - size / 2, bullet.y() - size / 2, size, size, null); }
        else {
            g.setColor(bossShot ? new Color(236, 81, 85) : bullet.hostile() ? new Color(142, 178, 84) : new Color(255, 228, 126));
            int radius = bossShot ? (int) MvpVscodeBossAttack.SHOT_RADIUS : 3;
            g.fillOval(bullet.x() - radius, bullet.y() - radius, radius * 2, radius * 2);
        }
    }

    // 적 종류와 현재 전투 자세에 맞춰 몬스터를 그린다.
    private void paintMonster(Graphics2D g, GameSnapshot.Monster monster, MvpDungeonView dungeon, boolean bossRoom, long now, long tick, MvpRoomGrid.Size room) {
        Pose pose = poses.getOrDefault(monster.entityId(), new Pose(now));
        int feet = monster.y() + monsterFeetOffset(monster);
        shadow(g, monster.x(), feet);
        MvpSprites.BossFrame boss = null;
        boolean vscode = monster.kindId().equals(MvpVscodeBossAttack.KIND_ID);
        boolean claude = monster.kindId().equals(MvpClaudeBossAttack.KIND_ID);
        if (claude && sprites.claudeArt() != null) {
            sprites.claudeArt().paintOrbit(g, monster, tick, false);
            boss = sprites.claudeArt().body(monster, now < pose.walkUntil, pose.direction, tick,
                    pose.hitAt == Long.MIN_VALUE ? -1 : now - pose.hitAt);
        } else if (bossRoom || vscode) {
            if (vscode && sprites.vscodeArt() != null) { boss = sprites.vscodeArt().body(monster.attack()); }
            if (boss == null && pose.hitAt != Long.MIN_VALUE) { boss = sprites.bossHit(now - pose.hitAt); }
            if (boss == null) { boss = sprites.boss(now < pose.walkUntil, now - pose.walkStartedAt); }
        }
        if (boss != null) {
            paintActor(g, boss.image(), monster.x(), feet, boss.footY(), BOSS_SPRITE_SCALE);
            if (vscode && sprites.vscodeArt() != null) { sprites.vscodeArt().paintImpact(g, monster); }
            if (claude && sprites.claudeArt() != null) {
                sprites.claudeArt().paintEffects(g, monster, room);
                sprites.claudeArt().paintOrbit(g, monster, tick, true);
            }
        } else {
            BufferedImage image = monsterImage(monster, dungeon, pose, now);
            if (image != null) {
                paintActor(g, image, monster.x(), feet, MvpGameRules.MONSTER_SPRITE_FOOT_Y, MvpGameRules.ACTOR_SPRITE_SCALE);
            } else {
                int size = scaled(28, MvpGameRules.ACTOR_SPRITE_SCALE);
                g.setColor(new Color(188, 75, 74));
                g.fillOval(monster.x() - size / 2, feet - size, size, size);
            }
        }
        if (!vscode && !claude) { health(g, monster.x() - 18, monster.y() + 20, 36, monster.hp(), monster.maxHp(), new Color(181, 68, 66)); }
    }

    // 몬스터 종류별로 발 위치의 세로 보정값을 구한다.
    private static int monsterFeetOffset(GameSnapshot.Monster monster) {
        if (monster.kindId().equals(MvpClaudeBossAttack.KIND_ID)) { return (int) MvpClaudeBossAttack.FEET_OFFSET; }
        return monster.kindId().equals(MvpVscodeBossAttack.KIND_ID)
                ? (int) Math.round(MvpVscodeBossAttack.FEET_OFFSET) : MvpGameRules.MONSTER_FEET_OFFSET;
    }

    // 보스 공격의 바닥 범위와 경고 효과를 그린다.
    private void paintBossGround(Graphics2D g, GameSnapshot.Monster monster, MvpRoomGrid.Size room) {
        if (sprites.vscodeArt() != null) { sprites.vscodeArt().paintGround(g, monster, room); return; }
        Graphics2D fallback = (Graphics2D) g.create();
        try {
            fallback.clipRect(0, 0, room.width(), room.height());
            for (var area : MvpVscodeBossAttack.ground(monster.attack(), monster.x(), monster.y())) {
                fallback.setColor(area.damaging() ? new Color(242, 78, 74, 190) : new Color(232, 97, 90, 130));
                if (area.effect() == MvpVscodeBossAttack.Effect.SLAM_WARNING || area.effect() == MvpVscodeBossAttack.Effect.SLAM_WAVE) {
                    int radius = (int) (24 * BOSS_SPRITE_SCALE);
                    fallback.drawOval((int) area.x() - radius, (int) area.y() - radius, radius * 2, radius * 2);
                } else {
                    fallback.drawRect((int) (area.x() - 77 * BOSS_SPRITE_SCALE), (int) area.y(),
                            (int) (154 * BOSS_SPRITE_SCALE), (int) (56 * BOSS_SPRITE_SCALE));
                }
            }
        } finally { fallback.dispose(); }
    }

    // 엔딩 컷씬에서 플레이어를 현재 걸음과 외형으로 그린다.
    void paintEndingPlayer(Graphics2D g, String id, int x, int feet, double scale, int step, long now) {
        PlayerOutfit outfit = outfits.getOrDefault(id, PlayerOutfit.DEFAULT);
        var pose = new MvpPlayerAnimation.Pose(MvpPlayerAnimation.Facing.DOWN, step, -1);
        paintRewardEffects(g, outfit, x, feet, scale, now);
        paintOutfit(g, outfit, pose, x, feet, scale);
    }

    // 지정한 앞뒤 방향에서 부기의 외형 미리보기를 그린다.
    void paintOutfitPreview(Graphics2D g, PlayerOutfit outfit, boolean rear, int x, int feet, double scale) {
        var facing = rear ? MvpPlayerAnimation.Facing.UP : MvpPlayerAnimation.Facing.DOWN;
        var pose = new MvpPlayerAnimation.Pose(facing, -1, -1);
        paintRewardEffects(g, outfit, x, feet, scale, 0);
        paintOutfit(g, outfit, pose, sprites.preview(pose, outfit), x, feet, scale);
        if (!rear && outfit.rewards().goldenPaper()) {
            BufferedImage paper = sprites.paper(0, true);
            if (paper != null) { paintActor(g, paper, x + scaled(28, scale), feet, 40, scale); }
        }
    }

    // 장착한 보상에 맞춰 몸 주변의 표식과 특수 효과를 그린다.
    private static void paintRewardEffects(Graphics2D g, PlayerOutfit outfit, int x, int feet, double scale, long now) {
        int beat = (int) Math.floorMod(now / 180_000_000L, 4L);
        MvpDiscoveryMark.paint(g, outfit.mark(), x - scaled(26, scale),
                feet - scaled(45 + Math.min(beat, 4-beat), scale), scale);
        if (outfit.rewards().violetAura()) {
            g.setColor(AURA_HALO);
            g.fillOval(x - scaled(29, scale), feet - scaled(51, scale), scaled(58, scale), scaled(54, scale));
            paintSparkle(g, AURA_SPARK, x - scaled(24, scale), feet - scaled(40 + beat * 2, scale), scale);
            paintSparkle(g, AURA_SPARK, x + scaled(24, scale), feet - scaled(18 + beat * 2, scale), scale);
        }
        if (outfit.rewards().starSteps()) {
            paintSparkle(g, STEP_SPARK, x - scaled(13 + beat, scale), feet - scaled(1, scale), scale);
            paintSparkle(g, STEP_SPARK, x + scaled(13 + beat, scale), feet - scaled(4, scale), scale);
        }
    }

    // 보상 외형에 쓰는 작은 반짝임 스프라이트를 만든다.
    private static BufferedImage sparkleSprite(int colour) {
        var image = new BufferedImage(3, 3, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 3; i++) {
            image.setRGB(i, 1, colour);
            image.setRGB(1, i, colour);
        }
        return image;
    }

    // 반짝임 그림을 지정한 위치와 배율로 그린다.
    private static void paintSparkle(Graphics2D g, BufferedImage sparkle, int x, int y, double scale) {
        int size = Math.max(1, scaled(1, scale));
        g.drawImage(sparkle, x - size, y - size, size * 3, size * 3, null);
    }

    // 플레이어의 자세와 외형으로 그릴 이미지를 찾아 그린다.
    private boolean paintOutfit(Graphics2D g, PlayerOutfit outfit, MvpPlayerAnimation.Pose pose, int x, int feet, double scale) {
        return paintOutfit(g, outfit, pose, sprites.player(pose, outfit), x, feet, scale);
    }

    // 몸체 스프라이트와 장착한 왕관을 그린다.
    private boolean paintOutfit(Graphics2D g, PlayerOutfit outfit, MvpPlayerAnimation.Pose pose, BufferedImage image,
            int x, int feet, double scale) {
        return paintOutfit(g, outfit, pose, image, x, feet, scale, 0, 0);
    }

    // 피격 중 왕관도 후드의 이동량을 따라가며 발 기준점은 유지한다.
    private boolean paintOutfit(Graphics2D g, PlayerOutfit outfit, MvpPlayerAnimation.Pose pose, BufferedImage image,
            int x, int feet, double scale, int hoodX, int hoodY) {
        if (image == null) { return false; }
        paintActor(g, image, x, feet, PLAYER_SPRITE_FOOT_Y, scale);
        if (outfit.crown()) {
            BufferedImage crown = sprites.crown(pose.facing());
            if (crown != null) {
                int anchor = switch (pose.facing()) { case LEFT -> 34; case UP -> 33; default -> 32; };
                int bob = pose.walkFrame() < 0 ? 0 : pose.walkFrame() % 2;
                paintActor(g, crown, x + scaled(anchor - 32 + hoodX, scale), feet + scaled(hoodY, scale), PLAYER_SPRITE_FOOT_Y - (5 + bob) + 6, scale);
            }
        }
        return true;
    }

    // 캐릭터 발 위치를 기준으로 스프라이트를 배치해 그린다.
    private static void paintActor(Graphics2D g, BufferedImage image, int x, int feet, int footY, double scale) {
        int width = scaled(image.getWidth(), scale);
        int height = scaled(image.getHeight(), scale);
        g.drawImage(image, x - width / 2, feet - scaled(footY, scale), width, height, null);
    }

    // 원본 픽셀 크기를 화면 배율에 맞춰 반올림한다.
    private static int scaled(int pixels, double scale) { return (int) Math.round(pixels * scale); }

    // 몬스터 종류와 움직임, 공격 진행에 맞는 이미지를 구한다.
    private BufferedImage monsterImage(GameSnapshot.Monster monster, MvpDungeonView dungeon, Pose pose, long now) {
        String kind = monster.kindId();
        String direction = MvpSprites.facingKey(pose.direction);
        if (kind.equals(MvpNyangAttack.KIND_ID)) {
            if (monster.attack() != null) { return sprites.nyangAttack(monster.attack()); }
            return now < pose.walkUntil ? sprites.monster(kind, direction, now - pose.walkStartedAt)
                    : sprites.nyangIdle(direction);
        }
        String appearance = switch (kind) {
            case MvpGameRules.CHICKEN, MvpSangchiMovement.KIND_ID -> kind;
            default -> MvpSprites.appearance(dungeon);
        };
        return sprites.monster(appearance, direction, now - pose.bornAt);
    }

    // 방 템플릿의 장애물을 그린다.
    private static void paintBlocks(Graphics2D g, MvpRoomTemplate template, MvpRoomArt roomArt) {
        if (roomArt != null) {
            roomArt.paintBlocks(g, template.walls());
            return;
        }
        for (var block : template.walls()) {
            g.setColor(new Color(65, 54, 45, 65));
            g.fillRect(block.x() + 4, block.y() + 5, block.width(), block.height());
            g.setColor(new Color(103, 88, 74));
            g.fillRect(block.x(), block.y(), block.width(), block.height());
            g.setColor(new Color(157, 140, 119));
            g.fillRect(block.x() + 2, block.y() + 2, block.width() - 4, block.height() - 8);
        }
    }

    // 연결된 각 문을 열림 상태와 방향에 맞춰 그린다.
    private void paintDoors(Graphics2D g, MvpDungeonView dungeon, MvpRoomGrid.Size room, MvpRoomArt roomArt, long now) {
        int doorSpan = (MvpDungeonMap.DOOR_HALF_WIDTH + 4) * 2;
        for (MvpDungeonView.Door door : dungeon.doors()) {
            if (sprites.doorArt() != null) {
                DoorMotion motion = doorMotions.get(door.direction());
                if (motion == null) { motion = new DoorMotion(door.open(), Long.MIN_VALUE); }
                else if (motion.open() != door.open()) { motion = new DoorMotion(door.open(), now); }
                doorMotions.put(door.direction(), motion);
                MvpDoorArt.State state = !door.open() ? MvpDoorArt.State.CLOSED
                        : motion.changedAt() == Long.MIN_VALUE ? MvpDoorArt.State.OPEN
                        : MvpDoorArt.openingFrame(Math.max(0, now - motion.changedAt()));
                DungeonLayout.Kind kind = MvpDoorArt.kind(dungeon.currentRoom(), dungeon.room(door.targetRoomId()));
                sprites.doorArt().paintDoor(g, room, kind, door.direction(), state);
                continue;
            }
            boolean horizontal = door.direction().dx != 0;
            int x = horizontal ? (door.direction().dx < 0 ? 0 : room.width() - DOOR_DEPTH) : room.centerX() - doorSpan / 2;
            int y = horizontal ? room.centerY() - doorSpan / 2 : (door.direction().dy < 0 ? 0 : room.height() - DOOR_DEPTH);
            int width = horizontal ? DOOR_DEPTH : doorSpan;
            int height = horizontal ? doorSpan : DOOR_DEPTH;
            if (roomArt != null && door.direction() == MvpDungeonMap.Direction.UP) {
                roomArt.paintNorthDoorway(g, x, width);
            }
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

    // 화면 한쪽에 현재 던전의 작은 지도를 그린다.
    void paintCompactMap(Graphics2D g, MvpDungeonView dungeon, int stage, long now) {
        if (sprites.mapArt() != null) {
            sprites.mapArt().paint(g, dungeon, stage, now, 0, 0, false);
            return;
        }
        int minX = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapX).min().orElseThrow();
        int maxX = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapX).max().orElseThrow();
        int minY = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapY).min().orElseThrow();
        int maxY = dungeon.rooms().stream().mapToInt(MvpDungeonView.Room::mapY).max().orElseThrow();
        int cellWidth = 21, cellHeight = 16, stepX = 28, stepY = 23;
        int mapWidth = (maxX - minX) * stepX + cellWidth;
        int mapHeight = (maxY - minY) * stepY + cellHeight;
        int left = (MvpMapArt.COMPACT_WIDTH - mapWidth) / 2;
        int top = (MvpMapArt.COMPACT_HEIGHT - mapHeight + 20) / 2;
        g.setColor(new Color(29, 42, 39, 215));
        g.fillRoundRect(left - 8, top - 26, mapWidth + 16, mapHeight + 34, 5, 5);
        g.setFont(sprites.font(9)); g.setColor(new Color(237, 229, 197));
        g.drawString("MAP " + dungeon.rooms().size(), left, top - 9);
        g.setStroke(new BasicStroke(2));
        g.setColor(new Color(126, 131, 104));
        for (MvpDungeonView.Room room : dungeon.rooms()) {
            for (String target : room.exits().values()) {
                if (room.id().compareTo(target) >= 0) { continue; }
                MvpDungeonView.Room next = dungeon.room(target);
                g.drawLine(left + (room.mapX() - minX) * stepX + cellWidth / 2,
                        top + (room.mapY() - minY) * stepY + cellHeight / 2,
                        left + (next.mapX() - minX) * stepX + cellWidth / 2,
                        top + (next.mapY() - minY) * stepY + cellHeight / 2);
            }
        }
        for (MvpDungeonView.Room room : dungeon.rooms()) {
            int x = left + (room.mapX() - minX) * stepX;
            int y = top + (room.mapY() - minY) * stepY;
            boolean current = room.id().equals(dungeon.currentRoomId());
            g.setColor(current ? SELF : room.cleared() ? new Color(109, 144, 99)
                    : room.visited() ? new Color(176, 146, 107) : new Color(72, 82, 72));
            g.fillRect(x, y, cellWidth, cellHeight);
            g.setStroke(new BasicStroke(current ? 2 : 1));
            g.setColor(!room.visited() ? new Color(227, 222, 192) : switch (room.kind()) {
                case GOLD, BOSS -> new Color(255, 202, 106);
                case SHOP -> new Color(215, 188, 241);
                default -> new Color(227, 222, 192);
            });
            g.drawRect(x, y, cellWidth, cellHeight);
            String marker = !room.visited() ? "?" : switch (room.kind()) {
                case START -> "S";
                case NORMAL -> room.id().substring(room.id().length() - 1);
                case SHOP -> "상";
                case GOLD -> "황";
                case BOSS -> "B";
            };
            centered(g, marker, x + cellWidth / 2, y + 12);
        }
    }

    // 전장 위에 제목과 안내 문구가 있는 결과 패널을 그린다.
    private void overlay(Graphics2D g, MvpRoomGrid.Size room, String title, String message) {
        g.setColor(new Color(19, 31, 35, 210)); g.fillRoundRect(room.centerX() - 230, room.centerY() - 49, 460, 98, 8, 8);
        g.setFont(sprites.font(22)); g.setColor(new Color(255, 236, 178)); centered(g, title, room.centerX(), room.centerY() - 8);
        g.setFont(sprites.font(12)); g.setColor(new Color(226, 232, 222)); centered(g, message, room.centerX(), room.centerY() + 24);
    }

    // 캐릭터 아래에 타원형 바닥 그림자를 그린다.
    private static void shadow(Graphics2D g, int x, int y) {
        g.setColor(new Color(40, 48, 37, 45)); g.fillOval(x - 19, y - 5, 38, 12);
    }

    // 남은 체력의 비율을 체력 막대로 그린다.
    private static void health(Graphics2D g, int x, int y, int width, int hp, int maxHp, Color color) {
        g.setColor(new Color(63, 67, 58)); g.fillRect(x - 1, y - 1, width + 2, 6);
        g.setColor(new Color(226, 221, 201)); g.fillRect(x, y, width, 4);
        g.setColor(color); g.fillRect(x, y, (int) ((long) width * hp / maxHp), 4);
    }

    // 문자열을 지정한 가로 중심에 맞춰 그린다.
    private static void centered(Graphics2D g, String text, int x, int baseline) {
        g.drawString(text, x - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    private record BossDefeat(int x, int feet, long startedAt, boolean claude) { }
    private record DoorMotion(boolean open, long changedAt) { }
    private record ChatBubble(String text, long receivedAt) { }
    private record SignalMark(TeamSignal signal, long receivedAt) { }
    private record ChatBubbleLayout(List<String> lines, int center, Rectangle bounds) { }

    private static final class Pose {
        private final MvpPlayerAnimation animation = new MvpPlayerAnimation();
        private final long bornAt;
        private GameSnapshot.Facing direction = GameSnapshot.Facing.DOWN;
        private long walkUntil;
        private long walkStartedAt;
        private long hitAt = Long.MIN_VALUE;
        private long hitUntil;
        private int dx;
        private int dy;
        private double walkDx;
        private double walkDy;

        // 개체 생성 시간으로 화면 자세와 걷기 상태를 초기화한다.
        private Pose(long now) { bornAt = now; walkUntil = now; }

        // 플레이어의 이동 벡터로 걷기 방향과 지속 시간을 갱신한다.
        private void movePlayer(int dx, int dy, boolean local, long now) {
            if (dx == 0 && dy == 0) {
                if (local) { walkUntil = now; }
                return;
            }
            trackWalk(now);
            this.dx = dx;
            this.dy = dy;
            if (!local) { animation.movement(dx, dy, now); }
        }

        // 몬스터의 이동 벡터로 화면에 그릴 방향과 걷기 상태를 갱신한다.
        private void moveMonster(int dx, int dy, boolean cardinal, long now) {
            if (dx == 0 && dy == 0) {
                if (now >= walkUntil) { stopMonsterWalk(now); }
                return;
            }
            trackWalk(now);
            // 정수 좌표에서 반올림된 대각선 이동은 한 틱마다 다른 축이 커 보일 수 있다.
            double response = cardinal ? 1.0 : MONSTER_WALK_SMOOTHING;
            walkDx += (dx - walkDx) * response;
            walkDy += (dy - walkDy) * response;
            double horizontal = Math.abs(walkDx);
            double vertical = Math.abs(walkDy);
            boolean sideways = direction == GameSnapshot.Facing.LEFT || direction == GameSnapshot.Facing.RIGHT;
            if (horizontal > vertical * MONSTER_AXIS_SWITCH_RATIO) { sideways = true; }
            else if (vertical > horizontal * MONSTER_AXIS_SWITCH_RATIO) { sideways = false; }
            if (sideways && walkDx != 0) {
                direction = walkDx < 0 ? GameSnapshot.Facing.LEFT : GameSnapshot.Facing.RIGHT;
            } else if (!sideways && walkDy != 0) {
                direction = walkDy < 0 ? GameSnapshot.Facing.UP : GameSnapshot.Facing.DOWN;
            }
        }

        // 걷기 시작 시점과 스냅샷 사이의 걷기 유지 시간을 갱신한다.
        private void trackWalk(long now) {
            if (now >= walkUntil) { walkStartedAt = now; }
            walkUntil = now + WALK_HOLD_NANOS;
        }

        // 몬스터의 걷기 상태와 이동 벡터를 초기화한다.
        private void stopMonsterWalk(long now) {
            walkUntil = now;
            walkDx = 0;
            walkDy = 0;
        }
    }
}
