import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 계정·방 프로토콜의 UTF-8 줄 프레임과 공통 게임 타입 사이의 경계. */
final class RoomCodec {
    static final String VERSION = "7";
    static final String DUNGEON_VERSION = "8";
    static final String ITEM_VERSION = "9";
    static final int MAX_MONSTERS = GameSnapshot.MAX_MONSTERS;
    static final int MAX_BULLETS = GameSnapshot.MAX_BULLETS;
    static final int MAX_ROOMS = 16;
    static final int MAX_PICKUPS = 16;
    static final String TAGGED_READY = "TAGGED_READY";
    static final String CHAT_CAPABILITY = "CHAT";
    /** SUBSCRIBE_TEAM 결과. 이 값을 받은 클라이언트에만 PRESENCE·SIGNAL·관전자 채팅을 보낸다. */
    static final String TEAM_CAPABILITY = "SIGNAL,PRESENCE,SPECTATE";
    static final int MAX_SPECTATORS = 4;
    private static final java.util.regex.Pattern SPECTATOR = java.util.regex.Pattern.compile("S[1-9][0-9]{0,8}");

    sealed interface Request permits Members, Whisper, Profile, Rename, Credentials, ListRooms, Create, Join, Leave, Sync, Ready, Input,
            SubscribeChat, Chat, Shop, SelectStyle, EquipHonors, Book, Achievements, Resume, Reconnect, SubscribeTeam, Signal, Spectate {
        long id();
    }

    record Members(long id, String roomId) implements Request { }
    record Whisper(long id, String roomId, String target, String message) implements Request { }
    record Profile(long id, boolean tags) implements Request { }
    record Rename(long id, String nickname) implements Request { }
    record Credentials(long id, boolean signup, String username, String password) implements Request { }
    record ListRooms(long id) implements Request { }
    record Create(long id, String name) implements Request { }
    record Join(long id, String roomId) implements Request { }
    record Leave(long id, String roomId) implements Request { }
    record Sync(long id, String roomId, boolean inventory) implements Request { }
    record Ready(long id, String roomId, boolean ready, String teammate) implements Request { }
    record Input(long id, String roomId, String matchId, int stageId,
            GameSnapshot.RoomVisit visit, GameInput input) implements Request { }
    record EquipHonors(long id, Honors value) implements Request { }
    record Book(long id, boolean drops, boolean honors) implements Request { }
    record Achievements(long id, boolean team) implements Request { }
    enum WardrobeFormat {
        LEGACY, STYLES, SHELLS;

        boolean supports(MatchStore.Item item) {
            return item == MatchStore.Item.BLACK_SHELL ? this == SHELLS : item.legacy() || this != LEGACY;
        }
    }

    record Shop(long id, boolean wardrobe, WardrobeFormat format, MatchStore.Item item, MatchStore.Change change) implements Request { }
    record SelectStyle(long id, PlayerOutfit.Body body) implements Request { }
    record SubscribeChat(long id, String roomId) implements Request { }
    record Chat(long id, String roomId, String message) implements Request { }
    /** 로그인 직후 재접속 티켓을 받고, 유예 중인 경기 자리가 있으면 돌아간다. */
    record Resume(long id) implements Request { }
    /** 비밀번호 없이 티켓으로 유예 중인 경기 자리에 다시 연결한다. */
    record Reconnect(long id, String ticket) implements Request { }
    record SubscribeTeam(long id, String roomId) implements Request { }
    record Signal(long id, String roomId, TeamSignal.Kind kind) implements Request { }
    record Spectate(long id, String roomId) implements Request { }

    /** 재접속을 기다리는 참가자와 남은 초. */
    record Away(String playerId, int seconds) {
        Away {
            ContractIds.player(playerId);
            if (seconds < 0 || seconds > 3600) { throw badFormat(); }
        }
    }

    record RoomInfo(String roomId, String name, int members, LobbySnapshot.Phase phase) {
        RoomInfo {
            ContractIds.room(roomId);
            roomName(name);
            if (members < 0 || members > 2 || phase == null) { throw badFormat(); }
        }
    }

