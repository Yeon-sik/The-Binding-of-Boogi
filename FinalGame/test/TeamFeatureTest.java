import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLSocket;
import javax.swing.SwingUtilities;

/**
 * 재접속 유예·빠른 신호·관전을 실제 TLS 서버와 원시 프로토콜로 검사한다.
 * 이전 클라이언트(RESUME·SUBSCRIBE_TEAM 미사용)는 기존 동작을 그대로 받는지도 함께 확인한다.
 */
public final class TeamFeatureTest {
    private static final String PASSWORD = "team-feature-pass";
    private static final String PROTOCOL = System.getProperty("test.team.protocol", RoomCodec.DUNGEON_VERSION);
    /** 50 ms 틱 기준 3초. 재접속은 그 안에, 만료 검사는 그 뒤에 일어난다. */
    private static final long GRACE_TICKS = 60;
    private static int accounts;

    private TeamFeatureTest() { }

    public static void main(String[] args) throws Exception {
        Path work = Path.of(args[0]).toAbsolutePath();
        codec();
        try (Fixture fixture = new Fixture(work.resolve("team-server"))) {
            legacyClientAbortsImmediately(fixture);
            ticketReconnectKeepsTheMatch(fixture);
            loginResumeAndGraceExpiry(fixture);
            fixedSeats(fixture);
            spectatorWatchesWithoutPlaying(fixture);
            clientSessionReconnects(fixture);
        }
        System.out.println("ALL TEAM FEATURE TESTS PASSED: 7 groups, protocol " + PROTOCOL);
    }

    private static void codec() {
        check(RoomCodec.whisperTarget("p1").equals("P1"), "seat targets ignore case");
        check(RoomCodec.whisperTarget("동명이인#abc123yz").equals("#ABC123YZ"), "nickname plus tag");
        rejects(() -> RoomCodec.whisperTarget("동명이인"), "ambiguous nickname");
        var signal = new TeamSignal("P2", TeamSignal.Kind.FOCUS, 400, 200, "M3");
        String frame = RoomCodec.signalFrame("R4", signal);
        check(frame.equals("SIGNAL|R4|P2|FOCUS|400|200|M3"), "signal frame: " + frame);
        check(RoomCodec.signal(frame).equals(signal), "signal round trip");
        check(RoomCodec.signal("SIGNAL|R4|P1|GATHER|54|114|").targetId() == null, "signal without target");
        rejects(() -> RoomCodec.signal("SIGNAL|R4|P1|GATHER|54|9000|"), "signal outside the arena");
        rejects(() -> RoomCodec.signal("SIGNAL|R4|S1|HELP|54|90|"), "spectators never send signals");
        rejects(() -> RoomCodec.signal("SIGNAL|R4|P1|DANCE|54|90|"), "unknown signal kind");
        String presence = RoomCodec.presenceFrame("R4", List.of(new RoomCodec.Away("P1", 45)));
        check(presence.equals("PRESENCE|R4|P1:45"), "presence frame: " + presence);
        check(RoomCodec.presence(presence).equals(List.of(new RoomCodec.Away("P1", 45))), "presence round trip");
        check(RoomCodec.presence("PRESENCE|R4|").isEmpty(), "everyone connected");
        rejects(() -> RoomCodec.presence("PRESENCE|R4|P1:4;P1:3"), "duplicate away player");
        rejects(() -> RoomCodec.presence("PRESENCE|R4|P1:-1"), "negative grace");
        check(RoomCodec.chatSource("S2", true).equals("S2"), "team clients accept spectator chat");
        rejects(() -> RoomCodec.chatSource("S2", false), "older clients never see spectator IDs");
        rejects(() -> RoomCodec.request("RECONNECT|1|not-a-ticket"), "reconnect ticket must be a UUID");
        rejects(() -> RoomCodec.request("SIGNAL|2|R1|"), "signal kind is required");
        System.out.println("[PASS] signal, presence, spectator chat and reconnect request codecs");
    }

    /** RESUME을 보내지 않은 이전 클라이언트의 연결 종료는 지금처럼 즉시 경기를 취소한다. */
    private static void legacyClientAbortsImmediately(Fixture fixture) throws Exception {
        try (Client a = fixture.player(false); Client b = fixture.player(false)) {
            String room = a.create("이전 클라이언트");
            b.join(room);
            a.sync(); b.sync();
            a.ready(); b.ready();
            b.await(() -> b.running());
            a.drop();
            b.await(() -> b.aborted(GameModule.AbortReason.CONNECTION_LOST));
            check(b.framesOf("PRESENCE").isEmpty(), "older clients receive no presence frames");
            b.await(() -> b.lobbyMembers() == 1);
            b.leave();
        }
        System.out.println("[PASS] an older client still cancels the match as soon as its connection drops");
    }

