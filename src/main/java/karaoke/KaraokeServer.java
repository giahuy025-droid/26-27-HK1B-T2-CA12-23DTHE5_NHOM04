package karaoke;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class KaraokeServer {

    private static final String DEFAULT_ROOM = "default";

    static class Member {
        final short id;
        final short roomId;
        final int token;
        final String name;
        final int token;
        final PrintWriter out;
        final TreeMap<Integer, byte[]> timedVoice = new TreeMap<>();
        volatile SocketAddress udpAddr;
        volatile Room room;
        volatile int readySongIdx = -1;
        volatile int startedPickSeq = -1;
        int rxSeq = 0;

        Member(short id, String name, int token, PrintWriter out) {
            this.id = id;
            this.roomId = roomId;
            this.token = token;
            this.name = name;
            this.token = token;
            this.out = out;
        }
    }

    static class QueueItem {
        final int songIdx;
        final String title;
        volatile boolean playing;

        QueueItem(int songIdx, String title, boolean playing) {
            this.songIdx = songIdx;
            this.title = title;
            this.playing = playing;
        }
    }

    static class Room {
        final String name;
        final String password;
        final Map<Short, Member> members = new ConcurrentHashMap<>();
        final List<QueueItem> queue = new ArrayList<>();
        volatile int activeQueueIndex = -1;
        volatile int currentSongIdx = -1;
        volatile String currentSongTitle;
        volatile byte[] currentSongPcm;
        volatile byte[] currentSongVideo;
        volatile String currentSongLyricsBase64;
        volatile String currentSongBgBase64;
        volatile boolean songLoading = false;
        volatile boolean songPlaying = false;
        volatile boolean songPaused = false;
        volatile int songPosBytes = 0;
        volatile int playbackBaseOffsetMs = 0;
        volatile long playbackStartNanos = 0L;
        volatile int songPickSeq = 0;
        int mixSeq = 0;

        Room(String name, String password) {
            this.name = name;
            this.password = password == null ? "" : password;
        }

        boolean isLocked() {
            return !password.isEmpty();
        }

        String userList() {
            return members.values().stream().map(m -> m.name).sorted().collect(Collectors.joining(","));
        }

        synchronized String queuePayload() {
            if (queue.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < queue.size(); i++) {
                if (i > 0) sb.append(';');
                QueueItem it = queue.get(i);
                sb.append(it.songIdx).append('|').append(it.title).append('|').append(it.playing ? '1' : '0');
            }
            return sb.toString();
        }

        int currentOffsetMs() {
            byte[] pcm = currentSongPcm;
            if (currentSongIdx < 0 || pcm == null) return 0;
            int maxMs = (pcm.length + AudioConfig.BYTES_PER_MS - 1) / AudioConfig.BYTES_PER_MS;
            int ms;
            if (songPlaying && !songPaused) {
                long elapsed = Math.max(0L, (System.nanoTime() - playbackStartNanos) / 1_000_000L);
                ms = playbackBaseOffsetMs + (int) Math.min(Integer.MAX_VALUE - playbackBaseOffsetMs, elapsed);
            } else {
                ms = playbackBaseOffsetMs;
            }
            return Math.max(0, Math.min(ms, maxMs));
        }

        void broadcastText(String msg) {
            for (Member m : members.values()) {
                m.out.println(msg);
            }
        }

        synchronized void clearQueuePlayingFlags() {
            for (QueueItem it : queue) {
                it.playing = false;
            }
            activeQueueIndex = -1;
        }

        synchronized void clearSongState() {
            songPickSeq++;
            songLoading = false;
            songPlaying = false;
            songPaused = false;
            songPosBytes = 0;
            playbackBaseOffsetMs = 0;
            playbackStartNanos = 0L;
            currentSongIdx = -1;
            currentSongTitle = null;
            currentSongPcm = null;
            currentSongVideo = null;
            currentSongLyricsBase64 = null;
            currentSongBgBase64 = null;
            clearQueuePlayingFlags();
        }
    }

    private final Map<Short, Member> members = new ConcurrentHashMap<>();
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final List<Path> songs = new ArrayList<>();
    private volatile int localSongCount = 0;
    private volatile Path songsDir = Paths.get("songs");
    private final Path onlineCacheDir = Paths.get("online_cache");
    private final Map<String, String> accounts = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> friendsMap = new ConcurrentHashMap<>();
    private final Map<String, List<String>> historyMap = new ConcurrentHashMap<>();
    private final OnlineSongService onlineSongService = new OnlineSongService();
    private final ExecutorService onlinePool = Executors.newFixedThreadPool(3);
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final SecureRandom random = new SecureRandom();
    private DatagramSocket udp;

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "songs");
        new KaraokeServer().start(dir);
    }

    private void start(Path dir) throws Exception {
        this.songsDir = dir;
        loadSongs(dir);
        this.localSongCount = songs.size();
        loadAccountsAndFriends();
        rooms.put(DEFAULT_ROOM, new Room(DEFAULT_ROOM, ""));

        udp = new DatagramSocket(AudioConfig.UDP_PORT);
        Thread rx = new Thread(this::udpLoop, "udp-rx");
        rx.setDaemon(true);
        rx.start();

        Thread mix = new Thread(this::mixLoop, "audio-mix");
        mix.setDaemon(true);
        mix.start();

        Thread fileTcp = new Thread(this::fileLoop, "file-tcp");
        fileTcp.setDaemon(true);
        fileTcp.start();

        try (ServerSocket tcp = new ServerSocket(Protocol.TCP_PORT)) {
            System.out.println("Server started: TCP " + Protocol.TCP_PORT + ", FILE " + Protocol.FILE_PORT
                    + ", UDP " + AudioConfig.UDP_PORT + ", " + songs.size() + " songs in " + dir.toAbsolutePath());
            while (true) {
                Socket s = tcp.accept();
                Thread h = new Thread(() -> handle(s), "client-" + s.getRemoteSocketAddress());
                h.setDaemon(true);
                h.start();
            }
        }
    }

    private void loadSongs(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            System.out.println("Songs folder not found: " + dir.toAbsolutePath());
            return;
        }
        try (Stream<Path> st = Files.list(dir)) {
            // Chỉ quét file .wav trực tiếp trong thư mục songs/, bỏ qua thư mục con như nen/
            st.filter(Files::isRegularFile)
              .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".wav"))
              .sorted()
              .forEach(songs::add);
        }
    }

    private int generateToken() {
        int t;
        do {
            t = random.nextInt();
        } while (t == 0);
        return t;
    }

    /** Xác thực token + địa chỉ UDP đã đăng ký và đưa khung giọng hát vào hàng đợi của thành viên. */
    private void udpLoop() {
        byte[] buf = new byte[2048];
        while (true) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                udp.receive(p);
                AudioPacket ap = AudioPacket.parse(p.getData(), p.getLength());
                if (ap == null) continue;

                Member m = members.get(ap.userId);
                if (m == null || m.token != ap.token || m.room == null) continue;

                SocketAddress sender = p.getSocketAddress();
                if (m.udpAddr == null) {
                    m.udpAddr = sender;
                } else if (!m.udpAddr.equals(sender)) {
                    // Chặn gói UDP giả mạo từ địa chỉ khác với phiên đã đăng ký
                    continue;
                }

                if (ap.payload.length == AudioConfig.FRAME_BYTES) {
                    synchronized (m.timedVoice) {
                        m.timedVoice.put(ap.timestamp, ap.payload);
                        while (m.timedVoice.size() > 10) {
                            m.timedVoice.pollFirstEntry();
                        }
                    }
                }
            } catch (IOException e) {
                System.out.println("UDP error: " + e);
            }
        }
    }

    /** Cứ mỗi 20 ms cập nhật tiến độ phát và trộn riêng giọng hát của người khác cho từng thành viên (tránh vọng tiếng). */
    private void mixLoop() {
        long next = System.nanoTime();
        List<Member> activeSenders = new ArrayList<>();
        List<byte[]> senderFrames = new ArrayList<>();
        List<byte[]> targetFrames = new ArrayList<>();
        while (true) {
            for (Room r : rooms.values()) {
                byte[] pcm = r.currentSongPcm;
                if (r.songPlaying && !r.songPaused && pcm != null) {
                    long elapsedBytes = (long) r.currentOffsetMs() * AudioConfig.BYTES_PER_MS;
                    r.songPosBytes = (int) Math.min(pcm.length, elapsedBytes);
                    if (elapsedBytes >= pcm.length) {
                        onSongFinished(r);
                    }
                }
                activeSenders.clear();
                senderFrames.clear();
                for (Member m : r.members.values()) {
                    byte[] voice = m.voiceQueue.poll();
                    if (voice != null) {
                        activeSenders.add(m);
                        senderFrames.add(voice);
                    }
                }
                if (!activeSenders.isEmpty()) {
                    for (Member target : r.members.values()) {
                        if (target.udpAddr == null) continue;
                        targetFrames.clear();
                        for (int i = 0; i < activeSenders.size(); i++) {
                            if (activeSenders.get(i) != target) {
                                targetFrames.add(senderFrames.get(i));
                            }
                        }
                        if (!targetFrames.isEmpty()) {
                            byte[] out = targetFrames.size() == 1 ? targetFrames.get(0) : mixFrames(targetFrames);
                            sendAudioToMember(target, out, target.rxSeq, target.rxSeq * AudioConfig.FRAME_MS);
                            target.rxSeq++;
                        }
                    }
                }
            }
            next += AudioConfig.FRAME_MS * 1_000_000L;
            long wait = next - System.nanoTime();
            if (wait > 0) {
                try {
                    Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } else if (wait < -AudioConfig.FRAME_MS * 5_000_000L) {
                next = System.nanoTime();
            }
        }
    }

    /** Cộng các khung PCM 16-bit little-endian và giới hạn biên độ tránh méo tiếng. */
    private static byte[] mixFrames(List<byte[]> frames) {
        byte[] out = new byte[AudioConfig.FRAME_BYTES];
        for (int i = 0; i < out.length; i += 2) {
            int sum = 0;
            for (byte[] f : frames) {
                short s = (short) ((f[i] & 0xFF) | (f[i + 1] << 8));
                sum += s;
            }
            if (sum > 32767) sum = 32767;
            else if (sum < -32768) sum = -32768;
            out[i] = (byte) (sum & 0xFF);
            out[i + 1] = (byte) ((sum >> 8) & 0xFF);
        }
        return out;
    }

    private void handle(Socket s) {
        Member me = null;
        try (s;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8),
                     true)) {
            String line;
            while ((line = in.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\s+", 2);
                String cmd = parts[0].toUpperCase();
                String arg = parts.length > 1 ? parts[1] : "";

                if (cmd.equals("ROOMS")) {
                    out.println("ROOMLIST " + roomList());
                } else if (cmd.equals(Protocol.CMD_REGISTER)) {
                    handleRegister(arg, out);
                } else if (cmd.equals(Protocol.CMD_LOGIN)) {
                    handleLogin(arg, out);
                } else if (cmd.equals(Protocol.CMD_FRIENDS)) {
                    String owner = !arg.isBlank() ? arg.trim() : (me != null ? me.name : "");
                    out.println("FRIENDLIST " + friendListPayload(owner));
                } else if (cmd.equals(Protocol.CMD_FRIEND_ADD)) {
                    handleFriendUpdate(me, arg, true, out);
                } else if (cmd.equals(Protocol.CMD_FRIEND_REMOVE)) {
                    handleFriendUpdate(me, arg, false, out);
                } else if (cmd.equals(Protocol.CMD_HISTORY)) {
                    String owner = !arg.isBlank() ? arg.trim() : (me != null ? me.name : "");
                    out.println("HISTORYLIST " + historyPayload(owner));
                } else if (cmd.equals(Protocol.CMD_SCORE_ADD)) {
                    handleScoreAdd(me, arg, out);
                } else if (cmd.equals("CREATE")) {
                    createRoom(arg, out);
                } else if (cmd.equals("JOIN")) {
                    if (me != null) {
                        out.println("ERR Already joined");
                        continue;
                    }
                    me = joinRoom(arg, out);
                } else if (me == null) {
                    out.println("ERR Please JOIN first");
                } else if (cmd.equals("SONGS")) {
                    out.println("SONGLIST " + songList());
                } else if (cmd.equals(Protocol.CMD_ONLINE_SEARCH)) {
                    handleOnlineSearch(arg, out);
                } else if (cmd.equals(Protocol.CMD_ONLINE_ADD)) {
                    handleOnlineAdd(me.room, arg, out);
                } else if (cmd.equals("QUEUE_ADD")) {
                    queueAdd(me.room, arg, out);
                } else if (cmd.equals("QUEUE_REMOVE")) {
                    queueRemove(me.room, arg, out);
                } else if (cmd.equals("QUEUE_PLAY")) {
                    queuePlay(me.room, arg, out);
                } else if (cmd.equals("PICK")) {
                    pick(me.room, arg, out);
                } else if (cmd.equals("READY")) {
                    markReady(me, arg);
                } else if (cmd.equals("PAUSE")) {
                    pauseSong(me.room, out);
                } else if (cmd.equals("RESUME")) {
                    resumeSong(me.room, out);
                } else if (cmd.equals("STOP")) {
                    stopSong(me.room, out);
                } else if (cmd.equals("LEAVE")) {
                    break;
                } else {
                    out.println("ERR Invalid command");
                }
            }
        } catch (IOException e) {
            // client ngắt kết nối đột ngột
        } finally {
            if (me != null) {
                removeMember(me);
            }
        }
    }

    private void handleRegister(String arg, PrintWriter out) {
        String[] p = arg.trim().split("\\s+", 2);
        if (p.length < 2 || p[0].isEmpty() || p[1].isEmpty()) {
            out.println("ERR Vui long nhap day du ten tai khoan va mat khau");
            return;
        }
        String user = p[0];
        String passHash = sha256(p[1]);
        if (accounts.putIfAbsent(user, passHash) != null) {
            out.println("ERR Tai khoan da ton tai");
            return;
        }
        saveAccounts();
        out.println("REGISTERED " + user);
    }

    private void handleLogin(String arg, PrintWriter out) {
        String[] p = arg.trim().split("\\s+", 2);
        if (p.length < 2 || p[0].isEmpty() || p[1].isEmpty()) {
            out.println("ERR Vui long nhap day du ten tai khoan va mat khau");
            return;
        }
        String user = p[0];
        String stored = accounts.get(user);
        if (stored == null || !stored.equals(sha256(p[1]))) {
            out.println("ERR Sai ten tai khoan hoac mat khau");
            return;
        }
        out.println("LOGGED_IN " + user);
    }

    private void handleFriendUpdate(Member me, String arg, boolean add, PrintWriter out) {
        String[] p = arg.trim().split("\\s+");
        String owner;
        String friendName;
        if (p.length >= 2) {
            owner = p[0];
            friendName = p[1];
        } else if (p.length == 1 && !p[0].isEmpty() && me != null) {
            owner = me.name;
            friendName = p[0];
        } else {
            out.println("ERR Thieu ten ban be");
            return;
        }
        if (owner.equalsIgnoreCase(friendName)) {
            out.println("ERR Khong the tu ket ban voi chinh minh");
            return;
        }
        Set<String> set = friendsMap.computeIfAbsent(owner, k -> ConcurrentHashMap.newKeySet());
        if (add) {
            set.add(friendName);
        } else {
            set.removeIf(f -> f.equalsIgnoreCase(friendName));
        }
        saveFriends();
        out.println("FRIENDLIST " + friendListPayload(owner));
    }

    private String friendListPayload(String owner) {
        if (owner == null || owner.isBlank()) return "";
        Set<String> set = friendsMap.get(owner);
        if (set == null || set.isEmpty()) return "";
        List<String> sorted = new ArrayList<>(set);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        List<String> entries = new ArrayList<>(sorted.size());
        for (String f : sorted) {
            String roomName = "";
            boolean online = false;
            for (Member m : members.values()) {
                if (m.name.equalsIgnoreCase(f) && m.room != null) {
                    online = true;
                    roomName = m.room.name;
                    break;
                }
            }
            entries.add(f + "|" + (online ? "1" : "0") + "|" + roomName);
        }
        return String.join(";", entries);
    }

    private void handleScoreAdd(Member me, String arg, PrintWriter out) {
        String[] p = arg.trim().split("\\s+", 3);
        String owner;
        int score;
        String titleB64;
        if (p.length >= 3) {
            owner = p[0];
            try {
                score = Integer.parseInt(p[1]);
            } catch (NumberFormatException e) {
                out.println("ERR Invalid score");
                return;
            }
            titleB64 = p[2];
        } else if (p.length == 2 && me != null) {
            owner = me.name;
            try {
                score = Integer.parseInt(p[0]);
            } catch (NumberFormatException e) {
                out.println("ERR Invalid score");
                return;
            }
            titleB64 = p[1];
        } else {
            out.println("ERR Invalid SCORE_ADD");
            return;
        }
        score = Math.max(0, Math.min(100, score));
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm"));
        String entry = stamp + "|" + score + "|" + titleB64;
        List<String> list = historyMap.computeIfAbsent(owner, k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            list.add(0, entry);
            while (list.size() > 50) {
                list.remove(list.size() - 1);
            }
        }
        saveHistory();
        out.println("SCORE_OK");
    }

    private String historyPayload(String owner) {
        if (owner == null || owner.isBlank()) return "";
        List<String> list = historyMap.get(owner);
        if (list == null || list.isEmpty()) return "";
        synchronized (list) {
            return String.join(";", list);
        }
    }

    private void loadAccountsAndFriends() {
        try {
            Files.createDirectories(onlineCacheDir);
            Path accPath = onlineCacheDir.resolve("accounts.dat");
            if (Files.isRegularFile(accPath)) {
                for (String line : Files.readAllLines(accPath, StandardCharsets.UTF_8)) {
                    String[] p = line.split("\\|", 2);
                    if (p.length == 2 && !p[0].isEmpty()) {
                        accounts.put(p[0], p[1]);
                    }
                }
            }
            Path frPath = onlineCacheDir.resolve("friends.dat");
            if (Files.isRegularFile(frPath)) {
                for (String line : Files.readAllLines(frPath, StandardCharsets.UTF_8)) {
                    String[] p = line.split("\\|", 2);
                    if (p.length == 2 && !p[0].isEmpty() && !p[1].isEmpty()) {
                        Set<String> set = ConcurrentHashMap.newKeySet();
                        for (String f : p[1].split(",")) {
                            if (!f.isBlank()) set.add(f.trim());
                        }
                        friendsMap.put(p[0], set);
                    }
                }
            }
            Path histPath = onlineCacheDir.resolve("history.dat");
            if (Files.isRegularFile(histPath)) {
                for (String line : Files.readAllLines(histPath, StandardCharsets.UTF_8)) {
                    String[] p = line.split("\t", 2);
                    if (p.length == 2 && !p[0].isEmpty() && !p[1].isEmpty()) {
                        List<String> list = Collections.synchronizedList(new ArrayList<>());
                        for (String item : p[1].split(";")) {
                            if (!item.isBlank()) list.add(item);
                        }
                        historyMap.put(p[0], list);
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private synchronized void saveHistory() {
        try {
            Files.createDirectories(onlineCacheDir);
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, List<String>> e : historyMap.entrySet()) {
                synchronized (e.getValue()) {
                    if (!e.getValue().isEmpty()) {
                        lines.add(e.getKey() + "\t" + String.join(";", e.getValue()));
                    }
                }
            }
            Files.write(onlineCacheDir.resolve("history.dat"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private synchronized void saveAccounts() {
        try {
            Files.createDirectories(onlineCacheDir);
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, String> e : accounts.entrySet()) {
                lines.add(e.getKey() + "|" + e.getValue());
            }
            Files.write(onlineCacheDir.resolve("accounts.dat"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private synchronized void saveFriends() {
        try {
            Files.createDirectories(onlineCacheDir);
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, Set<String>> e : friendsMap.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    lines.add(e.getKey() + "|" + String.join(",", e.getValue()));
                }
            }
            Files.write(onlineCacheDir.resolve("friends.dat"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private void createRoom(String arg, PrintWriter out) {
        String[] parts = arg.trim().split("\\s+", 2);
        String roomName = parts[0];
        String password = parts.length > 1 ? parts[1].trim() : "";
        if (roomName.isEmpty() || roomName.contains("|") || roomName.contains(";")) {
            out.println("ERR Invalid room name");
            return;
        }
        Room created = new Room(roomName, password);
        if (rooms.putIfAbsent(roomName, created) != null) {
            out.println("ERR Room already exists");
            return;
        }
        System.out.println("Room created: " + roomName + (created.isLocked() ? " (locked)" : " (public)"));
        out.println("CREATED " + roomName);
    }

    private Member joinRoom(String arg, PrintWriter out) {
        String[] parts = arg.trim().split("\\s+");
        String roomName;
        String userName;
        String password = "";

        if (parts.length == 0 || parts[0].isEmpty()) {
            roomName = DEFAULT_ROOM;
            userName = "User";
        } else if (parts.length == 1) {
            // Tương thích ngược: JOIN <tên> -> vào phòng mặc định
            roomName = DEFAULT_ROOM;
            userName = parts[0];
        } else {
            roomName = parts[0];
            userName = parts[1];
            password = parts.length >= 3 ? parts[2] : "";
        }

        Room room = rooms.get(roomName);
        if (room == null) {
            out.println("ERR Room not found");
            return null;
        }
        if (room.isLocked() && !room.password.equals(password)) {
            out.println("ERR Wrong room password");
            return null;
        }

        int token = generateToken();
        Member me = new Member((short) nextId.getAndIncrement(), userName, token, out);
        me.room = room;
        synchronized (room) {
            members.put(me.id, me);
            room.members.put(me.id, me);

            out.println("JOINED " + me.id + " " + token + " " + room.name);
            room.broadcastText("USERS " + room.userList());
            // Gửi trạng thái hàng chờ và bài đang phát/tạm dừng cho client vào sau (Late Join)
            out.println("QUEUE " + room.queuePayload());
            if (room.currentSongIdx >= 0 && room.currentSongPcm != null) {
                out.println("LOAD " + room.currentSongIdx + " " + room.currentSongPcm.length + " " + room.currentSongTitle);
                out.println(Protocol.RES_VIDEO + " " + room.currentSongIdx + " "
                        + (room.currentSongVideo != null ? room.currentSongVideo.length : 0));
                out.println(lyricsCommand(room.currentSongIdx, room.currentSongLyricsBase64));
                out.println(bgCommand(room.currentSongIdx, room.currentSongBgBase64));
                if (room.songPaused) {
                    out.println("PAUSED " + room.currentSongTitle);
                } else if (room.songPlaying) {
                    out.println("NOW " + room.currentSongTitle);
                }
            }
        }
        System.out.println(me.name + " joined room '" + room.name + "' (id=" + me.id + ")");
        return me;
    }

    private void removeMember(Member me) {
        members.remove(me.id);
        Room room = me.room;
        if (room != null) {
            synchronized (room) {
                room.members.remove(me.id);
                room.broadcastText("USERS " + room.userList());
                if (!DEFAULT_ROOM.equals(room.name) && room.members.isEmpty()) {
                    room.queue.clear();
                    room.clearSongState();
                    rooms.remove(room.name, room);
                    System.out.println("Closed empty room: " + room.name);
                }
            }
            System.out.println(me.name + " left room '" + room.name + "'");
        }
    }

    private String roomList() {
        return rooms.values().stream()
                .sorted(Comparator.comparing(r -> r.name))
                .map(r -> r.name + "|" + r.members.size() + "|" + (r.isLocked() ? 1 : 0))
                .collect(Collectors.joining(";"));
    }

    private String songList() {
        List<String> items = new ArrayList<>();
        synchronized (songs) {
            int limit = Math.min(localSongCount, songs.size());
            for (int i = 0; i < limit; i++) {
                String n = songs.get(i).getFileName().toString();
                items.add(i + "|" + n.substring(0, n.length() - 4));
            }
        }
        return String.join(";", items);
    }

    private Path getSongPath(int idx) {
        synchronized (songs) {
            if (idx < 0 || idx >= songs.size()) return null;
            return songs.get(idx);
        }
    }

    /** Đăng ký bài hát online vào bộ nhớ tạm của phiên Server, không thêm vào danh sách Có sẵn (SONGLIST). */
    private int registerOnlineSong(String songName) {
        Path wavPath = onlineCacheDir.resolve(songName + ".wav");
        synchronized (songs) {
            for (int i = localSongCount; i < songs.size(); i++) {
                if (songTitle(i).equalsIgnoreCase(songName)) {
                    return i;
                }
            }
            songs.add(wavPath);
            return songs.size() - 1;
        }
    }

    private void handleOnlineSearch(String arg, PrintWriter out) {
        if (arg.isBlank()) {
            sendOnlineErr(out, "Vui lòng nhập từ khóa tìm kiếm.");
            return;
        }
        onlinePool.submit(() -> {
            try {
                String keyword = new String(Base64.getDecoder().decode(arg.trim()), StandardCharsets.UTF_8);
                List<OnlineSongService.SearchItem> items = onlineSongService.search(keyword, 6);
                out.println(Protocol.RES_ONLINE_START);
                for (OnlineSongService.SearchItem it : items) {
                    String tB64 = Base64.getEncoder().encodeToString(it.title().getBytes(StandardCharsets.UTF_8));
                    String uB64 = Base64.getEncoder().encodeToString(it.thumbUrl().getBytes(StandardCharsets.UTF_8));
                    out.println(Protocol.RES_ONLINE_ITEM + " " + it.videoId() + "|" + it.duration() + "|" + tB64 + "|" + uB64);
                }
                out.println(Protocol.RES_ONLINE_END);
            } catch (Exception ex) {
                sendOnlineErr(out, "Lỗi tìm kiếm: " + ex.getMessage());
            }
        });
    }

    private void handleOnlineAdd(Room room, String arg, PrintWriter out) {
        String[] p = arg.split("\\|", 3);
        if (p.length < 3) {
            sendOnlineErr(out, "Dữ liệu yêu cầu tải bài không hợp lệ.");
            return;
        }
        onlinePool.submit(() -> {
            try {
                String videoId = p[0].trim();
                String title = new String(Base64.getDecoder().decode(p[1].trim()), StandardCharsets.UTF_8);
                String thumbUrl = new String(Base64.getDecoder().decode(p[2].trim()), StandardCharsets.UTF_8);

                String songName = onlineSongService.downloadAndPrepare(
                        videoId, title, thumbUrl, onlineCacheDir,
                        status -> broadcastRoomOnlineStatus(room, status)
                );

                int newIdx = registerOnlineSong(songName);
                addSongToRoomQueue(room, newIdx);
            } catch (Exception ex) {
                sendOnlineErr(out, "Không thể tải bài: " + ex.getMessage());
            }
        });
    }

    private void broadcastRoomOnlineStatus(Room room, String message) {
        if (room == null || message == null) return;
        String b64 = Base64.getEncoder().encodeToString(message.getBytes(StandardCharsets.UTF_8));
        room.broadcastText(Protocol.RES_ONLINE_STATUS + " " + b64);
    }

    private void sendOnlineErr(PrintWriter out, String message) {
        String safe = (message == null || message.isBlank()) ? "Lỗi không xác định" : message;
        String b64 = Base64.getEncoder().encodeToString(safe.getBytes(StandardCharsets.UTF_8));
        out.println(Protocol.RES_ONLINE_ERR + " " + b64);
    }

    private void fileLoop() {
        try (ServerSocket fileTcp = new ServerSocket(Protocol.FILE_PORT)) {
            while (true) {
                Socket s = fileTcp.accept();
                Thread t = new Thread(() -> handleFileRequest(s), "file-tx-" + s.getRemoteSocketAddress());
                t.setDaemon(true);
                t.start();
            }
        } catch (IOException e) {
            System.out.println("File server error: " + e);
        }
    }

    private void handleFileRequest(Socket s) {
        try (s;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             OutputStream out = s.getOutputStream()) {
            String line = in.readLine();
            if (line == null) return;
            boolean isVideo = line.startsWith("GET_VIDEO ");
            if (!isVideo && !line.startsWith("GET ")) return;
            String arg = isVideo ? line.substring(10).trim() : line.substring(4).trim();
            String[] parts = arg.split("\\s+");
            String roomName;
            int idx;
            if (parts.length == 1) {
                roomName = DEFAULT_ROOM;
                idx = Integer.parseInt(parts[0]);
            } else {
                roomName = parts[0];
                idx = Integer.parseInt(parts[1]);
            }
            Room room = rooms.get(roomName);
            if (room == null) return;
            byte[] data = isVideo ? room.currentSongVideo : room.currentSongPcm;
            if (idx == room.currentSongIdx && data != null) {
                out.write(data);
                out.flush();
            }
        } catch (Exception ignored) { }
    }

    private String songTitle(int idx) {
        Path p = getSongPath(idx);
        return p != null ? p.getFileName().toString().replaceAll("(?i)\\.wav$", "") : "";
    }

    /** Tìm file .lrc cùng tên với file .wav của bài hát, đọc UTF-8 và mã hóa Base64. */
    private String loadLyricsBase64(int idx) {
        Path wavPath = getSongPath(idx);
        if (wavPath == null) return null;
        String title = songTitle(idx);
        Path lrcPath = wavPath.resolveSibling(title + ".lrc");
        if (!Files.isRegularFile(lrcPath)) {
            Path fallback = songsDir.resolve(title + ".lrc");
            if (Files.isRegularFile(fallback)) {
                lrcPath = fallback;
            } else {
                return null;
            }
        }
        try {
            String content = Files.readString(lrcPath, StandardCharsets.UTF_8);
            if (content.startsWith("\uFEFF")) {
                content = content.substring(1);
            }
            if (content.isBlank()) return null;
            return Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.out.println("Cannot read lyrics (" + lrcPath.getFileName() + "): " + e.getMessage());
            return null;
        }
    }

    private static String lyricsCommand(int songIdx, String base64) {
        if (base64 == null || base64.isEmpty()) {
            return "LYRICS " + songIdx + " NONE";
        }
        return "LYRICS " + songIdx + " " + base64;
    }

    /** Tìm ảnh nền trong thư mục con nen/ trùng tên với bài hát (.jpg, .jpeg, .png) và mã hóa Base64. */
    private String loadBackgroundBase64(int idx) {
        Path wavPath = getSongPath(idx);
        if (wavPath == null) return null;
        String title = songTitle(idx);
        Path parent = wavPath.getParent();
        Path bgPath = findBackgroundFile(parent != null ? parent.resolve("nen") : null, title);
        if (bgPath == null) {
            bgPath = findBackgroundFile(songsDir.resolve("nen"), title);
        }
        if (bgPath == null) return null;
        try {
            byte[] bytes = Files.readAllBytes(bgPath);
            if (bytes.length == 0) return null;
            return Base64.getEncoder().encodeToString(bytes);
        } catch (IOException e) {
            System.out.println("Cannot read background (" + bgPath.getFileName() + "): " + e.getMessage());
            return null;
        }
    }

    private static Path findBackgroundFile(Path nenDir, String title) {
        if (nenDir == null || !Files.isDirectory(nenDir) || title == null || title.isBlank()) return null;
        String[] exts = {".jpg", ".jpeg", ".png"};
        for (String ext : exts) {
            Path direct = nenDir.resolve(title + ext);
            if (Files.isRegularFile(direct)) return direct;
        }
        try (Stream<Path> st = Files.list(nenDir)) {
            return st.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        int dot = name.lastIndexOf('.');
                        if (dot <= 0) return false;
                        String base = name.substring(0, dot);
                        String ext = name.substring(dot).toLowerCase();
                        return base.equalsIgnoreCase(title)
                                && (ext.equals(".jpg") || ext.equals(".jpeg") || ext.equals(".png"));
                    })
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private byte[] loadVideoBytes(int idx) {
        Path wavPath = getSongPath(idx);
        if (wavPath == null) return null;
        String title = songTitle(idx);
        Path vidPath = wavPath.resolveSibling(title + ".vid");
        if (!Files.isRegularFile(vidPath)) return null;
        try {
            byte[] bytes = Files.readAllBytes(vidPath);
            return bytes.length > 0 ? bytes : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String bgCommand(int songIdx, String base64) {
        if (base64 == null || base64.isEmpty()) {
            return "BG " + songIdx + " NONE";
        }
        return "BG " + songIdx + " " + base64;
    }

    private void queueAdd(Room room, String arg, PrintWriter out) {
        int idx;
        try {
            idx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException e) {
            out.println("ERR Invalid song number");
            return;
        }
        if (getSongPath(idx) == null) {
            out.println("ERR Song not found");
            return;
        }
        addSongToRoomQueue(room, idx);
    }

    private void addSongToRoomQueue(Room room, int idx) {
        if (room == null || getSongPath(idx) == null) return;
        String title = songTitle(idx);
        synchronized (room) {
            room.queue.add(new QueueItem(idx, title, false));
            room.broadcastText("QUEUE " + room.queuePayload());
        }
    }

    private void queueRemove(Room room, String arg, PrintWriter out) {
        int qIdx;
        try {
            qIdx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException e) {
            out.println("ERR Invalid queue index");
            return;
        }
        synchronized (room) {
            if (qIdx < 0 || qIdx >= room.queue.size()) {
                out.println("ERR Queue item not found");
                return;
            }
            QueueItem target = room.queue.get(qIdx);
            boolean isActiveSong = target.playing
                    || (qIdx == room.activeQueueIndex && (room.songPlaying || room.songPaused || room.songLoading));
            if (isActiveSong) {
                // Chặn an toàn: không cho phép xóa bài hát đang phát/đang tạm dừng khỏi hàng chờ
                return;
            }
            room.queue.remove(qIdx);
            if (qIdx < room.activeQueueIndex) {
                room.activeQueueIndex--;
            }
            room.broadcastText("QUEUE " + room.queuePayload());
        }
    }

    private void queuePlay(Room room, String arg, PrintWriter out) {
        int qIdx;
        try {
            qIdx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException e) {
            out.println("ERR Invalid queue index");
            return;
        }
        QueueItem target;
        synchronized (room) {
            if (qIdx < 0 || qIdx >= room.queue.size()) {
                out.println("ERR Queue item not found");
                return;
            }
            target = room.queue.get(qIdx);
        }

        Path songPath = getSongPath(target.songIdx);
        if (songPath == null) {
            out.println("ERR Song not found");
            return;
        }
        byte[] pcm;
        try {
            pcm = loadNormalizedPcm(songPath);
        } catch (Exception e) {
            out.println("ERR Cannot load song: " + e.getMessage());
            return;
        }
        String lyricsB64 = loadLyricsBase64(target.songIdx);
        String bgB64 = loadBackgroundBase64(target.songIdx);
        byte[] videoBytes = loadVideoBytes(target.songIdx);

        int pickSeq;
        synchronized (room) {
            int currentIdx = room.queue.indexOf(target);
            if (currentIdx < 0) {
                out.println("ERR Queue item removed");
                return;
            }
            room.clearQueuePlayingFlags();
            target.playing = true;
            room.activeQueueIndex = currentIdx;
            pickSeq = prepareAndBroadcastLoad(room, target.songIdx, target.title, pcm, videoBytes, lyricsB64, bgB64);
            room.broadcastText("QUEUE " + room.queuePayload());
        }

        startSyncWaiter(room, target.songIdx, target.title, pickSeq);
    }

    private void pick(Room room, String arg, PrintWriter out) {
        int idx;
        try {
            idx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException e) {
            out.println("ERR Invalid song number");
            return;
        }
        Path song = getSongPath(idx);
        if (song == null) {
            out.println("ERR Song not found");
            return;
        }
        byte[] pcm;
        try {
            pcm = loadNormalizedPcm(song);
        } catch (Exception e) {
            out.println("ERR Cannot load song: " + e.getMessage());
            return;
        }
        String lyricsB64 = loadLyricsBase64(idx);
        String bgB64 = loadBackgroundBase64(idx);
        byte[] videoBytes = loadVideoBytes(idx);

        String title = songTitle(idx);
        int pickSeq;
        synchronized (room) {
            boolean hadPlayingInQueue = room.activeQueueIndex >= 0;
            room.clearQueuePlayingFlags();
            pickSeq = prepareAndBroadcastLoad(room, idx, title, pcm, videoBytes, lyricsB64, bgB64);
            if (hadPlayingInQueue) {
                room.broadcastText("QUEUE " + room.queuePayload());
            }
        }

        startSyncWaiter(room, idx, title, pickSeq);
    }

    /** Chuẩn bị trạng thái bài hát (gọi bên trong synchronized (room)) và gửi LOAD + VIDEO + LYRICS + BG tới cả phòng. */
    private int prepareAndBroadcastLoad(Room room, int idx, String title, byte[] pcm, byte[] videoBytes, String lyricsBase64, String bgBase64) {
        room.songLoading = true;
        room.songPlaying = false;
        room.songPaused = false;
        room.songPosBytes = 0;
        room.playbackBaseOffsetMs = 0;
        room.playbackStartNanos = 0L;
        room.currentSongIdx = idx;
        room.currentSongTitle = title;
        room.currentSongPcm = pcm;
        room.currentSongVideo = videoBytes;
        room.currentSongLyricsBase64 = lyricsBase64;
        room.currentSongBgBase64 = bgBase64;
        int pickSeq = ++room.songPickSeq;
        for (Member m : room.members.values()) {
            m.readySongIdx = -1;
            m.startedPickSeq = -1;
        }
        room.broadcastText("LOAD " + idx + " " + pcm.length + " " + title);
        room.broadcastText(Protocol.RES_VIDEO + " " + idx + " " + (videoBytes != null ? videoBytes.length : 0));
        room.broadcastText(lyricsCommand(idx, lyricsBase64));
        room.broadcastText(bgCommand(idx, bgBase64));
        return pickSeq;
    }

    private void startSyncWaiter(Room room, int idx, String title, int pickSeq) {
        Thread syncWaiter = new Thread(() -> waitAndStart(room, idx, title, pickSeq),
                "sync-waiter-" + room.name + "-" + pickSeq);
        syncWaiter.setDaemon(true);
        syncWaiter.start();
    }

    private void waitAndStart(Room room, int idx, String title, int pickSeq) {
        long deadline = System.currentTimeMillis() + 3000L;
        while (System.currentTimeMillis() < deadline) {
            if (room.songPickSeq != pickSeq) return;
            boolean allReady = !room.members.isEmpty();
            for (Member m : room.members.values()) {
                if (m.readySongIdx != idx) {
                    allReady = false;
                    break;
                }
            }
            if (allReady) break;
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        synchronized (room) {
            if (room.songPickSeq != pickSeq || room.currentSongIdx != idx) return;
            room.songLoading = false;
            room.songPosBytes = 0;
            room.playbackBaseOffsetMs = 0;
            room.playbackStartNanos = System.nanoTime();
            room.songPaused = false;
            room.songPlaying = true;
            for (Member m : room.members.values()) {
                if (m.readySongIdx == idx) {
                    m.startedPickSeq = pickSeq;
                    m.out.println("START " + idx + " 0");
                }
                m.out.println("NOW " + title);
            }
        }
    }

    private void markReady(Member me, String arg) {
        int idx;
        try {
            idx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException ignored) {
            return;
        }
        Room room = me.room;
        if (room == null) return;
        synchronized (room) {
            me.readySongIdx = idx;
            // Nếu bài đang phát sẵn trong phòng (client vào sau hoặc tải chậm), gửi START kèm offset hiện tại cho riêng client này
            if (room.currentSongIdx == idx && room.songPlaying && !room.songPaused
                    && me.startedPickSeq != room.songPickSeq) {
                int offsetMs = room.currentOffsetMs();
                me.startedPickSeq = room.songPickSeq;
                me.out.println("START " + idx + " " + offsetMs);
            }
        }
    }

    private static byte[] loadNormalizedPcm(Path file) throws Exception {
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream in = AudioSystem.getAudioInputStream(AudioConfig.format(), raw)) {
            return in.readAllBytes();
        }
    }

    private void pauseSong(Room room, PrintWriter out) {
        synchronized (room) {
            if (room.currentSongIdx < 0 || (!room.songPlaying && !room.songPaused)) {
                out.println("ERR No song is playing");
                return;
            }
            if (room.songPaused) {
                out.println("ERR Already paused");
                return;
            }
            int offsetMs = room.currentOffsetMs();
            room.playbackBaseOffsetMs = offsetMs;
            room.songPosBytes = Math.min(room.currentSongPcm != null ? room.currentSongPcm.length : 0,
                    (offsetMs / AudioConfig.FRAME_MS) * AudioConfig.FRAME_BYTES);
            room.songPlaying = false;
            room.songPaused = true;
            room.broadcastText("PAUSED " + room.currentSongTitle);
        }
    }

    private void resumeSong(Room room, PrintWriter out) {
        synchronized (room) {
            if (room.currentSongIdx < 0 || (!room.songPlaying && !room.songPaused)) {
                out.println("ERR No song is playing");
                return;
            }
            if (!room.songPaused) {
                out.println("ERR Not paused");
                return;
            }
            int offsetMs = room.currentOffsetMs();
            room.playbackBaseOffsetMs = offsetMs;
            room.playbackStartNanos = System.nanoTime();
            room.songPosBytes = Math.min(room.currentSongPcm != null ? room.currentSongPcm.length : 0,
                    (offsetMs / AudioConfig.FRAME_MS) * AudioConfig.FRAME_BYTES);
            room.songPaused = false;
            room.songPlaying = true;
            for (Member m : room.members.values()) {
                if (m.readySongIdx == room.currentSongIdx) {
                    m.startedPickSeq = room.songPickSeq;
                    m.out.println("START " + room.currentSongIdx + " " + offsetMs);
                }
                m.out.println("RESUMED " + room.currentSongTitle);
            }
        }
    }

    private void stopSong(Room room, PrintWriter out) {
        synchronized (room) {
            if (room.currentSongIdx < 0) {
                out.println("ERR No song is playing");
                return;
            }
            room.clearSongState();
            room.broadcastText("QUEUE " + room.queuePayload());
            room.broadcastText("NOW (none)");
        }
    }

    private void onSongFinished(Room room) {
        QueueItem nextItem = null;
        int seqSnapshot;
        synchronized (room) {
            if (room.currentSongIdx < 0 || !room.songPlaying) return;
            int finishedQueueIdx = room.activeQueueIndex;
            if (finishedQueueIdx >= 0 && finishedQueueIdx < room.queue.size()) {
                room.queue.remove(finishedQueueIdx);
                if (finishedQueueIdx < room.queue.size()) {
                    nextItem = room.queue.get(finishedQueueIdx);
                }
            }
            room.clearSongState();
            seqSnapshot = room.songPickSeq;

            if (nextItem != null) {
                nextItem.playing = true;
                room.activeQueueIndex = finishedQueueIdx;
                room.broadcastText("QUEUE " + room.queuePayload());
            } else {
                room.broadcastText("QUEUE " + room.queuePayload());
                room.broadcastText("NOW (none)");
                return;
            }
        }

        final QueueItem target = nextItem;
        final int expectedSeq = seqSnapshot;
        Thread autoNext = new Thread(() -> startAutoNextSong(room, target, expectedSeq),
                "auto-next-" + room.name + "-" + expectedSeq);
        autoNext.setDaemon(true);
        autoNext.start();
    }

    private void startAutoNextSong(Room room, QueueItem target, int expectedSeq) {
        Path songPath = getSongPath(target.songIdx);
        if (songPath == null) return;
        byte[] pcm;
        try {
            pcm = loadNormalizedPcm(songPath);
        } catch (Exception e) {
            synchronized (room) {
                if (room.songPickSeq == expectedSeq) {
                    room.clearSongState();
                    room.broadcastText("QUEUE " + room.queuePayload());
                    room.broadcastText("NOW (none)");
                }
            }
            return;
        }
        String lyricsB64 = loadLyricsBase64(target.songIdx);
        String bgB64 = loadBackgroundBase64(target.songIdx);
        byte[] videoBytes = loadVideoBytes(target.songIdx);

        int pickSeq;
        synchronized (room) {
            if (room.songPickSeq != expectedSeq) return;
            int idxInQueue = room.queue.indexOf(target);
            if (idxInQueue < 0) {
                room.clearSongState();
                room.broadcastText("QUEUE " + room.queuePayload());
                room.broadcastText("NOW (none)");
                return;
            }
            room.clearQueuePlayingFlags();
            target.playing = true;
            room.activeQueueIndex = idxInQueue;
            pickSeq = prepareAndBroadcastLoad(room, target.songIdx, target.title, pcm, videoBytes, lyricsB64, bgB64);
            room.broadcastText("QUEUE " + room.queuePayload());
        }

        startSyncWaiter(room, target.songIdx, target.title, pickSeq);
    }

    private void sendAudioToMember(Member target, byte[] pcm, int seq, int ts) {
        SocketAddress a = target.udpAddr;
        if (a == null) return;
        byte[] data = new AudioPacket(Protocol.MUSIC_ID, 0, seq, ts, pcm).toBytes();
        try {
            udp.send(new DatagramPacket(data, data.length, a));
        } catch (IOException ignored) { }
    }
}