    private RoomCodec() { }

    static boolean supports(String version) { return VERSION.equals(version) || dungeonProtocol(version); }
    static boolean dungeonProtocol(String version) { return DUNGEON_VERSION.equals(version) || ITEM_VERSION.equals(version); }

    static Request request(String frame) {
        String[] f = fields(frame);
        if (f.length < 2) { throw badFormat(); }
        long id = Long.parseLong(f[1]);
        if (id < 1) { throw badFormat(); }
        return switch (f[0]) {
            case "SIGNUP", "LOGIN" -> {
                requireLength(f, 4);
                yield new Credentials(id, f[0].equals("SIGNUP"), text(f[2]), text(f[3]));
            }
            case "MEMBERS" -> { requireLength(f, 3); yield new Members(id, ContractIds.room(f[2])); }
            case "WHISPER" -> {
                requireLength(f, 5);
                yield new Whisper(id, ContractIds.room(f[2]), whisperTarget(f[3]), decodeChat(f[4]));
            }
            case "SET_HONORS" -> { requireLength(f, 3); yield new EquipHonors(id, Honors.decode(f[2])); }
            case "CODEX", "CODEX_V2", "CODEX_V3" -> {
                requireLength(f, 2);
                yield new Book(id, !f[0].equals("CODEX"), f[0].equals("CODEX_V3"));
            }
            case "PROFILE", "PROFILE_V2" -> { requireLength(f, 2); yield new Profile(id, f[0].equals("PROFILE_V2")); }
            case "RENAME" -> { requireLength(f, 3); yield new Rename(id, text(f[2])); }
            case "SHOP_VIEW", "BUY_CROWN" -> {
                requireLength(f, 2);
                yield new Shop(id, false, WardrobeFormat.LEGACY, MatchStore.Item.CROWN,
                        f[0].equals("BUY_CROWN") ? MatchStore.Change.BUY : null);
            }
            case "ACHIEVEMENTS", "ACHIEVEMENTS_V2" -> {
                requireLength(f, 2);
                yield new Achievements(id, f[0].equals("ACHIEVEMENTS_V2"));
            }
            case "WARDROBE", "WARDROBE_V2", "WARDROBE_V3" -> {
                requireLength(f, 2);
                var format = switch (f[0]) {
                    case "WARDROBE_V3" -> WardrobeFormat.SHELLS;
                    case "WARDROBE_V2" -> WardrobeFormat.STYLES;
                    default -> WardrobeFormat.LEGACY;
                };
                yield new Shop(id, true, format, null, null);
            }
            case "SET_STYLE" -> {
                requireLength(f, 4);
                yield new SelectStyle(id, new PlayerOutfit.Body(PlayerOutfit.Hoodie.valueOf(f[2]), shell(f[3], true)));
            }
            case "SET_COSTUME" -> {
                requireLength(f, 4);
                yield new Shop(id, true, WardrobeFormat.LEGACY, costumeItem(f[2]), MatchStore.Change.valueOf(f[3]));
            }
            case "LIST_ROOMS" -> { requireLength(f, 2); yield new ListRooms(id); }
            case "CREATE_ROOM" -> { requireLength(f, 3); yield new Create(id, roomName(text(f[2]))); }
            case "JOIN_ROOM" -> { requireLength(f, 3); yield new Join(id, ContractIds.room(f[2])); }
            case "LEAVE_ROOM" -> { requireLength(f, 3); yield new Leave(id, ContractIds.room(f[2])); }
            case "SYNC_REQUEST", "SYNC_ITEMS" -> {
                requireLength(f, 3);
                yield new Sync(id, ContractIds.room(f[2]), f[0].equals("SYNC_ITEMS"));
            }
            case "SUBSCRIBE_CHAT" -> { requireLength(f, 3); yield new SubscribeChat(id, ContractIds.room(f[2])); }
            case "RESUME" -> { requireLength(f, 2); yield new Resume(id); }
            case "RECONNECT" -> { requireLength(f, 3); yield new Reconnect(id, ContractIds.uuid(f[2], "resume ticket")); }
            case "SUBSCRIBE_TEAM" -> { requireLength(f, 3); yield new SubscribeTeam(id, ContractIds.room(f[2])); }
            case "SIGNAL" -> {
                requireLength(f, 4);
                yield new Signal(id, ContractIds.room(f[2]), TeamSignal.Kind.valueOf(f[3]));
            }
            case "SPECTATE" -> { requireLength(f, 3); yield new Spectate(id, ContractIds.room(f[2])); }
            case "ROOM_CHAT" -> {
                requireLength(f, 4);
                yield new Chat(id, ContractIds.room(f[2]), decodeChat(f[3]));
            }
            case "SET_READY" -> {
                if (f.length != 4 && f.length != 5) { throw badFormat(); }
                String teammate = f.length == 5 ? f[4] : null;
                if (teammate != null && !teammate.matches("#[0-9A-Z]{8}")) { ContractIds.player(teammate); }
                yield new Ready(id, ContractIds.room(f[2]), flag(f[3]), teammate);
            }
            case "MOVE_INPUT", "ATTACK", "BUY_HEAL", "BUY_POTION", "USE_POTION", "INTERACT" -> {
                if (f.length != 7 && f.length != 9) { throw badFormat(); }
                int dx = integer(f[5]);
                int dy = integer(f[6]);
                GameInput input = switch (f[0]) {
                    case "ATTACK" -> new GameInput.Attack(dx, dy);
                    case "BUY_HEAL", "BUY_POTION", "USE_POTION", "INTERACT" -> {
                        if (dx != 0 || dy != 0) { throw badFormat(); }
                        yield switch (f[0]) {
                            case "BUY_POTION" -> new GameInput.BuyPotion();
                            case "USE_POTION" -> new GameInput.UsePotion();
                            case "INTERACT" -> new GameInput.Interact();
                            default -> new GameInput.BuyHeal();
                        };
                    }
                    default -> new GameInput.Move(dx, dy);
                };
                GameSnapshot.RoomVisit visit = f.length == 9 ? visit(f[7], f[8]) : null;
                yield new Input(id, ContractIds.room(f[2]), ContractIds.uuid(f[3], "match ID"),
                        ContractIds.stage(integer(f[4])), visit, input);
            }
            default -> throw badFormat();
        };
    }