    private static void ticketReconnectKeepsTheMatch(Fixture fixture) throws Exception {
        Client a = fixture.player(true);
        try (Client b = fixture.player(true)) {
            String room = a.create("재접속 테스트");
            b.join(room);
            a.sync(); b.sync();
            a.subscribeTeam(); b.subscribeTeam();
            a.request("SIGNAL", "|" + room + "|GATHER", "NOT_PLAYING");
            a.ready(); b.ready();
            a.await(() -> a.running());
            b.await(() -> b.running());

            a.send("SIGNAL|" + a.nextId() + "|" + room + "|GATHER");
            String gather = b.awaitFrame("SIGNAL");
            check(gather.equals("SIGNAL|" + room + "|P1|GATHER|54|114|"), "server places GATHER at P1's centre: " + gather);
            a.await(() -> !a.framesOf("SIGNAL").isEmpty());
            a.send("SIGNAL|" + a.nextId() + "|" + room + "|FOCUS");
            String focus = b.awaitFrame("SIGNAL");
            check(focus.equals("SIGNAL|" + room + "|P1|FOCUS|400|200|M1"), "FOCUS targets the nearest live monster: " + focus);

            String ticket = a.ticket;
            a.drop();
            String away = b.awaitFrame("PRESENCE");
            check(away.equals("PRESENCE|" + room + "|P1:3"), "teammate learns P1 is away with the grace left: " + away);
            long tick = b.view.game().tick();
            b.await(() -> b.view.game().tick() >= tick + 5);
            check(b.running() && b.count(GameDomainEvent.MatchAborted.class) == 0, "the match keeps running while P1 is away");
            check(b.lobbyMembers() == 2, "the held seat stays in the lobby");

            Client resumed = fixture.connect();
            String value = resumed.request("RECONNECT", "|" + ticket, "OK");
            String[] parts = value.split(",", -1);
            check(parts.length == 5 && parts[2].equals(room) && parts[3].equals("P1") && !parts[1].equals(ticket),
                    "reconnect returns the same seat and a fresh ticket: " + value);
            resumed.room = room;
            resumed.player = "P1";
            resumed.ticket = parts[1];
            // SYNC 전에는 경기 프레임이 오지 않는다. 받았다면 replica가 없어 실패한다.
            Thread.sleep(250);
            resumed.request("LIST_ROOMS", "", "OK");
            String back = b.awaitFrame("PRESENCE");
            check(back.equals("PRESENCE|" + room + "|"), "teammate learns P1 is back: " + back);
            resumed.sync();
            check(resumed.count(GameDomainEvent.MatchStarted.class) == 1 && resumed.running(),
                    "the full ledger replays from sequence 1 after a reconnect");
            resumed.subscribeTeam();
            resumed.attack();
            b.await(() -> b.killsBy("P1") == 1);
            check(resumed.lobbyMembers() == 2, "resumed player sees both seats");

            // 서버가 끊김을 아직 모르는 연결이어도 티켓을 가진 새 연결이 자리를 이어받는다.
            try (Client again = fixture.connect()) {
                String taken = again.request("RECONNECT", "|" + resumed.ticket, "OK");
                check(taken.split(",", -1)[3].equals("P1"), "half-open connection is replaced by the ticket holder");
                resumed.awaitClosed();
                resumed.close();
                try (Client stale = fixture.connect()) {
                    stale.request("RECONNECT", "|" + ticket, "INVALID_TICKET");
                }
                again.room = room;
                again.sync();
                again.request("LEAVE_ROOM", "|" + room, "OK");
            }
            b.await(() -> b.aborted(GameModule.AbortReason.PLAYER_LEFT));
            b.leave();
        } finally {
            a.close();
        }
        System.out.println("[PASS] a dropped player reconnects with a ticket, replays the ledger and keeps playing");
    }

