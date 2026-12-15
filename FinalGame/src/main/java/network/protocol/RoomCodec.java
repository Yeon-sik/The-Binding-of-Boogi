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
        // 서버 응답과 대응시킬 요청 번호를 반환한다.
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

        // 옷장 전송 형식이 지정한 외형 아이템을 지원하는지 확인한다.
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
        // 재접속 대기 중인 플레이어 ID와 남은 초를 검사한다.
        Away {
            ContractIds.player(playerId);
            if (seconds < 0 || seconds > 3600) { throw badFormat(); }
        }
    }

    record RoomInfo(String roomId, String name, int members, LobbySnapshot.Phase phase) {
        // 방 목록 항목의 ID, 이름, 인원, 상태를 검사한다.
        RoomInfo {
            ContractIds.room(roomId);
            roomName(name);
            if (members < 0 || members > 2 || phase == null) { throw badFormat(); }
        }
    }

    private RoomCodec() { }

    // 현재 서버가 처리할 수 있는 방 프로토콜인지 확인한다.
    static boolean supports(String version) { return VERSION.equals(version) || dungeonProtocol(version); }
    // 던전 모드를 지원하는 프로토콜 버전인지 확인한다.
    static boolean dungeonProtocol(String version) { return DUNGEON_VERSION.equals(version) || ITEM_VERSION.equals(version); }

    // 방이나 게임 요청 프레임을 읽어 해당 요청 타입을 만든다.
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

    // 장착 외형 정보를 옷장 버전에 맞는 문자열로 바꾼다.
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

    // 옷장 형식에 따라 전송 문자열에서 착용 중인 외형을 읽는다.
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

    // 장착 여부를 전송할 0 또는 1로 바꾼다.
    private static String bit(boolean set) { return set ? "1" : "0"; }

    // Existing clients and servers use this command token for the same achievement reward.
    private static final String LEGACY_BLACK_SHELL = "WOODEN_SHELL";

    // 외형 아이템을 호환되는 전송 코드로 바꾼다.
    static String costumeCode(MatchStore.Item item) {
        return item == MatchStore.Item.BLACK_SHELL ? LEGACY_BLACK_SHELL : item.name();
    }

    // 전송 코드에서 외형 아이템 종류를 찾는다.
    private static MatchStore.Item costumeItem(String code) {
        return code.equals(LEGACY_BLACK_SHELL) ? MatchStore.Item.BLACK_SHELL : MatchStore.Item.valueOf(code);
    }

    // 등껍질 색을 전송용 숫자로 바꾼다.
    static String shellCode(PlayerOutfit.Shell shell) {
        return switch (shell) {
            case BASIC -> "0";
            case GREEN -> "1";
            case BLACK -> "2";
        };
    }

    // 프로토콜이 지원하는 등껍질 색을 숫자에서 읽는다.
    private static PlayerOutfit.Shell shell(String value, boolean achievementShells) {
        if (achievementShells && value.equals("2")) { return PlayerOutfit.Shell.BLACK; }
        return flag(value) ? PlayerOutfit.Shell.GREEN : PlayerOutfit.Shell.BASIC;
    }

    private static final List<MatchStore.Item> MODERN_REWARDS = List.of(
            MatchStore.Item.GOLDEN_PAPER, MatchStore.Item.VIOLET_AURA, MatchStore.Item.STAR_STEPS);

    // 보유 아이템과 장착 외형을 옷장 응답으로 만든다.
    static String wardrobe(MatchStore.Wardrobe wardrobe, WardrobeFormat format) {
        String owned = bit(wardrobe.crownOwned()) + bit(wardrobe.mintOwned());
        if (format != WardrobeFormat.LEGACY) {
            for (var reward : MODERN_REWARDS) { owned += bit(wardrobe.owns(reward)); }
        }
        if (format == WardrobeFormat.SHELLS) { owned += bit(wardrobe.owns(MatchStore.Item.BLACK_SHELL)); }
        return "0," + owned + "," + outfit(wardrobe.equipped(), format);
    }

    // 서버 응답에서 보유 외형과 장착 외형을 복원한다.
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

    // 현재 경기의 식별 정보와 조작을 게임 입력 프레임으로 바꾼다.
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

    // UTF-8 문자열을 URL 안전 Base64로 바꾼다.
    static String encoded(String value) { return base64(value.getBytes(StandardCharsets.UTF_8)); }

    // 계정 태그와 닉네임을 프로필 응답으로 만든다.
    static String profile(AccountProfile value) {
        return value.tag() + ":" + (value.nickname() == null ? "" : encoded(value.nickname()));
    }

    // 프로필 응답에서 태그와 닉네임을 복원한다.
    static AccountProfile profile(String field) {
        String[] pair = field.split(":", -1);
        requireLength(pair, 2);
        return new AccountProfile(pair[1].isEmpty() ? null : text(pair[1]), pair[0]);
    }

    // 아이디와 비밀번호를 인코딩해 인증 요청 프레임을 만든다.
    static String credentials(String command, long id, String username, String password) {
        return command + "|" + id + "|" + base64(username.getBytes(StandardCharsets.UTF_8))
                + "|" + base64(password.getBytes(StandardCharsets.UTF_8));
    }

    // 귓속말 대상의 계정 태그를 추출하고 정규화한다.
    static String whisperTarget(String raw) {
        String target = raw.toUpperCase(java.util.Locale.ROOT);
        int hash = target.indexOf('#');
        if (hash >= 0) { target = target.substring(hash); }
        return target.matches("#[A-Z0-9]{8}") ? target : chatSource(target, true);
    }

    // 귓속말 대상과 내용을 검증해 전송 프레임을 만든다.
    static String whisper(long id, String room, String target, String message) {
        return checkedFrame("WHISPER|" + id + "|" + room + "|" + whisperTarget(target) + "|" + encoded(chatText(message)));
    }

    // 발신자, 방 ID, 채팅 내용을 채팅 프레임으로 만든다.
    static String chatFrame(String sourceId, String roomId, String message) {
        return checkedFrame("ROOM_CHAT|" + sourceId + "|" + roomId + "|"
                + base64(chatText(message).getBytes(StandardCharsets.UTF_8)));
    }

    // 전송용 문자열을 디코딩하고 채팅 규칙을 검사한다.
    static String decodeChat(String field) { return chatText(text(field)); }

    // 전송용 문자열을 디코딩하고 방 이름을 검사한다.
    static String decodeRoomName(String field) { return roomName(text(field)); }

    // 관전자 ID 형식을 검증한다.
    static String spectator(String id) {
        if (id == null || !SPECTATOR.matcher(id).matches()) { throw badFormat(); }
        return id;
    }

    // 문자열이 관전자 ID 형식인지 확인한다.
    static boolean isSpectator(String id) { return id != null && SPECTATOR.matcher(id).matches(); }

    /** 방 안의 참가자 또는 관전자 식별자. */
    static String chatSource(String id, boolean spectators) {
        return spectators && isSpectator(id) ? id : ContractIds.player(id);
    }

    // 재접속 대기 중인 플레이어 목록을 프레임으로 만든다.
    static String presenceFrame(String roomId, List<Away> away) {
        if (away.size() > 2) { throw badFormat(); }
        return checkedFrame("PRESENCE|" + ContractIds.room(roomId) + "|" + away.stream()
                .map(entry -> entry.playerId() + ":" + entry.seconds()).collect(Collectors.joining(";")));
    }

    // 수신 프레임을 재접속 대기 목록으로 복원한다.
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

    // 팀 신호의 방, 보낸 사람, 위치, 대상을 프레임에 담는다.
    static String signalFrame(String roomId, TeamSignal signal) {
        return checkedFrame("SIGNAL|" + ContractIds.room(roomId) + "|" + signal.playerId() + "|" + signal.kind()
                + "|" + signal.x() + "|" + signal.y() + "|" + (signal.targetId() == null ? "" : signal.targetId()));
    }

    // 수신 프레임을 유효한 팀 신호로 복원한다.
    static TeamSignal signal(String frame) {
        String[] f = fields(frame);
        requireLength(f, 7);
        if (!f[0].equals("SIGNAL")) { throw badFormat(); }
        int x = integer(f[4]);
        int y = integer(f[5]);
        if (x < -64 || y < -64 || x > 4096 || y > 4096) { throw badFormat(); }
        return new TeamSignal(f[2], TeamSignal.Kind.valueOf(f[3]), x, y, f[6].isEmpty() ? null : f[6]);
    }

    // 채팅 내용의 공백, 글자 수, 프레임 규칙을 검사한다.
    private static String chatText(String message) {
        if (!NetworkSecurity.validFrame(message) || message.isBlank()
                || message.codePointCount(0, message.length()) > GameProtocol.MAX_CHAT_CHARS) { throw badFormat(); }
        return message;
    }

    // 요청 번호와 결과를 서버 응답 한 줄로 만든다.
    static String result(long id, String status, String value) {
        return "RESULT|" + id + "|" + status + "|" + value;
    }

    // 방 이름의 공백, 문자 수, 바이트 길이를 검사한다.
    static String roomName(String name) {
        if (name == null || name.isBlank() || !name.equals(name.strip())
                || name.codePointCount(0, name.length()) > 32
                || name.getBytes(StandardCharsets.UTF_8).length > 96
                || name.codePoints().anyMatch(Character::isISOControl)) { throw badFormat(); }
        return name;
    }

    // 방 목록을 클라이언트에서 읽을 전송 문자열로 만든다.
    static String roomList(List<RoomInfo> rooms) {
        if (rooms.size() > MAX_ROOMS) { throw badFormat(); }
        String value = rooms.stream().map(room -> room.roomId() + "," + room.members() + "," + room.phase()
                + "," + base64(room.name().getBytes(StandardCharsets.UTF_8))).collect(Collectors.joining(";"));
        checkedFrame(result(Long.MAX_VALUE, "OK", value));
        return value;
    }

    // 수신 문자열에서 방 목록을 복원한다.
    static List<RoomInfo> roomList(String value) {
        List<RoomInfo> rooms = Arrays.stream(rows(value, MAX_ROOMS)).map(row -> {
            String[] f = columns(row, 4);
            return new RoomInfo(id(f[0]), text(f[3]), integer(f[1]), LobbySnapshot.Phase.valueOf(f[2]));
        }).toList();
        ContractIds.distinct(rooms.stream().map(RoomInfo::roomId).toList(), "room IDs");
        return rooms;
    }

    // 대기실의 상태와 참가자 준비 여부를 프레임으로 만든다.
    static String lobby(LobbySnapshot lobby) {
        return "LOBBY|" + lobby.roomId() + "|" + lobby.phase() + "|" + lobby.members().stream()
                .map(member -> member.playerId() + "," + (member.ready() ? "1" : "0"))
                .collect(Collectors.joining(";"));
    }

    // 수신 프레임에서 대기실 상태를 복원한다.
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

    // 인벤토리 정보 없이 검증 스냅샷을 프레임으로 만든다.
    static String snapshot(VerifiedSnapshot view) {
        return snapshot(view, false);
    }

    // 인벤토리 지원 여부에 맞게 스냅샷을 프레임으로 만든다.
    static String snapshot(VerifiedSnapshot view, boolean inventory) {
        return snapshot(view, inventory, true);
    }

    // 현재 규칙과 이전 기본 던전 체크포인트의 아이템 확장을 모두 읽는다.
    private static boolean supportsDungeonItems(String rulesVersion) {
        return rulesVersion.equals(MvpGameModule.RANDOM_PLAN.rulesVersion()) || rulesVersion.equals("mvp-random-rooms-gold-2");
    }

    // 기본 던전 규칙의 스냅샷에 드롭·황금방 보상이나 획득 아이템이 있는지 확인한다.
    static boolean hasDrops(VerifiedSnapshot view) {
        return supportsDungeonItems(view.rulesVersion())
                && (!view.game().itemOffers().isEmpty() || view.game().players().stream().anyMatch(p -> !p.items().isEmpty()));
    }

    // 지원 기능에 맞는 게임 상태와 원장 정보를 스냅샷 프레임으로 만든다.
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

    // 스냅샷 프레임의 각 필드를 검증해 게임 상태를 복원한다.
    static VerifiedSnapshot snapshot(String frame) {
        String[] f = fields(frame);
        if (f.length < 13 || f.length > 16) { throw badFormat(); }
        if (!f[0].equals("SNAPSHOT")) { throw badFormat(); }
        boolean runItems = f[4].equals(MvpGameModule.ITEM_PLAN.rulesVersion())
                || supportsDungeonItems(f[4]) && f.length == 16;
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

    // 방 ID와 전송된 회차로 방 방문 정보를 만든다.
    private static GameSnapshot.RoomVisit visit(String roomId, String number) {
        return new GameSnapshot.RoomVisit(roomId, Long.parseLong(number));
    }

    // 현재 방과 발견 및 정리한 방을 전송 문자열로 바꾼다.
    private static String dungeon(GameSnapshot.Dungeon dungeon) {
        // The immutable layout is sent in STAGE_STARTED. Only progress is repeated in snapshots.
        if (dungeon.visitedRooms().size() > DungeonLayout.MAX_ROOMS) { throw badFormat(); }
        return dungeon.current().roomId() + "," + dungeon.current().number()
                + "," + dungeon.visitedRooms().stream().sorted().collect(Collectors.joining(";"))
                + "," + dungeon.clearedRooms().stream().sorted().collect(Collectors.joining(";"));
    }

    // 전송 문자열에서 던전 방문과 정리 기록을 복원한다.
    private static GameSnapshot.Dungeon dungeon(String field) {
        String[] fields = columns(field, 4);
        return new GameSnapshot.Dungeon(visit(fields[0], fields[1]), roomIds(fields[2]), roomIds(fields[3]));
    }

    // 중복이 없는 던전 방 ID 집합을 읽는다.
    private static Set<String> roomIds(String field) {
        List<String> rooms = List.of(rows(field, DungeonLayout.MAX_ROOMS));
        ContractIds.distinct(rooms, "dungeon room IDs");
        return Set.copyOf(rooms);
    }

    // 공개 스냅샷의 개체 수가 전송 상한 안인지 확인한다.
    private static void checkCounts(GameSnapshot snapshot) {
        if (snapshot.players().size() > 2 || snapshot.monsters().size() > MAX_MONSTERS
                || snapshot.bullets().size() > MAX_BULLETS || snapshot.pickups().size() > MAX_PICKUPS) { throw badFormat(); }
    }

    // 메시지가 한 줄 프레임의 길이와 문자 규칙을 지키는지 확인한다.
    static String checkedFrame(String frame) {
        if (!NetworkSecurity.validFrame(frame)) { throw badFormat(); }
        return frame;
    }

    // 한 줄 프레임을 구분자로 나누고 빈 필드도 보관한다.
    static String[] fields(String frame) { return checkedFrame(frame).split("\\|", -1); }
    // 바이트를 패딩 없는 URL 안전 Base64로 바꾼다.
    static String base64(byte[] bytes) { return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    // URL 안전 Base64 문자열을 바이트로 디코딩한다.
    static byte[] bytes(String text) { return Base64.getUrlDecoder().decode(text); }

    // Base64 필드에서 올바른 UTF-8 문자열을 읽는다.
    static String text(String field) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes(field))).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 field", e);
        }
    }

    // 프레임에 예상한 필드 수가 있는지 확인한다.
    static void requireLength(String[] fields, int length) {
        if (fields.length != length) { throw badFormat(); }
    }

    // 전송된 목록을 행으로 나누고 개수 제한을 검사한다.
    private static String[] rows(String rows, int max) {
        String[] values = rows.isEmpty() ? new String[0] : rows.split(";", -1);
        if (values.length > max) { throw badFormat(); }
        return values;
    }

    // 한 행을 열로 나누고 예상한 열 개수를 검사한다.
    private static String[] columns(String row, int size) {
        String[] columns = row.split(",", -1);
        requireLength(columns, size);
        return columns;
    }

    // 전송 값 0 또는 1을 불리언 값으로 바꾼다.
    private static boolean flag(String value) {
        return switch (value) {
            case "1" -> true;
            case "0" -> false;
            default -> throw badFormat();
        };
    }

    // 전송된 식별자의 길이 제한을 검사한다.
    private static String id(String value) {
        if (value.length() > 20) { throw badFormat(); }
        return value;
    }

    // 숫자 필드를 정수로 해석한다.
    private static int integer(String value) { return Integer.parseInt(value); }
    // 잘못된 방 프로토콜 형식을 나타내는 예외를 만든다.
    private static IllegalArgumentException badFormat() { return new IllegalArgumentException("Invalid room protocol frame"); }
}