    static String outfit(PlayerOutfit outfit, WardrobeFormat format) {
        String crown = outfit.crown() ? "1" : "0";
        if (format == WardrobeFormat.LEGACY) { return crown + (outfit.mintHoodie() ? "1" : "0"); }
        String hoodie = switch (outfit.hoodie()) {
            case BASIC -> "0";
            case MINT -> "1";
            case YELLOW -> "2";
        };
        PlayerOutfit.Rewards rewards = outfit.rewards();
        String shell = format == WardrobeFormat.SHELLS ? shellCode(outfit.body().shell()) : bit(outfit.greenShell());
        return crown + hoodie + shell + bit(rewards.goldenPaper())
                + bit(rewards.violetAura()) + bit(rewards.starSteps());
    }

    static PlayerOutfit outfit(String value, WardrobeFormat format) {
        boolean styles = format != WardrobeFormat.LEGACY;
        if (value.length() != (styles ? 6 : 2)) { throw badFormat(); }
        boolean crown = flag(value.substring(0, 1));
        if (!styles) { return new PlayerOutfit(crown, flag(value.substring(1))); }
        PlayerOutfit.Hoodie hoodie = switch (value.charAt(1)) {
            case '0' -> PlayerOutfit.Hoodie.BASIC;
            case '1' -> PlayerOutfit.Hoodie.MINT;
            case '2' -> PlayerOutfit.Hoodie.YELLOW;
            default -> throw badFormat();
        };
        var body = new PlayerOutfit.Body(hoodie, shell(value.substring(2, 3), format == WardrobeFormat.SHELLS));
        var rewards = new PlayerOutfit.Rewards(flag(value.substring(3, 4)), flag(value.substring(4, 5)), flag(value.substring(5)));
        return new PlayerOutfit(crown, body, rewards);
    }