    private static void loginResumeAndGraceExpiry(Fixture fixture) throws Exception {
        try (Client a = fixture.player(true); Client b = fixture.player(true)) {
            String room = a.create("유예 만료");
            b.join(room);
            a.sync(); b.sync();
            b.subscribeTeam();
            a.ready(); b.ready();
            b.await(() -> b.running());
            String ticket = a.ticket;
            a.drop();
            b.awaitFrame("PRESENCE");

            // 비밀번호로 다시 로그인해도 RESUME이 같은 자리를 돌려준다.
            try (Client login = fixture.connect()) {
                login.login(a.username);
                String value = login.request("RESUME", "", "OK");
                String[] parts = value.split(",", -1);
                check(parts.length == 4 && parts[1].equals(room) && parts[2].equals("P1")
                        && RoomCodec.decodeRoomName(parts[3]).equals("유예 만료"), "login resumes the held seat: " + value);
                login.room = room;
                login.sync();
                check(login.running(), "resumed match is still running");
                b.awaitFrame("PRESENCE");
                login.request("RESUME", "", "ALREADY_IN_ROOM");
            }
            String away = b.awaitFrame("PRESENCE");
            check(away.startsWith("PRESENCE|" + room + "|P1:"), "second drop is held again");
            b.await(() -> b.aborted(GameModule.AbortReason.CONNECTION_LOST));
            check(b.awaitFrame("PRESENCE").equals("PRESENCE|" + room + "|"), "expired seat leaves the presence list");
            b.await(() -> b.lobbyMembers() == 1);
            try (Client late = fixture.connect()) {
                late.request("RECONNECT", "|" + ticket, "INVALID_TICKET");
            }
            try (Client login = fixture.connect()) {
                login.login(a.username);
                check(login.request("RESUME", "", "OK").matches("[0-9a-f]{32}"), "no seat is left after the grace");
            }
            b.leave();
        }
        System.out.println("[PASS] login resumes a held seat and the grace expiry cancels the match once");
    }

    private static void fixedSeats(Fixture fixture) throws Exception {
        try (Client first = fixture.player(false); Client staying = fixture.player(false); Client next = fixture.player(false)) {
            String room = first.create("고정 자리");
            staying.join(room);
            check(first.player.equals("P1") && staying.player.equals("P2"), "each room starts with P1 and P2");
            String oldTag = RoomCodec.profile(first.request("PROFILE_V2", "", "OK")).tag();
            first.sync(); staying.sync(); staying.subscribeChat();
            first.ready(); staying.ready();
            staying.await(staying::running);
            first.leave();
            staying.await(() -> staying.aborted(GameModule.AbortReason.PLAYER_LEFT));
            next.join(room);
            check(next.player.equals("P1"), "replacement fills P1");
            next.sync(); next.subscribeChat();
            check(next.view == null, "new P1 does not inherit the former player's match");
            check(RoomCodec.lobby(next.lobby).members().stream().map(LobbySnapshot.Member::playerId).toList()
                    .equals(List.of("P1", "P2")), "stable lobby ordering");
            staying.request("SET_READY", "|" + room + "|1|" + oldTag, "ROSTER_CHANGED");
            staying.send(RoomCodec.whisper(staying.nextId(), room, oldTag, "이전 상대"));
            staying.awaitResult("NO_RECIPIENT");
            String newTag = RoomCodec.profile(next.request("PROFILE_V2", "", "OK")).tag();
            staying.request("SET_READY", "|" + room + "|1|" + newTag, "OK");
            next.ready();
            next.await(next::running);
            check(next.view.game().players().getFirst().playerId().equals("P1"), "new match starts in seat order");
        }
        System.out.println("[PASS] fixed player seats, new account identity and stale target rejection");
    }

