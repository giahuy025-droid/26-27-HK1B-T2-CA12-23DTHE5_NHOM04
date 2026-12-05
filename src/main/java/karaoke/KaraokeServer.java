package karaoke;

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
        final String name;
        final PrintWriter out;
        final BlockingQueue<byte[]> voiceQueue = new ArrayBlockingQueue<>(5);
        volatile SocketAddress udpAddr;

        Member(short id, String name, PrintWriter out) {
            this.id = id;
            this.name = name;
            this.out = out;
        }
    }

    private final Map<Short, Member> members = new ConcurrentHashMap<>();
    private final List<Path> songs = new ArrayList<>();
    private final BlockingQueue<byte[]> musicQueue = new ArrayBlockingQueue<>(4);
    private final AtomicInteger nextId = new AtomicInteger(1);
    private DatagramSocket udp;
    private MusicPlayer player;
    private String currentSong;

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

        try (ServerSocket tcp = new ServerSocket(Protocol.TCP_PORT)) {
            System.out.println("Server started: TCP " + Protocol.TCP_PORT + ", UDP " + AudioConfig.UDP_PORT
                    + ", " + songs.size() + " songs in " + dir.toAbsolutePath());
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
                if (m == null)
                    continue;
                m.udpAddr = p.getSocketAddress();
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

    /** Cứ mỗi 20 ms trộn nhạc nền và giọng hát các thành viên rồi gửi qua UDP. */
    private void mixLoop() {
        long next = System.nanoTime();
        int seq = 0;
        List<byte[]> frames = new ArrayList<>();
        while (true) {
            frames.clear();
            byte[] music = musicQueue.poll();
            if (music != null)
                frames.add(music);
            for (Member m : members.values()) {
                byte[] voice = m.voiceQueue.poll();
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
                    me = new Member((short) nextId.getAndIncrement(), arg.isEmpty() ? "User" : arg, out);
                    members.put(me.id, me);
                    out.println("JOINED " + me.id);
                    broadcastText("USERS " + userList());
                } else if (me == null) {
                    out.println("ERR Please JOIN first");
                } else if (cmd.equals("SONGS")) {
                    out.println("SONGLIST " + songList());
                } else if (cmd.equals("PICK")) {
                    pick(arg, out);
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
        if (player != null)
            player.end();
        musicQueue.clear();
        Path song = songs.get(idx);
        String title = song.getFileName().toString().replaceAll("(?i)\\.wav$", "");
        currentSong = title;
        MusicPlayer[] holder = new MusicPlayer[1];
        holder[0] = new MusicPlayer(song, musicQueue, () -> onSongFinished(holder[0]));
        player = holder[0];
        player.start();
        broadcastText("NOW " + title);
    }

    private synchronized void pauseSong(PrintWriter out) {
        if (player == null) {
            out.println("ERR No song is playing");
            return;
        }
        if (player.isPaused()) {
            out.println("ERR Already paused");
            return;
        }
        player.pausePlayback();
        musicQueue.clear();
        broadcastText("PAUSED " + currentSong);
    }

    private synchronized void resumeSong(PrintWriter out) {
        if (player == null) {
            out.println("ERR No song is playing");
            return;
        }
        if (!player.isPaused()) {
            out.println("ERR Not paused");
            return;
        }
        player.resumePlayback();
        broadcastText("RESUMED " + currentSong);
    }

    private synchronized void stopSong(PrintWriter out) {
        if (player == null) {
            out.println("ERR No song is playing");
            return;
        }
        player.end();
        musicQueue.clear();
        player = null;
        currentSong = null;
        broadcastText("NOW (none)");
    }

    private synchronized void onSongFinished(MusicPlayer finished) {
        if (player == finished) {
            player = null;
            currentSong = null;
            broadcastText("NOW (none)");
        }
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