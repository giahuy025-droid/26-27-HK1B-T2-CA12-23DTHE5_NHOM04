package karaoke;

import javax.sound.sampled.*;
import java.net.*;

// Prototype tuần 1: thu mic -> UDP -> server -> nhận về -> phát loa. DÙNG TAI NGHE để tránh hú. */
public class TestClient {
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : AudioConfig.UDP_PORT;
        short userId = (short) (args.length > 2 ? Integer.parseInt(args[2]) : 1);

        AudioFormat fmt = AudioConfig.format();
        TargetDataLine mic = AudioSystem.getTargetDataLine(fmt);
        mic.open(fmt, AudioConfig.FRAME_BYTES * 4);
        SourceDataLine speaker = AudioSystem.getSourceDataLine(fmt);
        speaker.open(fmt, AudioConfig.FRAME_BYTES * 8);
        mic.start();
        speaker.start();

        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress addr = InetAddress.getByName(host);

            // Luồng nhận + phát
            Thread rx = new Thread(() -> {
                byte[] buf = new byte[2048];
                int expected = -1, lost = 0;
                try {
                    while (true) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        socket.receive(p);
                        AudioPacket ap = AudioPacket.parse(p.getData(), p.getLength());
                        if (ap == null) continue;
                        if (expected >= 0 && ap.seq > expected) {
                            lost += ap.seq - expected;
                            System.out.println("Mat " + lost + " goi (tong)");
                        }
                        expected = ap.seq + 1;
                        speaker.write(ap.payload, 0, ap.payload.length);
                    }
                } catch (Exception e) { /* socket đóng */ }
            }, "rx");
            rx.setDaemon(true);
            rx.start();

            // Luồng chính: thu và gửi
            byte[] frame = new byte[AudioConfig.FRAME_BYTES];
            int seq = 0;
            long t0 = System.currentTimeMillis();
            System.out.println("Dang gui... Ctrl+C de dung");
            while (true) {
                int n = 0;
                while (n < frame.length) n += mic.read(frame, n, frame.length - n);
                AudioPacket ap = new AudioPacket(userId, seq++, (int) (System.currentTimeMillis() - t0), frame.clone());
                byte[] data = ap.toBytes();
                socket.send(new DatagramPacket(data, data.length, addr, port));
            }
        }
    }
}