    private static void spectatorWatchesWithoutPlaying(Fixture fixture) throws Exception {
        List<Client> extra = new ArrayList<>();
        try (Client a = fixture.player(true); Client b = fixture.player(true); Client watcher = fixture.player(false)) {
            watcher.request("SPECTATE", "|R2", "NOTHING_TO_WATCH");
            String room = a.create("관전 테스트");
            b.join(room);
            a.sync(); b.sync();
            a.subscribeChat(); a.subscribeTeam();
            b.subscribeChat();
            a.ready(); b.ready();
            a.await(() -> a.running());

            check(watcher.request("SPECTATE", "|" + room, "OK").equals("S1"), "first spectator ID");
            watcher.room = room;
            watcher.request("SPECTATE", "|" + room, "ALREADY_IN_ROOM");
            Thread.sleep(250);
            watcher.request("LIST_ROOMS", "", "OK");
            watcher.sync();
            check(watcher.running() && watcher.count(GameDomainEvent.MatchStarted.class) == 1,
                    "a mid-match spectator verifies the full ledger");
            check(watcher.lobbyMembers() == 2, "spectators are not lobby members");
            watcher.subscribeChat();
            watcher.subscribeTeam();
            watcher.request("SET_READY", "|" + room + "|1", "SPECTATOR");
            watcher.send(RoomCodec.input(watcher.nextId(), watcher.view, new GameInput.Attack(1, 0)));
            watcher.awaitResult("SPECTATOR");
            watcher.request("SIGNAL", "|" + room + "|HELP", "SPECTATOR");

            Client second = fixture.player(false);
            extra.add(second);
            second.room = room;
            check(second.request("SPECTATE", "|" + room, "OK").equals("S2"), "second spectator");
            second.sync(); second.subscribeChat();
            watcher.send(RoomCodec.chatFrame(Long.toString(watcher.nextId()), room, "화이팅"));
            check(second.awaitFrame("ROOM_CHAT").startsWith("ROOM_CHAT|S1|"), "spectators share chat");
            b.send(RoomCodec.chatFrame(Long.toString(b.nextId()), room, "준비"));
            check(a.awaitFrame("ROOM_CHAT").startsWith("ROOM_CHAT|P2|"), "players share chat");

            AccountProfile target = RoomCodec.profile(watcher.request("PROFILE", "", "OK"));
            a.send(RoomCodec.whisper(a.nextId(), room, target.tag(), "개인 | 메시지"));
            String incoming = watcher.awaitFrame("PRIVATE");
            check(incoming.startsWith("PRIVATE|" + room + "|IN|") && RoomCodec.decodeChat(RoomCodec.fields(incoming)[4])
                    .equals("개인 | 메시지"), "tag whisper reaches only selected duplicate nickname");
            check(a.awaitFrame("PRIVATE").contains("|OUT|"+ target.tag()), "sender sees private receipt");
            watcher.send(RoomCodec.whisper(watcher.nextId(), room, "P2", "답장"));
            check(b.awaitFrame("PRIVATE").contains("|IN|" + target.tag()), "spectator can whisper to a player");
            check(watcher.awaitFrame("PRIVATE").contains("|OUT|"), "spectator sees receipt");
            for (Client peer : List.of(a, b, watcher, second)) {
                peer.request("LIST_ROOMS", "", "OK");
                String forbidden = peer == a || peer == b ? "ROOM_CHAT|S" : "ROOM_CHAT|P";
                check(peer.framesOf("ROOM_CHAT").stream().noneMatch(frame -> frame.startsWith(forbidden)), "channel isolation");
                int expected = peer == watcher ? 2 : peer == second ? 0 : 1;
                check(peer.framesOf("PRIVATE").size() == expected, "only sender and recipient receive whispers");
            }

            a.send("SIGNAL|" + a.nextId() + "|" + room + "|GATHER");
            check(watcher.awaitFrame("SIGNAL").startsWith("SIGNAL|" + room + "|P1|GATHER|"), "spectators see signals");
            a.attack();
            watcher.await(() -> watcher.killsBy("P1") == 1);

            for (int i = 1; i < RoomCodec.MAX_SPECTATORS - 1; i++) {
                Client more = fixture.player(false);
                extra.add(more);
                check(more.request("SPECTATE", "|" + room, "OK").equals("S" + (i + 2)), "ordered spectator seats");
            }
            try (Client full = fixture.player(false)) {
                full.request("SPECTATE", "|" + room, "SPECTATORS_FULL");
                String other = full.create("다른 방");
                full.sync(); full.subscribeChat();
                full.send(RoomCodec.whisper(full.nextId(), other, target.tag(), "다른 방"));
                full.awaitResult("NO_RECIPIENT");
                full.request("MEMBERS", "|" + room, "NOT_MEMBER");
                a.send("MEMBERS|" + a.nextId() + "|" + room);
                String[] rows = RoomCodec.fields(a.awaitFrame("MEMBERS"))[2].split(",");
                check(rows.length == 6 && rows[0].startsWith("P1:#") && rows[1].startsWith("P2:#")
                        && rows[2].equals("S1:" + RoomCodec.profile(target) + ":0"), "private six-person list");
                b.request("LIST_ROOMS", "", "OK");
                check(b.framesOf("MEMBERS").isEmpty(), "list is visible only to its requester");
                second.leave();
                b.send(RoomCodec.whisper(b.nextId(), room, "S2", "퇴장 후"));
                b.awaitResult("NO_RECIPIENT");
                full.leave();
                check(full.request("SPECTATE", "|" + room, "OK").equals("S2"), "reuse S2 while S1, S3 and S4 stay seated");
                full.room = room;
                full.leave();
                watcher.leave();
                check(second.request("SPECTATE", "|" + room, "OK").equals("S1"), "lowest of two vacancies first");
                second.room = room;
                check(watcher.request("SPECTATE", "|" + room, "OK").equals("S2"), "next vacancy second");
                watcher.room = room;
                watcher.sync();

                extra.get(1).close(); // S3의 비정상 종료. S4는 이동하지 않는다.
                a.await(() -> {
                    String latest = a.framesOf("NAMES").getLast();
                    return latest.contains("S4:") && !latest.contains("S3:");
                });
                check(full.request("SPECTATE", "|" + room, "OK").equals("S3"), "reuse a disconnected seat");
            }

            a.leave();
            watcher.await(() -> watcher.aborted(GameModule.AbortReason.PLAYER_LEFT));
            b.leave();
            check(watcher.awaitFrame("SPECTATE_END").equals("SPECTATE_END|" + room), "spectators leave an emptied room");
            watcher.room = null;
            check(!watcher.request("LIST_ROOMS", "", "OK").contains(room + ","), "the emptied room is gone");
            watcher.request("SPECTATE", "|" + room, "NO_SUCH_ROOM");
        } finally {
            for (Client client : extra) { client.close(); }
        }
        System.out.println("[PASS] spectators replay the ledger, chat and see signals but cannot ready, move or signal");
    }

