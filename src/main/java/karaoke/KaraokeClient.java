package karaoke;

import javax.sound.sampled.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Scanner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public class KaraokeClient {
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        String name = args.length > 1 ? args[1] : "User";
        String room = args.length > 2 ? args[2] : "default";
        String password = args.length > 3 ? args[3] : "";

        try (Socket tcp = new Socket(host, Protocol.TCP_PORT);
             BufferedReader in = new BufferedReader(new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(tcp.getOutputStream(), StandardCharsets.UTF_8), true);
             DatagramSocket udp = new DatagramSocket()) {

            out.println(password.isEmpty() ? ("JOIN " + room + " " + name) : ("JOIN " + room + " " + name + " " + password));
            String resp = in.readLine();
            if (resp == null || !resp.startsWith("JOINED ")) {
                System.out.println("Failed to join room: " + resp);
                return;
            }
            String[] jp = resp.substring(7).trim().split("\\s+");
            short id = Short.parseShort(jp[0]);
            int token = jp.length > 1 ? Integer.parseInt(jp[1]) : 0;
            String joinedRoom = jp.length > 2 ? jp[2] : room;
            System.out.println("Joined room '" + joinedRoom + "', id = " + id);

            // Đăng ký địa chỉ UDP kèm token xác thực với server
            InetAddress serverAddr = InetAddress.getByName(host);
            byte[] reg = new AudioPacket(id, token, 0, 0, new byte[0]).toBytes();
            udp.send(new DatagramPacket(reg, reg.length, serverAddr, AudioConfig.UDP_PORT));

        // Hàng đợi giọng hát nhận từ UDP và luồng phát đồng bộ nhạc nền + giọng hát mỗi 20 ms
        BlockingQueue<byte[]> voiceRxQueue = new ArrayBlockingQueue<>(8);
        final byte[][] localMusic = {null};
        final int[] localSongIdx = {-1};
        final int[] localPosBytes = {0};
        final AtomicBoolean localPlaying = new AtomicBoolean(false);

        SourceDataLine speaker = AudioSystem.getSourceDataLine(AudioConfig.format());
        speaker.open(AudioConfig.format(), AudioConfig.FRAME_BYTES * 8);
        speaker.start();

        Thread rx = new Thread(() -> {
            byte[] buf = new byte[2048];
            try {
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    udp.receive(p);
                    AudioPacket ap = AudioPacket.parse(p.getData(), p.getLength());
                    if (ap != null && ap.payload.length == AudioConfig.FRAME_BYTES) {
                        if (!voiceRxQueue.offer(ap.payload)) {
                            voiceRxQueue.poll();
                            voiceRxQueue.offer(ap.payload);
                        }
                    }
                }
            } catch (IOException e) { /* đóng socket */ }
        }, "udp-rx");
        rx.setDaemon(true);
        rx.start();

        Thread playLoop = new Thread(() -> {
            long next = System.nanoTime();
            while (!udp.isClosed()) {
                byte[] musicFrame = null;
                byte[] pcm = localMusic[0];
                if (localPlaying.get() && pcm != null) {
                    int pos = localPosBytes[0];
                    if (pos < pcm.length) {
                        int end = Math.min(pos + AudioConfig.FRAME_BYTES, pcm.length);
                        musicFrame = Arrays.copyOfRange(pcm, pos, pos + AudioConfig.FRAME_BYTES);
                        localPosBytes[0] = end;
                    } else {
                        localPlaying.set(false);
                    }
                }
                byte[] voiceFrame = voiceRxQueue.poll();
                if (musicFrame != null || voiceFrame != null) {
                    byte[] mixed = AudioConfig.mixAndScale(musicFrame, 100, voiceFrame, 100);
                    speaker.write(mixed, 0, mixed.length);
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
        }, "audio-play");
        playLoop.setDaemon(true);
        playLoop.start();

        // Luồng thu âm từ microphone và gửi UDP lên server
        AtomicBoolean micOn = new AtomicBoolean(true);
        TargetDataLine mic = openMic();
        if (mic != null) {
            Thread micTx = new Thread(() -> {
                byte[] frame = new byte[AudioConfig.FRAME_BYTES];
                int seq = 1;
                long t0 = System.currentTimeMillis();
                try {
                    while (!udp.isClosed()) {
                        int n = 0;
                        while (n < frame.length) {
                            int r = mic.read(frame, n, frame.length - n);
                            if (r <= 0) break;
                            n += r;
                        }
                        if (n < frame.length) break;
                        if (micOn.get()) {
                            byte[] data = new AudioPacket(id, token, seq++, (int) (System.currentTimeMillis() - t0), frame.clone()).toBytes();
                            udp.send(new DatagramPacket(data, data.length, serverAddr, AudioConfig.UDP_PORT));
                        }
                    }
                } catch (IOException e) { /* đóng socket */ }
            }, "mic-tx");
            micTx.setDaemon(true);
            micTx.start();
        }

        // Luồng đọc thông báo từ server
        Thread tx = new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("ROOMLIST ")) {
                        String list = line.substring(9).trim();
                        if (list.isEmpty()) {
                            System.out.println("(no rooms)");
                        } else {
                            System.out.println("Rooms:");
                            for (String item : list.split(";")) {
                                String[] rp = item.split("\\|");
                                if (rp.length >= 3) {
                                    String lock = "1".equals(rp[2]) ? " [LOCKED]" : "";
                                    System.out.println("  - " + rp[0] + " (" + rp[1] + " users)" + lock);
                                }
                            }
                        }
                    } else if (line.startsWith("SONGLIST ")) {
                        String list = line.substring(9);
                        System.out.println(list.isEmpty() ? "(no songs available)" : "Song list:\n  " + list.replace("|", ". ").replace(";", "\n  "));
                    } else if (line.startsWith("USERS ")) {
                        System.out.println("Users in room: " + line.substring(6));
                    } else if (line.startsWith("LOAD ")) {
                        String[] p = line.substring(5).split("\\s+", 3);
                        int songIdx = Integer.parseInt(p[0]);
                        int size = Integer.parseInt(p[1]);
                        String title = p.length > 2 ? p[2] : "";
                        System.out.println("Preloading song: " + title + "...");
                        localPlaying.set(false);
                        new Thread(() -> {
                            try {
                                localMusic[0] = AudioConfig.downloadSongPcm(host, joinedRoom, songIdx, size);
                                localSongIdx[0] = songIdx;
                                out.println("READY " + songIdx);
                            } catch (IOException ex) {
                                System.out.println("Failed to preload song: " + ex.getMessage());
                            }
                        }, "song-preload").start();
                    } else if (line.startsWith("START ")) {
                        String[] p = line.substring(6).split("\\s+");
                        int songIdx = Integer.parseInt(p[0]);
                        int offsetMs = p.length > 1 ? Integer.parseInt(p[1]) : 0;
                        if (localSongIdx[0] == songIdx && localMusic[0] != null) {
                            localPosBytes[0] = offsetMs * AudioConfig.BYTES_PER_MS;
                            localPlaying.set(true);
                        }
                    } else if (line.startsWith("NOW ")) {
                        String title = line.substring(4);
                        if ("(none)".equals(title)) localPlaying.set(false);
                        System.out.println("Now playing: " + title);
                    } else if (line.startsWith("PAUSED ")) {
                        localPlaying.set(false);
                        System.out.println("Paused: " + line.substring(7));
                    } else if (line.startsWith("RESUMED ")) {
                        System.out.println("Resumed: " + line.substring(8));
                    } else {
                        System.out.println(line);
                    }
                }
            } catch (IOException e) { /* ngắt kết nối */ }
            System.out.println("Disconnected from server.");
        }, "tcp-rx");
        tx.setDaemon(true);
        tx.start();

        System.out.println("Commands: rooms | create <room> [pass] | songs | pick <num> | pause | resume | stop | mic | quit");
        try (Scanner sc = new Scanner(System.in)) {
            while (sc.hasNextLine()) {
                String cmd = sc.nextLine().trim();
                if (cmd.equalsIgnoreCase("quit")) { out.println("LEAVE"); break; }
                if (cmd.equalsIgnoreCase("mic")) {
                    if (mic == null) {
                        System.out.println("No microphone available.");
                    } else {
                        boolean on = !micOn.get();
                        micOn.set(on);
                        System.out.println("Mic: " + (on ? "ON" : "OFF"));
                    }
                    continue;
                }
                if (!cmd.isEmpty()) out.println(cmd);
            }
        }
            if (mic != null) mic.close();
            speaker.close();
        }
    }

    private static TargetDataLine openMic() {
        try {
            AudioFormat fmt = AudioConfig.format();
            TargetDataLine mic = AudioSystem.getTargetDataLine(fmt);
            mic.open(fmt, AudioConfig.FRAME_BYTES * 4);
            mic.start();
            System.out.println("Mic: ON (use headphones to avoid feedback)");
            return mic;
        } catch (Exception e) {
            System.out.println("Could not open microphone (listen-only): " + e.getMessage());
            return null;
        }
    }
}