    private static String bit(boolean set) { return set ? "1" : "0"; }

    // Existing clients and servers use this command token for the same achievement reward.
    private static final String LEGACY_BLACK_SHELL = "WOODEN_SHELL";

    static String costumeCode(MatchStore.Item item) {
        return item == MatchStore.Item.BLACK_SHELL ? LEGACY_BLACK_SHELL : item.name();
    }

    private static MatchStore.Item costumeItem(String code) {
        return code.equals(LEGACY_BLACK_SHELL) ? MatchStore.Item.BLACK_SHELL : MatchStore.Item.valueOf(code);
    }

    static String shellCode(PlayerOutfit.Shell shell) {
        return switch (shell) {
            case BASIC -> "0";
            case GREEN -> "1";
            case BLACK -> "2";
        };
    }

    private static PlayerOutfit.Shell shell(String value, boolean achievementShells) {
        if (achievementShells && value.equals("2")) { return PlayerOutfit.Shell.BLACK; }
        return flag(value) ? PlayerOutfit.Shell.GREEN : PlayerOutfit.Shell.BASIC;
    }

    private static final List<MatchStore.Item> MODERN_REWARDS = List.of(
            MatchStore.Item.GOLDEN_PAPER, MatchStore.Item.VIOLET_AURA, MatchStore.Item.STAR_STEPS);

    static String wardrobe(MatchStore.Wardrobe wardrobe, WardrobeFormat format) {
        String owned = bit(wardrobe.crownOwned()) + bit(wardrobe.mintOwned());
        if (format != WardrobeFormat.LEGACY) {
            for (var reward : MODERN_REWARDS) { owned += bit(wardrobe.owns(reward)); }
        }
        if (format == WardrobeFormat.SHELLS) { owned += bit(wardrobe.owns(MatchStore.Item.BLACK_SHELL)); }
        return "0," + owned + "," + outfit(wardrobe.equipped(), format);
    }

    static MatchStore.Wardrobe wardrobe(String value, WardrobeFormat format) {
        String[] fields = value.split(",", -1);
        requireLength(fields, 3);
        String bits = fields[1];
        int length = switch (format) {
            case LEGACY -> 2;
            case STYLES -> 5;
            case SHELLS -> 6;
        };
        if (bits.length() != length) { throw badFormat(); }
        var owned = java.util.EnumSet.noneOf(MatchStore.Item.class);
        if (flag(bits.substring(0, 1))) { owned.add(MatchStore.Item.CROWN); }
        if (flag(bits.substring(1, 2))) { owned.add(MatchStore.Item.HOODIE); }
        if (format != WardrobeFormat.LEGACY) {
            for (int i = 0; i < MODERN_REWARDS.size(); i++) {
                if (flag(bits.substring(i + 2, i + 3))) { owned.add(MODERN_REWARDS.get(i)); }
            }
        }
        if (format == WardrobeFormat.SHELLS && flag(bits.substring(5))) { owned.add(MatchStore.Item.BLACK_SHELL); }
        return new MatchStore.Wardrobe(owned, outfit(fields[2], format));
    }

    static String input(long requestId, VerifiedSnapshot view, GameInput input) {
        String command;
        int dx;
        int dy;
        switch (input) {
            case GameInput.BuyHeal ignored -> { command = "BUY_HEAL"; dx = 0; dy = 0; }
            case GameInput.BuyPotion ignored -> { command = "BUY_POTION"; dx = 0; dy = 0; }
            case GameInput.UsePotion ignored -> { command = "USE_POTION"; dx = 0; dy = 0; }
            case GameInput.Interact ignored -> { command = "INTERACT"; dx = 0; dy = 0; }
            case GameInput.Move move -> { command = "MOVE_INPUT"; dx = move.dx(); dy = move.dy(); }
            case GameInput.Attack attack -> { command = "ATTACK"; dx = attack.dx(); dy = attack.dy(); }
        }
        GameSnapshot.RoomVisit visit = view.game().roomVisit();
        String context = visit == null ? "" : "|" + visit.roomId() + "|" + visit.number();
        return checkedFrame(command + "|" + requestId + "|" + view.roomId() + "|" + view.matchId()
                + "|" + view.game().stageId() + "|" + dx + "|" + dy + context);
    }