    /** 실제 클라이언트 세션이 끊긴 연결을 스스로 다시 잇고, 유예가 지난 뒤에는 로그인 화면으로 돌아가는지 검사한다. */
    private static void clientSessionReconnects(Fixture fixture) throws Exception {
        try (Relay relay = new Relay(fixture.server.port());
                UiSession a = new UiSession(relay.port(), fixture.server.fingerprint());
                UiSession watcher = new UiSession(fixture.server.port(), fixture.server.fingerprint());
                Client b = fixture.player(true)) {
            a.signIn("gui_reconnect");
            watcher.signIn("gui_watcher");
            check(a.view().teamSupported(), "Server announces reconnect and team features at login");
            a.edt(() -> a.session.createRoom("세션 재접속"));
            a.await("team events after creating a room", view -> view.teamEvents() && !view.busy());
            String room = a.view().roomId();
            b.join(room);
            b.sync();
            b.subscribeTeam();
            a.await("teammate outfit", view -> view.outfits().containsKey("P2"));
            a.edt(() -> a.session.toggleReady());
            b.ready();
            a.await("match running", view -> view.game() != null && view.game().game().phase() == GameSnapshot.Phase.RUNNING);
            String match = a.view().game().matchId();

            watcher.await("room is listed as playing", view -> view.rooms().stream().anyMatch(info -> info.roomId().equals(room)
                    && info.phase() == LobbySnapshot.Phase.PLAYING));
            RoomCodec.RoomInfo info = watcher.view().rooms().stream().filter(candidate -> candidate.roomId().equals(room))
                    .findFirst().orElseThrow();
            watcher.edt(() -> watcher.session.spectateRoom(info));
            watcher.await("spectator synced", view -> view.spectator() && view.teamEvents() && !view.busy()
                    && view.game() != null && view.game().matchId().equals(match) && view.lobby().members().size() == 2);
            check(watcher.edtValue(() -> !watcher.session.sendInput(new GameInput.Attack(1, 0))
                    && !watcher.session.sendSignal(TeamSignal.Kind.GATHER)), "spectator session sends no game input");

            relay.sever();
            a.await("the client notices the dropped link", view -> a.sawReconnecting.get());
            a.await("reconnected", view -> view.stage() == RoomClientSession.Stage.LOBBY && !view.reconnecting()
                    && !view.busy() && view.teamEvents() && view.game() != null && view.game().matchId().equals(match)
                    && view.game().game().phase() == GameSnapshot.Phase.RUNNING);
            check(b.awaitFrame("PRESENCE").equals("PRESENCE|" + room + "|P1:3"), "teammate sees the held seat");
            check(b.awaitFrame("PRESENCE").equals("PRESENCE|" + room + "|"), "teammate sees the player return");
            watcher.await("spectator saw the away seat", view -> view.presence().version() >= 2);
            check(a.edtValue(() -> a.session.sendSignal(TeamSignal.Kind.HELP)), "reconnected client sends a signal");
            check(b.awaitFrame("SIGNAL").startsWith("SIGNAL|" + room + "|P1|HELP|"), "signal after reconnect");

            a.sawReconnecting.set(false);
            relay.refuse = true;
            relay.sever();
            b.await(() -> b.aborted(GameModule.AbortReason.CONNECTION_LOST));
            check(a.sawReconnecting.get(), "client keeps retrying while the server is unreachable");
            relay.refuse = false;
            a.await("expired ticket returns to login", view -> view.stage() == RoomClientSession.Stage.AUTH
                    && view.error() && view.message().contains("유예 시간") && view.roomId() == null);
            watcher.await("spectator sees the cancelled match", view -> view.game() != null
                    && view.game().game().phase() == GameSnapshot.Phase.ABORTED);
            b.leave();
            watcher.await("spectating ends with the room", view -> view.stage() == RoomClientSession.Stage.ROOMS
                    && !view.spectator() && view.error() && view.message().contains("관전을 마쳤습니다"));
        }
        System.out.println("[PASS] the client session reconnects by itself, spectates and falls back to login after the grace");
    }

