package karaoke;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class KaraokeServer {

    static class Member {
        final short id;
        final short roomId;
        final int token;
        final String name;
        final PrintWriter out;
        final TreeMap<Integer, byte[]> timedVoice = new TreeMap<>();
        volatile SocketAddress udpAddr;
        volatile int readySongIdx = -1;

        Member(short id, short roomId, int token, String name, PrintWriter out) {
            this.id = id;
            this.roomId = roomId;
            this.token = token;
            this.name = name;
            this.out = out;
        }
    }

    private final Map<Short, Member> members = new ConcurrentHashMap<>();
    private final List<Path> songs = new ArrayList<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private DatagramSocket udp;
    private volatile int currentSongIdx = -1;
    private volatile String currentSongTitle;
    private volatile byte[] currentSongPcm;
    private volatile boolean songPlaying = false;
    private volatile boolean songPaused = false;
    private volatile int songPosBytes = 0;
    private volatile int songPickSeq = 0;

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "songs");
        new KaraokeServer().start(dir);
    }

    private void start(Path dir) throws Exception {
        loadSongs(dir);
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

    /** Ghi nhận địa chỉ UDP và đưa khung giọng hát vào hàng đợi của thành viên. */
    private void udpLoop() {
        byte[] buf = new byte[2048];
        while (true) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                udp.receive(p);
                AudioPacket ap = AudioPacket.parse(p.getData(), p.getLength());
                if (ap == null)
                    continue;
                Member m = members.get(ap.userId);
                if (m == null || m.roomId != ap.roomId || m.token != ap.token)
                    continue;
                SocketAddress sender = p.getSocketAddress();
                if (m.udpAddr == null) {
                    m.udpAddr = sender;
                } else if (!m.udpAddr.equals(sender)) {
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

    /** Cứ mỗi 20 ms cập nhật tiến độ bài hát và trộn giọng hát các thành viên gửi qua UDP. */
    private void mixLoop() {
        long next = System.nanoTime();
        int seq = 0;
        List<byte[]> frames = new ArrayList<>();
        while (true) {
            if (songPlaying && !songPaused && currentSongPcm != null) {
                songPosBytes += AudioConfig.FRAME_BYTES;
                if (songPosBytes >= currentSongPcm.length) {
                    onSongFinished();
                }
            }
            frames.clear();
            for (Member m : members.values()) {
                byte[] voice = null;
                synchronized (m.timedVoice) {
                    Map.Entry<Integer, byte[]> entry = m.timedVoice.pollFirstEntry();
                    if (entry != null) {
                        voice = entry.getValue();
                    }
                }
                if (voice != null)
                    frames.add(voice);
            }
            if (!frames.isEmpty()) {
                byte[] out = frames.size() == 1 ? frames.get(0) : mixFrames(frames);
                broadcastAudio(out, seq, seq * AudioConfig.FRAME_MS);
                seq++;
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
                // Tránh dồn nhịp nếu hệ thống bị trễ đột ngột
                next = System.nanoTime();
            }
        }
    }

    /**
     * Cộng các khung PCM 16-bit little-endian và giới hạn biên độ tránh méo tiếng.
     */
    private static byte[] mixFrames(List<byte[]> frames) {
        byte[] out = new byte[AudioConfig.FRAME_BYTES];
        for (int i = 0; i < out.length; i += 2) {
            int sum = 0;
            for (byte[] f : frames) {
                short s = (short) ((f[i] & 0xFF) | (f[i + 1] << 8));
                sum += s;
            }
            if (sum > 32767)
                sum = 32767;
            else if (sum < -32768)
                sum = -32768;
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
                String[] parts = line.trim().split("\\s+", 2);
                String cmd = parts[0].toUpperCase();
                String arg = parts.length > 1 ? parts[1] : "";
                if (cmd.equals("JOIN")) {
                    if (me != null) {
                        out.println("ERR Already joined");
                        continue;
                    }
                    int token = new java.security.SecureRandom().nextInt();
                    me = new Member((short) nextId.getAndIncrement(), Protocol.DEFAULT_ROOM_ID, token,
                            arg.isEmpty() ? "User" : arg, out);
                    members.put(me.id, me);
                    out.println("JOINED " + me.id + " " + me.roomId + " " + me.token);
                    broadcastText("USERS " + userList());
                } else if (me == null) {
                    out.println("ERR Please JOIN first");
                } else if (cmd.equals("SONGS")) {
                    out.println("SONGLIST " + songList());
                } else if (cmd.equals("PICK")) {
                    pick(arg, out);
                } else if (cmd.equals("READY")) {
                    markReady(me, arg);
                } else if (cmd.equals("PAUSE")) {
                    pauseSong(out);
                } else if (cmd.equals("RESUME")) {
                    resumeSong(out);
                } else if (cmd.equals("STOP")) {
                    stopSong(out);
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
                me.udpAddr = null;
                synchronized (me.timedVoice) {
                    me.timedVoice.clear();
                }
                members.remove(me.id);
                broadcastText("USERS " + userList());
                System.out.println(me.name + " left the room");
            }
        }
    }

    private String songList() {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < songs.size(); i++) {
            String n = songs.get(i).getFileName().toString();
            items.add(i + "|" + n.substring(0, n.length() - 4));
        }
        return String.join(";", items);
    }

    private String userList() {
        return members.values().stream().map(m -> m.name).sorted().collect(Collectors.joining(","));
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
            int idx = Integer.parseInt(line.substring(4).trim());
            byte[] pcm = currentSongPcm;
            if (idx == currentSongIdx && pcm != null) {
                out.write(pcm);
                out.flush();
            }
        } catch (Exception ignored) { }
    }

    private synchronized void pick(String arg, PrintWriter out) {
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
        songPlaying = false;
        songPaused = false;
        songPosBytes = 0;
        currentSongIdx = idx;
        currentSongTitle = title;
        currentSongPcm = pcm;
        final int pickSeq = ++songPickSeq;
        for (Member m : members.values()) {
            m.readySongIdx = -1;
        }

        broadcastText("LOAD " + idx + " " + pcm.length + " " + title);

        Thread syncWaiter = new Thread(() -> waitAndStart(idx, title, pickSeq), "sync-waiter-" + pickSeq);
        syncWaiter.setDaemon(true);
        syncWaiter.start();
    }

    private void waitAndStart(int idx, String title, int pickSeq) {
        long deadline = System.currentTimeMillis() + 3000L;
        while (System.currentTimeMillis() < deadline) {
            if (songPickSeq != pickSeq) return;
            boolean allReady = !members.isEmpty();
            for (Member m : members.values()) {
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
        synchronized (this) {
            if (songPickSeq != pickSeq || currentSongIdx != idx) return;
            songPosBytes = 0;
            songPaused = false;
            songPlaying = true;
            long startEpochMs = System.currentTimeMillis() + 500L;
            broadcastText("START " + idx + " 0 " + startEpochMs);
            broadcastText("NOW " + title);
        }
    }

    private synchronized void markReady(Member me, String arg) {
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

    private synchronized void pauseSong(PrintWriter out) {
        if (currentSongIdx < 0 || (!songPlaying && !songPaused)) {
            out.println("ERR No song is playing");
            return;
        }
        if (songPaused) {
            out.println("ERR Already paused");
            return;
        }
        songPlaying = false;
        songPaused = true;
        broadcastText("PAUSED " + currentSongTitle);
    }

    private synchronized void resumeSong(PrintWriter out) {
        if (currentSongIdx < 0 || (!songPlaying && !songPaused)) {
            out.println("ERR No song is playing");
            return;
        }
        if (!songPaused) {
            out.println("ERR Not paused");
            return;
        }
        int offsetMs = (songPosBytes / AudioConfig.FRAME_BYTES) * AudioConfig.FRAME_MS;
        songPaused = false;
        songPlaying = true;
        broadcastText("START " + currentSongIdx + " " + offsetMs);
        broadcastText("RESUMED " + currentSongTitle);
    }

    private synchronized void stopSong(PrintWriter out) {
        if (currentSongIdx < 0) {
            out.println("ERR No song is playing");
            return;
        }
        clearSongState();
        broadcastText("NOW (none)");
    }

    private synchronized void onSongFinished() {
        if (currentSongIdx >= 0) {
            clearSongState();
            broadcastText("NOW (none)");
        }
    }

    private void clearSongState() {
        songPickSeq++;
        songPlaying = false;
        songPaused = false;
        songPosBytes = 0;
        currentSongIdx = -1;
        currentSongTitle = null;
        currentSongPcm = null;
    }

    private void broadcastText(String msg) {
        for (Member m : members.values())
            m.out.println(msg);
    }

    private void broadcastAudio(byte[] pcm, int seq, int ts) {
        byte[] data = new AudioPacket(Protocol.MUSIC_ID, seq, ts, pcm).toBytes();
        for (Member m : members.values()) {
            SocketAddress a = m.udpAddr;
            if (a == null)
                continue;
            try {
                udp.send(new DatagramPacket(data, data.length, a));
            } catch (IOException ignored) {
            }
        }
    }
}