    static String encoded(String value) { return base64(value.getBytes(StandardCharsets.UTF_8)); }

    static String profile(AccountProfile value) {
        return value.tag() + ":" + (value.nickname() == null ? "" : encoded(value.nickname()));
    }

    static AccountProfile profile(String field) {
        String[] pair = field.split(":", -1);
        requireLength(pair, 2);
        return new AccountProfile(pair[1].isEmpty() ? null : text(pair[1]), pair[0]);
    }

    static String credentials(String command, long id, String username, String password) {
        return command + "|" + id + "|" + base64(username.getBytes(StandardCharsets.UTF_8))
                + "|" + base64(password.getBytes(StandardCharsets.UTF_8));
    }

    static String whisperTarget(String raw) {
        String target = raw.toUpperCase(java.util.Locale.ROOT);
        int hash = target.indexOf('#');
        if (hash >= 0) { target = target.substring(hash); }
        return target.matches("#[A-Z0-9]{8}") ? target : chatSource(target, true);
    }

    static String whisper(long id, String room, String target, String message) {
        return checkedFrame("WHISPER|" + id + "|" + room + "|" + whisperTarget(target) + "|" + encoded(chatText(message)));
    }

    static String chatFrame(String sourceId, String roomId, String message) {
        return checkedFrame("ROOM_CHAT|" + sourceId + "|" + roomId + "|"
                + base64(chatText(message).getBytes(StandardCharsets.UTF_8)));
    }

    static String decodeChat(String field) { return chatText(text(field)); }

    static String decodeRoomName(String field) { return roomName(text(field)); }

    static String spectator(String id) {
        if (id == null || !SPECTATOR.matcher(id).matches()) { throw badFormat(); }
        return id;
    }

    static boolean isSpectator(String id) { return id != null && SPECTATOR.matcher(id).matches(); }

    /** 방 안의 참가자 또는 관전자 식별자. */
    static String chatSource(String id, boolean spectators) {
        return spectators && isSpectator(id) ? id : ContractIds.player(id);
    }

    static String presenceFrame(String roomId, List<Away> away) {
        if (away.size() > 2) { throw badFormat(); }
        return checkedFrame("PRESENCE|" + ContractIds.room(roomId) + "|" + away.stream()
                .map(entry -> entry.playerId() + ":" + entry.seconds()).collect(Collectors.joining(";")));
    }

    static List<Away> presence(String frame) {
        String[] f = fields(frame);
        requireLength(f, 3);
        if (!f[0].equals("PRESENCE")) { throw badFormat(); }
        List<Away> away = Arrays.stream(rows(f[2], 2)).map(row -> {
            String[] entry = row.split(":", -1);
            requireLength(entry, 2);
            return new Away(entry[0], integer(entry[1]));
        }).toList();
        ContractIds.distinct(away.stream().map(Away::playerId).toList(), "away player IDs");
        return away;
    }

    static String signalFrame(String roomId, TeamSignal signal) {
        return checkedFrame("SIGNAL|" + ContractIds.room(roomId) + "|" + signal.playerId() + "|" + signal.kind()
                + "|" + signal.x() + "|" + signal.y() + "|" + (signal.targetId() == null ? "" : signal.targetId()));
    }

    static TeamSignal signal(String frame) {
        String[] f = fields(frame);
        requireLength(f, 7);
        if (!f[0].equals("SIGNAL")) { throw badFormat(); }
        int x = integer(f[4]);
        int y = integer(f[5]);
        if (x < -64 || y < -64 || x > 4096 || y > 4096) { throw badFormat(); }
        return new TeamSignal(f[2], TeamSignal.Kind.valueOf(f[3]), x, y, f[6].isEmpty() ? null : f[6]);
    }