    private static void rejects(Runnable attempt, String scenario) {
        try { attempt.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Expected rejection: " + scenario);
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) { throw new AssertionError(scenario); }
    }

    private static final class Fixture implements AutoCloseable {
        private final GameServer server;
        private final Thread thread;

        private Fixture(Path output) throws Exception {
            Files.createDirectories(output);
            RoomService<?> rooms = new RoomService<>(new AuthService(new MemoryUserStore()), new StubGameModule(),
                    StubGameModule.PLAN, MatchStore.TRANSIENT, PROTOCOL, GRACE_TICKS);
            server = new GameServer("127.0.0.1", 0, 16, output.resolve("identity"), rooms);
            thread = new Thread(() -> {
                try { server.serve(); } catch (IOException e) { throw new AssertionError(e); }
            }, "TeamFeatureServer");
            thread.start();
        }

        private Client connect() throws Exception { return new Client(server.port(), server.fingerprint()); }

        /** 가입·로그인한 클라이언트. team이면 RESUME으로 재접속 티켓을 받는다. */
        private Client player(boolean team) throws Exception {
            Client client = connect();
            try {
                String username = "team_" + ++accounts;
                client.send(RoomCodec.credentials("SIGNUP", client.nextId(), username, PASSWORD));
                client.awaitResult("OK");
                client.login(username);
                if (team) { client.ticket = ContractIds.uuid(client.request("RESUME", "", "OK"), "ticket"); }
                return client;
            } catch (Exception | AssertionError e) {
                client.close();
                throw e;
            }
        }

