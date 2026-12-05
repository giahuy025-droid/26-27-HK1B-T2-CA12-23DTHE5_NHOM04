package karaoke;

import javax.sound.sampled.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicBoolean;

public class KaraokeClient {
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        String name = args.length > 1 ? args[1] : "User";

        Socket tcp = new Socket(host, Protocol.TCP_PORT);
        BufferedReader in = new BufferedReader(new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8));
        PrintWriter out = new PrintWriter(new OutputStreamWriter(tcp.getOutputStream(), StandardCharsets.UTF_8), true);

        out.println("JOIN " + name);
        String resp = in.readLine();
        if (resp == null || !resp.startsWith("JOINED ")) {
            System.out.println("Failed to join room: " + resp);
            return;
        }
        short id = Short.parseShort(resp.substring(7).trim());
        System.out.println("Joined room, id = " + id);

        // Đăng ký địa chỉ UDP với server
        DatagramSocket udp = new DatagramSocket();
        InetAddress serverAddr = InetAddress.getByName(host);
        byte[] reg = new AudioPacket(id, 0, 0, new byte[0]).toBytes();
        udp.send(new DatagramPacket(reg, reg.length, serverAddr, AudioConfig.UDP_PORT));

        // Luồng phát âm thanh nhận từ UDP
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
                    if (ap != null && ap.payload.length > 0) speaker.write(ap.payload, 0, ap.payload.length);
                }
            } catch (IOException e) { /* đóng socket */ }
        }, "udp-rx");
        rx.setDaemon(true);
        rx.start();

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
                            byte[] data = new AudioPacket(id, seq++, (int) (System.currentTimeMillis() - t0), frame.clone()).toBytes();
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
                    if (line.startsWith("SONGLIST ")) {
                        String list = line.substring(9);
                        System.out.println(list.isEmpty() ? "(no songs available)" : "Song list:\n  " + list.replace("|", ". ").replace(";", "\n  "));
                    } else if (line.startsWith("USERS ")) {
                        System.out.println("Users in room: " + line.substring(6));
                    } else if (line.startsWith("NOW ")) {
                        System.out.println("Now playing: " + line.substring(4));
                    } else if (line.startsWith("PAUSED ")) {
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

        System.out.println("Commands: songs | pick <num> | pause | resume | stop | mic | quit");
        Scanner sc = new Scanner(System.in);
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
        if (mic != null) mic.close();
        speaker.close();
        udp.close();
        tcp.close();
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