    private static String chatText(String message) {
        if (!NetworkSecurity.validFrame(message) || message.isBlank()
                || message.codePointCount(0, message.length()) > GameProtocol.MAX_CHAT_CHARS) { throw badFormat(); }
        return message;
    }

    static String result(long id, String status, String value) {
        return "RESULT|" + id + "|" + status + "|" + value;
    }

    static String roomName(String name) {
        if (name == null || name.isBlank() || !name.equals(name.strip())
                || name.codePointCount(0, name.length()) > 32
                || name.getBytes(StandardCharsets.UTF_8).length > 96
                || name.codePoints().anyMatch(Character::isISOControl)) { throw badFormat(); }
        return name;
    }

    static String roomList(List<RoomInfo> rooms) {
        if (rooms.size() > MAX_ROOMS) { throw badFormat(); }
        String value = rooms.stream().map(room -> room.roomId() + "," + room.members() + "," + room.phase()
                + "," + base64(room.name().getBytes(StandardCharsets.UTF_8))).collect(Collectors.joining(";"));
        checkedFrame(result(Long.MAX_VALUE, "OK", value));
        return value;
    }

    static List<RoomInfo> roomList(String value) {
        List<RoomInfo> rooms = Arrays.stream(rows(value, MAX_ROOMS)).map(row -> {
            String[] f = columns(row, 4);
            return new RoomInfo(id(f[0]), text(f[3]), integer(f[1]), LobbySnapshot.Phase.valueOf(f[2]));
        }).toList();
        ContractIds.distinct(rooms.stream().map(RoomInfo::roomId).toList(), "room IDs");
        return rooms;
    }

    static String lobby(LobbySnapshot lobby) {
        return "LOBBY|" + lobby.roomId() + "|" + lobby.phase() + "|" + lobby.members().stream()
                .map(member -> member.playerId() + "," + (member.ready() ? "1" : "0"))
                .collect(Collectors.joining(";"));
    }

    static LobbySnapshot lobby(String frame) {
        String[] f = fields(frame);
        requireLength(f, 4);
        if (!f[0].equals("LOBBY")) { throw badFormat(); }
        List<LobbySnapshot.Member> members = Arrays.stream(rows(f[3], 2)).map(row -> {
            String[] member = columns(row, 2);
            return new LobbySnapshot.Member(id(member[0]), flag(member[1]));
        }).toList();
        return new LobbySnapshot(f[1], LobbySnapshot.Phase.valueOf(f[2]), members);
    }

    static String snapshot(VerifiedSnapshot view) {
        return snapshot(view, false);
    }

    static String snapshot(VerifiedSnapshot view, boolean inventory) {
        return snapshot(view, inventory, true);
    }

    static boolean hasDrops(VerifiedSnapshot view) {
        return view.rulesVersion().equals(MvpGameModule.RANDOM_PLAN.rulesVersion())
                && (!view.game().itemOffers().isEmpty() || view.game().players().stream().anyMatch(p -> !p.items().isEmpty()));
    }