        @Override public void close() {
            server.close();
            try { thread.join(5000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    /** EDT에서만 쓰는 실제 클라이언트 세션. 마지막 화면 상태를 기록한다. */
    private static final class UiSession implements AutoCloseable {
        private final AtomicReference<RoomClientSession.View> latest = new AtomicReference<>();
        private final AtomicBoolean sawReconnecting = new AtomicBoolean();
        private RoomClientSession session;

        private UiSession(int port, String fingerprint) throws Exception {
            edt(() -> {
                session = new RoomClientSession(PROTOCOL, view -> {
                    latest.set(view);
                    if (view.reconnecting()) { sawReconnecting.set(true); }
                }, (player, text) -> { });
                session.connect("127.0.0.1", port, fingerprint);
            });
            await("connected", view -> view.stage() == RoomClientSession.Stage.AUTH);
        }

        private void signIn(String username) throws Exception {
            edt(() -> session.authenticate(true, username, PASSWORD));
            await("signed up", view -> !view.busy() && view.message().contains("가입했습니다"));
            edt(() -> session.authenticate(false, username, PASSWORD));
            await("first nickname", view -> view.stage() == RoomClientSession.Stage.NICKNAME);
            edt(() -> session.rename("부기"));
            await("signed in", view -> view.stage() == RoomClientSession.Stage.ROOMS && !view.busy() && view.costumes() != null);
        }

        private RoomClientSession.View view() { return latest.get(); }

        private void await(String scenario, java.util.function.Predicate<RoomClientSession.View> done) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (true) {
                RoomClientSession.View view = edtValue(() -> session.view());
                if (done.test(view)) { return; }
                check(System.nanoTime() < deadline, "timed out: " + scenario + " (" + view.stage() + ", " + view.message() + ")");
                Thread.sleep(25);
            }
        }

        private void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }

        private <T> T edtValue(java.util.function.Supplier<T> action) throws Exception {
            AtomicReference<T> value = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> value.set(action.get()));
            return value.get();
        }

        @Override public void close() {
            try { SwingUtilities.invokeAndWait(() -> session.disconnect()); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            catch (java.lang.reflect.InvocationTargetException e) { throw new AssertionError(e.getCause()); }
        }
    }

    /** 클라이언트와 서버 사이의 TCP 중계. TLS는 그대로 통과하며 연결을 끊거나 새 연결을 거절할 수 있다. */
    private static final class Relay implements AutoCloseable {
        private final ServerSocket listener = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        private final List<Socket> links = new ArrayList<>();
        private final int target;
        private volatile boolean refuse;

        private Relay(int target) throws IOException {
            this.target = target;
            Thread.ofVirtual().name("TeamRelay").start(this::accept);
        }

        private int port() { return listener.getLocalPort(); }

        private void accept() {
            while (!listener.isClosed()) {
                try {
                    Socket client = listener.accept();
                    if (refuse) { client.close(); continue; }
                    Socket server = new Socket(InetAddress.getLoopbackAddress(), target);
                    synchronized (links) { links.add(client); links.add(server); }
                    pipe(client, server);
                    pipe(server, client);
                } catch (IOException e) {
                    if (listener.isClosed()) { return; }
                }
            }
        }

        private static void pipe(Socket from, Socket to) {
            Thread.ofVirtual().start(() -> {
                try { from.getInputStream().transferTo(to.getOutputStream()); }
                catch (IOException ignored) { }
                finally { quietly(from); quietly(to); }
            });
        }

        private void sever() {
            synchronized (links) {
                links.forEach(Relay::quietly);
                links.clear();
            }
        }

        private static void quietly(Socket socket) {
            try { socket.close(); } catch (IOException ignored) { }
        }

        @Override public void close() throws IOException {
            listener.close();
            sever();
        }
    }

    private static final class Client implements AutoCloseable {
        private final SSLSocket socket;
        private final BoundedLineReader reader;
        private final BufferedWriter writer;
        private final List<String> frames = new ArrayList<>();
        private final List<GameDomainEvent> events = new ArrayList<>();
        private RoomMatchReplica replica;
        private VerifiedSnapshot view;
        private String username;
        private String ticket;
        private String room;
        private String player;
        private String[] reply;
        private String lobby;
        private final java.util.BitSet consumed = new java.util.BitSet();
        private long id;

        private Client(int port, String fingerprint) throws Exception {
            socket = (SSLSocket) NetworkSecurity.clientContext(fingerprint).getSocketFactory().createSocket();
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
                socket.setEnabledProtocols(new String[] {"TLSv1.3"});
                socket.setSoTimeout(5000);
                socket.startHandshake();
                reader = new BoundedLineReader(socket);
                writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                send("HELLO|" + PROTOCOL);
                String[] welcome = RoomCodec.fields(reader.readLine(5000));
                check(welcome.length == 3 && welcome[0].equals("WELCOME") && welcome[1].equals(PROTOCOL), "Protocol welcome");
            } catch (Exception | AssertionError e) {
                socket.close();
                throw e;
            }
        }

        private long nextId() { return ++id; }

        private void login(String name) throws IOException {
            username = name;
            send(RoomCodec.credentials("LOGIN", nextId(), name, PASSWORD));
            awaitResult("OK");
            if (RoomCodec.profile(request("PROFILE_V2", "", "OK")).nickname() == null) {
                request("LIST_ROOMS", "", "NICKNAME_REQUIRED");
                request("RENAME", "|" + RoomCodec.encoded("부기"), "OK");
            }
        }

        private String request(String command, String fields, String status) throws IOException {
            send(command + "|" + nextId() + fields);
            return awaitResult(status);
        }

        private String awaitResult(String status) throws IOException {
            reply = null;
            await(() -> reply != null);
            check(Long.parseLong(reply[1]) == id, "result matches request " + id + ": " + String.join("|", reply));
            check(reply[2].equals(status), "expected " + status + ", got " + String.join("|", reply));
            return reply[3];
        }

        private String create(String name) throws IOException {
            String[] created = request("CREATE_ROOM", "|" + RoomCodec.base64(name.getBytes(StandardCharsets.UTF_8)), "OK")
                    .split(",", -1);
            room = ContractIds.room(created[0]);
            player = ContractIds.player(created[1]);
            return room;
        }

        private void join(String roomId) throws IOException {
            room = roomId;
            player = ContractIds.player(request("JOIN_ROOM", "|" + roomId, "OK"));
        }

        private void sync() throws IOException {
            replica = new RoomMatchReplica(room);
            events.clear();
            view = null;
            check(request("SYNC_ITEMS", "|" + room, "OK").equals(RoomCodec.CHAT_CAPABILITY), "chat capability");
        }

        private void subscribeChat() throws IOException { request("SUBSCRIBE_CHAT", "|" + room, "OK"); }

        private void subscribeTeam() throws IOException {
            check(request("SUBSCRIBE_TEAM", "|" + room, "OK").equals(RoomCodec.TEAM_CAPABILITY), "team capability");
            awaitFrame("PRESENCE");
        }

        private void ready() throws IOException { request("SET_READY", "|" + room + "|1", "OK"); }

        private void leave() throws IOException {
            request("LEAVE_ROOM", "|" + room, "OK");
            room = null;
            replica = null;
        }

        private void attack() throws IOException {
            send(RoomCodec.input(nextId(), view, new GameInput.Attack(1, 0)));
        }

        private boolean running() { return view != null && view.game().phase() == GameSnapshot.Phase.RUNNING; }

        private boolean aborted(GameModule.AbortReason reason) {
            return events.stream().anyMatch(event -> event instanceof GameDomainEvent.MatchAborted aborted
                    && aborted.reason() == reason);
        }

        private long count(Class<? extends GameDomainEvent> type) { return events.stream().filter(type::isInstance).count(); }

        private long killsBy(String playerId) {
            return events.stream().filter(event -> event instanceof GameDomainEvent.MonsterKilled kill
                    && kill.killerPlayerId().equals(playerId)).count();
        }

        private int lobbyMembers() { return lobby == null ? -1 : RoomCodec.lobby(lobby).members().size(); }

        private List<String> framesOf(String type) {
            return frames.stream().filter(frame -> frame.startsWith(type + "|")).toList();
        }

        /** 아직 확인하지 않은 다음 해당 프레임. 이전에 확인한 프레임은 다시 반환하지 않는다. */
        private String awaitFrame(String type) throws IOException {
            String[] found = new String[1];
            await(() -> {
                for (int i = consumed.nextClearBit(0); i < frames.size(); i = consumed.nextClearBit(i + 1)) {
                    if (frames.get(i).startsWith(type + "|")) { found[0] = frames.get(i); consumed.set(i); return true; }
                }
                return false;
            });
            return found[0];
        }

        private void awaitClosed() throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                try {
                    if (reader.readLine(1000) == null) { return; }
                } catch (IOException closed) {
                    return;
                }
            }
            throw new AssertionError("replaced connection was not closed");
        }

