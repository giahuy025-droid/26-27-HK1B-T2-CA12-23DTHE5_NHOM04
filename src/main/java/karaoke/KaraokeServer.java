package karaoke;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class KaraokeServer {

    private static final String DEFAULT_ROOM = "default";

    static class Member {
        final short id;
        final String name;
        final int token;
        final PrintWriter out;
        final BlockingQueue<byte[]> voiceQueue = new ArrayBlockingQueue<>(5);
        volatile SocketAddress udpAddr;
        volatile Room room;
        volatile int readySongIdx = -1;

        Member(short id, String name, int token, PrintWriter out) {
            this.id = id;
            this.name = name;
            this.token = token;
            this.out = out;
        }
    }

    static class Room {
        final String name;
        final String password;
        final Map<Short, Member> members = new ConcurrentHashMap<>();
        volatile int currentSongIdx = -1;
        volatile String currentSongTitle;
        volatile byte[] currentSongPcm;
        volatile boolean songPlaying = false;
        volatile boolean songPaused = false;
        volatile int songPosBytes = 0;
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

        void broadcastText(String msg) {
            for (Member m : members.values()) {
                m.out.println(msg);
            }
        }

        synchronized void clearSongState() {
            songPickSeq++;
            songPlaying = false;
            songPaused = false;
            songPosBytes = 0;
            currentSongIdx = -1;
            currentSongTitle = null;
            currentSongPcm = null;
        }
    }

    private final Map<Short, Member> members = new ConcurrentHashMap<>();
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final List<Path> songs = new ArrayList<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final SecureRandom random = new SecureRandom();
    private DatagramSocket udp;

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "songs");
        new KaraokeServer().start(dir);
    }

    private void start(Path dir) throws Exception {
        loadSongs(dir);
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
            st.filter(p -> p.toString().toLowerCase().endsWith(".wav")).sorted().forEach(songs::add);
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
                    if (!m.voiceQueue.offer(ap.payload)) {
                        m.voiceQueue.poll();
                        m.voiceQueue.offer(ap.payload);
                    }
                }
            } catch (IOException e) {
                System.out.println("UDP error: " + e);
            }
        }
    }

    /** Cứ mỗi 20 ms cập nhật tiến độ phát và trộn riêng giọng hát cho từng phòng. */
    private void mixLoop() {
        long next = System.nanoTime();
        List<byte[]> frames = new ArrayList<>();
        while (true) {
            for (Room r : rooms.values()) {
                if (r.songPlaying && !r.songPaused && r.currentSongPcm != null) {
                    r.songPosBytes += AudioConfig.FRAME_BYTES;
                    if (r.songPosBytes >= r.currentSongPcm.length) {
                        onSongFinished(r);
                    }
                }
                frames.clear();
                for (Member m : r.members.values()) {
                    byte[] voice = m.voiceQueue.poll();
                    if (voice != null) frames.add(voice);
                }
                if (!frames.isEmpty()) {
                    byte[] out = frames.size() == 1 ? frames.get(0) : mixFrames(frames);
                    broadcastAudio(r, out, r.mixSeq, r.mixSeq * AudioConfig.FRAME_MS);
                    r.mixSeq++;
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
        members.put(me.id, me);
        room.members.put(me.id, me);

        out.println("JOINED " + me.id + " " + token + " " + room.name);
        room.broadcastText("USERS " + room.userList());
        System.out.println(me.name + " joined room '" + room.name + "' (id=" + me.id + ")");
        return me;
    }

    private void removeMember(Member me) {
        members.remove(me.id);
        Room room = me.room;
        if (room != null) {
            room.members.remove(me.id);
            room.broadcastText("USERS " + room.userList());
            if (!DEFAULT_ROOM.equals(room.name) && room.members.isEmpty()) {
                room.clearSongState();
                rooms.remove(room.name, room);
                System.out.println("Closed empty room: " + room.name);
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
        for (int i = 0; i < songs.size(); i++) {
            String n = songs.get(i).getFileName().toString();
            items.add(i + "|" + n.substring(0, n.length() - 4));
        }
        return String.join(";", items);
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
            if (line == null || !line.startsWith("GET ")) return;
            String[] parts = line.substring(4).trim().split("\\s+");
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
            byte[] pcm = room.currentSongPcm;
            if (idx == room.currentSongIdx && pcm != null) {
                out.write(pcm);
                out.flush();
            }
        } catch (Exception ignored) { }
    }

    private void pick(Room room, String arg, PrintWriter out) {
        int idx;
        try {
            idx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException e) {
            out.println("ERR Invalid song number");
            return;
        }
        if (idx < 0 || idx >= songs.size()) {
            out.println("ERR Song not found");
            return;
        }
        Path song = songs.get(idx);
        byte[] pcm;
        try {
            pcm = loadNormalizedPcm(song);
        } catch (Exception e) {
            out.println("ERR Cannot load song: " + e.getMessage());
            return;
        }

        String title = song.getFileName().toString().replaceAll("(?i)\\.wav$", "");
        int pickSeq;
        synchronized (room) {
            room.songPlaying = false;
            room.songPaused = false;
            room.songPosBytes = 0;
            room.currentSongIdx = idx;
            room.currentSongTitle = title;
            room.currentSongPcm = pcm;
            pickSeq = ++room.songPickSeq;
            for (Member m : room.members.values()) {
                m.readySongIdx = -1;
            }
        }

        room.broadcastText("LOAD " + idx + " " + pcm.length + " " + title);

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
            room.songPosBytes = 0;
            room.songPaused = false;
            room.songPlaying = true;
            room.broadcastText("START " + idx + " 0");
            room.broadcastText("NOW " + title);
        }
    }

    private void markReady(Member me, String arg) {
        try {
            me.readySongIdx = Integer.parseInt(arg.trim());
        } catch (NumberFormatException ignored) { }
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
            int offsetMs = (room.songPosBytes / AudioConfig.FRAME_BYTES) * AudioConfig.FRAME_MS;
            room.songPaused = false;
            room.songPlaying = true;
            room.broadcastText("START " + room.currentSongIdx + " " + offsetMs);
            room.broadcastText("RESUMED " + room.currentSongTitle);
        }
    }

    private void stopSong(Room room, PrintWriter out) {
        synchronized (room) {
            if (room.currentSongIdx < 0) {
                out.println("ERR No song is playing");
                return;
            }
            room.clearSongState();
            room.broadcastText("NOW (none)");
        }
    }

    private void onSongFinished(Room room) {
        synchronized (room) {
            if (room.currentSongIdx >= 0) {
                room.clearSongState();
                room.broadcastText("NOW (none)");
            }
        }
    }

    private void broadcastAudio(Room room, byte[] pcm, int seq, int ts) {
        byte[] data = new AudioPacket(Protocol.MUSIC_ID, 0, seq, ts, pcm).toBytes();
        for (Member m : room.members.values()) {
            SocketAddress a = m.udpAddr;
            if (a == null) continue;
            try {
                udp.send(new DatagramPacket(data, data.length, a));
            } catch (IOException ignored) { }
        }
    }
}