    static String snapshot(VerifiedSnapshot view, boolean inventory, boolean drops) {
        GameSnapshot s = view.game();
        checkCounts(s);
        boolean runItems = view.rulesVersion().equals(MvpGameModule.ITEM_PLAN.rulesVersion()) || drops && hasDrops(view);
        String players = s.players().stream().map(p -> id(p.playerId()) + "," + p.x() + "," + p.y()
                + "," + p.hp() + "," + p.maxHp() + (runItems ? "," + p.potions() + "," + p.gold() + "," + p.shield()
                        + "," + String.join("~", p.items()) : inventory && p.potions() >= 0 ? "," + p.potions() : ""))
                .collect(Collectors.joining(";"));
        String monsters = s.monsters().stream().map(m -> {
            String row = id(m.entityId()) + "," + m.kindId() + "," + m.x() + "," + m.y() + "," + m.hp() + "," + m.maxHp();
            GameSnapshot.MonsterAttack attack = m.attack();
            return attack == null ? row : row + "," + attack.facing() + "," + attack.frame();
        }).collect(Collectors.joining(";"));
        String bullets = s.bullets().stream().map(b -> {
            String row = id(b.entityId()) + "," + id(b.ownerId()) + "," + b.x() + "," + b.y();
            return b.hostile() ? row + "," + b.facing() : row;
        }).collect(Collectors.joining(";"));
        String pickups = s.pickups().stream().map(p -> p.entityId() + "," + p.x() + "," + p.y()
                + "," + p.gold()).collect(Collectors.joining(";"));
        String dungeon = s.dungeon() == null ? "" : "|" + dungeon(s.dungeon());
        String offers = runItems ? "|" + s.itemOffers().stream().map(offer -> offer.entityId() + "," + offer.itemId()
                + "," + offer.x() + "," + offer.y() + "," + offer.price() + ","
                + (offer.ownerPlayerId() == null ? "-" : offer.ownerPlayerId())).collect(Collectors.joining(";")) : "";
        return checkedFrame("SNAPSHOT|" + view.schemaVersion() + "|" + id(view.roomId()) + "|" + view.matchId()
                + "|" + view.rulesVersion() + "|" + view.sequence() + "|" + view.headHash() + "|" + s.tick()
                + "|" + s.phase() + "|" + s.stageId() + "|" + players + "|" + monsters + "|" + bullets
                + "|" + pickups + dungeon + offers);
    }

    static VerifiedSnapshot snapshot(String frame) {
        String[] f = fields(frame);
        if (f.length < 13 || f.length > 16) { throw badFormat(); }
        if (!f[0].equals("SNAPSHOT")) { throw badFormat(); }
        boolean runItems = f[4].equals(MvpGameModule.ITEM_PLAN.rulesVersion())
                || f[4].equals(MvpGameModule.RANDOM_PLAN.rulesVersion()) && f.length == 16;
        if (runItems != (f.length == 16)) { throw badFormat(); }
        List<GameSnapshot.Player> players = Arrays.stream(rows(f[10], 2)).map(row -> {
            String[] p = row.split(",", -1);
            if (runItems) {
                if (p.length != 9 || integer(p[5]) < 0) { throw badFormat(); }
                List<String> items = p[8].isEmpty() ? List.of() : List.of(p[8].split("~", -1));
                items.forEach(MvpItemCatalog::find);
                return new GameSnapshot.Player(id(p[0]), integer(p[1]), integer(p[2]), integer(p[3]), integer(p[4]),
                        Long.parseLong(p[6]), integer(p[5]), items, integer(p[7]));
            }
            if (p.length != 5 && p.length != 6) { throw badFormat(); }
            int count = p.length == 5 ? GameSnapshot.Player.NO_INVENTORY : integer(p[5]);
            if (p.length == 6 && count < 0) { throw badFormat(); }
            return new GameSnapshot.Player(id(p[0]), integer(p[1]), integer(p[2]), integer(p[3]), integer(p[4]), 0, count);
        }).toList();
        List<GameSnapshot.Monster> monsters = Arrays.stream(rows(f[11], MAX_MONSTERS)).map(row -> {
            String[] m = row.split(",", -1);
            if (m.length != 6 && m.length != 8) { throw badFormat(); }
            GameSnapshot.MonsterAttack attack = m.length == 8
                    ? new GameSnapshot.MonsterAttack(GameSnapshot.Facing.valueOf(m[6]), integer(m[7])) : null;
            return new GameSnapshot.Monster(id(m[0]), m[1], integer(m[2]), integer(m[3]), integer(m[4]), integer(m[5]), attack);
        }).toList();
        List<GameSnapshot.Bullet> bullets = Arrays.stream(rows(f[12], MAX_BULLETS)).map(row -> {
            String[] b = row.split(",", -1);
            if (b.length != 4 && b.length != 5) { throw badFormat(); }
            GameSnapshot.Facing facing = b.length == 5 ? GameSnapshot.Facing.valueOf(b[4]) : null;
            return new GameSnapshot.Bullet(id(b[0]), id(b[1]), integer(b[2]), integer(b[3]), facing);
        }).toList();
        List<GameSnapshot.Pickup> pickups = f.length == 13 ? List.of()
                : Arrays.stream(rows(f[13], MAX_PICKUPS)).map(row -> {
                    String[] p = columns(row, 4);
                    return new GameSnapshot.Pickup(p[0], integer(p[1]), integer(p[2]), Long.parseLong(p[3]));
                }).toList();
        List<GameSnapshot.ItemOffer> offers = !runItems ? List.of() : Arrays.stream(rows(f[15], 12)).map(row -> {
            String[] offer = columns(row, 6);
            MvpItemCatalog.find(offer[1]);
            return new GameSnapshot.ItemOffer(offer[0], offer[1], integer(offer[2]), integer(offer[3]),
                    Long.parseLong(offer[4]), offer[5].equals("-") ? null : id(offer[5]));
        }).toList();
        GameSnapshot game = new GameSnapshot(Long.parseLong(f[7]), GameSnapshot.Phase.valueOf(f[8]), integer(f[9]),
                players, monsters, bullets, pickups, f.length >= 15 ? dungeon(f[14]) : null, offers);
        return new VerifiedSnapshot(integer(f[1]), id(f[2]), f[3], f[4], Long.parseLong(f[5]), f[6], game);
    }