        private void send(String message) throws IOException {
            writer.write(message);
            writer.write('\n');
            writer.flush();
        }

        private void await(BooleanSupplier done) throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (!done.getAsBoolean()) {
                check(System.nanoTime() < deadline, "timed out awaiting server message");
                String frame = reader.readLine(5000);
                check(frame != null, "connection closed before expected response");
                String[] fields = RoomCodec.fields(frame);
                switch (fields[0]) {
                    case "RESULT" -> reply = fields;
                    case "EVENT" -> {
                        check(replica != null, "match event before the ledger replay: " + frame);
                        MatchLedger.Entry entry = MatchLedger.decode(frame);
                        if (replica.accept(entry)) { events.add(entry.event()); }
                    }
                    case "SNAPSHOT" -> {
                        check(replica != null, "snapshot before the ledger replay");
                        if (replica.accept(RoomCodec.snapshot(frame))) { view = replica.latest(); }
                    }
                    case "LOBBY" -> {
                        // 방 생성·입장 결과보다 대기실이 먼저 올 수 있다.
                        check(room == null || RoomCodec.lobby(frame).roomId().equals(room), "foreign lobby " + frame);
                        lobby = frame;
                    }
                    case "PONG", "ROOMS" -> { }
                    case "MEMBERS", "PRIVATE", "NAMES", "PRESENCE", "SIGNAL", "ROOM_CHAT", "SPECTATE_END", "OUTFITS", "MATCH_GOLD" -> frames.add(frame);
                    default -> throw new AssertionError("Unexpected frame: " + frame);
                }
            }
        }

        /** 연결 끊김을 흉내 낸다. 서버는 읽기 종료로 끊김을 감지한다. */
        private void drop() throws IOException { socket.close(); }

        @Override public void close() throws IOException { socket.close(); }
    }
}
