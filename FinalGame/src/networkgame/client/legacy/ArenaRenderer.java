package networkgame.client.legacy;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import networkgame.client.view.PlayerSpriteRenderer;
import networkgame.game.legacy.GameRules;
import networkgame.game.legacy.WorldSnapshot;
import networkgame.protocol.GameProtocol;

// 서버의 v5 월드 상태를 받아 캐릭터와 투사체 등을 그리는 렌더러다.
public final class ArenaRenderer { // 서버 규칙·입력과 분리한 교체 가능한 게임 그리기 코드
    private ArenaRenderer() { } // 그리기 도우미 객체 생성 방지

    // 배경을 먼저 그리고, 월드 상태가 있으면 아이템·적·총알·플레이어를 차례로 표시한다.
    public static void paint(Graphics2D g, WorldSnapshot world, String localId,
            PlayerSpriteRenderer sprites, long now) { // 읽기 전용 스냅샷과 독립된 캐릭터 애니메이션 표시
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(16, 29, 48));
        g.fillRect(0, 0, GameProtocol.WIDTH, GameProtocol.HEIGHT);
        g.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
        g.setColor(new Color(40, 59, 77));
        for (int x = 24; x < GameProtocol.WIDTH; x += 32) {
            for (int y = 24; y < GameProtocol.HEIGHT; y += 32) { g.fillOval(x, y, 2, 2); }
        }
        if (world == null) {
            g.setColor(Color.LIGHT_GRAY);
            g.drawString("서버에 접속한 뒤 두 명 이상 준비하세요.", 215, 210);
            return;
        }
        for (WorldSnapshot.Item item : world.items()) {
            g.setColor(new Color(74, 222, 128));
            g.fillRoundRect(item.x() - 9, item.y() - 9, 18, 18, 4, 4);
            g.setColor(Color.WHITE); g.setStroke(new BasicStroke(3));
            g.drawLine(item.x() - 5, item.y(), item.x() + 5, item.y());
            g.drawLine(item.x(), item.y() - 5, item.x(), item.y() + 5);
        }
        for (WorldSnapshot.Monster monster : world.monsters()) {
            g.setColor(new Color(248, 113, 113));
            g.fillOval(monster.x() - 14, monster.y() - 14, 28, 28);
            g.setColor(new Color(92, 30, 45));
            g.fillRect(monster.x() - 14, monster.y() - 21, 28, 4);
            g.setColor(Color.WHITE);
            g.fillRect(monster.x() - 14, monster.y() - 21, 28 * monster.hp() / GameRules.MONSTER_HP, 4);
        }
        for (WorldSnapshot.Bullet bullet : world.bullets()) {
            sprites.paintProjectile(g, bullet, now);
        }
        for (WorldSnapshot.Player player : world.players()) {
            boolean self = player.id().equals(localId); // 내 캐릭터 표시 여부
            boolean ghost = world.phase().equals("RUNNING") && (!player.active() || player.hp() == 0); // 사망·관전자 표시
            Color color = ghost ? new Color(100, 116, 139) : self ? new Color(45, 212, 191) : new Color(251, 191, 36); // 캐릭터 색
            int x = player.x(); // 화면 가로 좌표
            int y = player.y(); // 화면 세로 좌표
            sprites.paint(g, player, localId, world.phase(), now);
            g.setColor(color);
            g.drawString(player.id() + (self ? " 나" : "") + (player.ready() ? " 준비" : ""), x - 2, y - 36);
            g.setColor(new Color(51, 65, 85)); g.fillRect(x, y + 33, 28, 4);
            g.setColor(color); g.fillRect(x, y + 33, 28 * player.hp() / GameRules.PLAYER_HP, 4);
        }
        if (!world.phase().equals("RUNNING")) {
            g.setColor(new Color(0, 0, 0, 160)); g.fillRoundRect(160, 175, 400, 70, 12, 12);
            g.setColor(Color.WHITE); g.setFont(new Font("Malgun Gothic", Font.BOLD, 18));
            String title = switch (world.phase()) { // 라운드 결과 안내
                case "WIN" -> "승리 · 모든 웨이브 완료";
                case "LOSE" -> "패배 · 다시 도전하세요";
                default -> "두 명 이상 접속 후 모두 준비";
            };
            g.drawString(title, 205, 204);
            g.setFont(new Font("Malgun Gothic", Font.PLAIN, 12));
            g.drawString("오른쪽 준비 버튼을 누르면 다음 게임을 시작합니다.", 205, 228);
        }
    }
}