    private static GameSnapshot.RoomVisit visit(String roomId, String number) {
        return new GameSnapshot.RoomVisit(roomId, Long.parseLong(number));
    }

    private static String dungeon(GameSnapshot.Dungeon dungeon) {
        // The immutable layout is sent in STAGE_STARTED. Only progress is repeated in snapshots.
        if (dungeon.visitedRooms().size() > DungeonLayout.MAX_ROOMS) { throw badFormat(); }
        return dungeon.current().roomId() + "," + dungeon.current().number()
                + "," + dungeon.visitedRooms().stream().sorted().collect(Collectors.joining(";"))
                + "," + dungeon.clearedRooms().stream().sorted().collect(Collectors.joining(";"));
    }

    private static GameSnapshot.Dungeon dungeon(String field) {
        String[] fields = columns(field, 4);
        return new GameSnapshot.Dungeon(visit(fields[0], fields[1]), roomIds(fields[2]), roomIds(fields[3]));
    }

    private static Set<String> roomIds(String field) {
        List<String> rooms = List.of(rows(field, DungeonLayout.MAX_ROOMS));
        ContractIds.distinct(rooms, "dungeon room IDs");
        return Set.copyOf(rooms);
    }

    private static void checkCounts(GameSnapshot snapshot) {
        if (snapshot.players().size() > 2 || snapshot.monsters().size() > MAX_MONSTERS
                || snapshot.bullets().size() > MAX_BULLETS || snapshot.pickups().size() > MAX_PICKUPS) { throw badFormat(); }
    }

    static String checkedFrame(String frame) {
        if (!NetworkSecurity.validFrame(frame)) { throw badFormat(); }
        return frame;
    }

    static String[] fields(String frame) { return checkedFrame(frame).split("\\|", -1); }
    static String base64(byte[] bytes) { return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    static byte[] bytes(String text) { return Base64.getUrlDecoder().decode(text); }

    static String text(String field) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes(field))).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 field", e);
        }
    }

    static void requireLength(String[] fields, int length) {
        if (fields.length != length) { throw badFormat(); }
    }

    private static String[] rows(String rows, int max) {
        String[] values = rows.isEmpty() ? new String[0] : rows.split(";", -1);
        if (values.length > max) { throw badFormat(); }
        return values;
    }

    private static String[] columns(String row, int size) {
        String[] columns = row.split(",", -1);
        requireLength(columns, size);
        return columns;
    }

    private static boolean flag(String value) {
        return switch (value) {
            case "1" -> true;
            case "0" -> false;
            default -> throw badFormat();
        };
    }

    private static String id(String value) {
        if (value.length() > 20) { throw badFormat(); }
        return value;
    }

    private static int integer(String value) { return Integer.parseInt(value); }
    private static IllegalArgumentException badFormat() { return new IllegalArgumentException("Invalid room protocol frame"); }
}
