package karaoke;

import javax.sound.sampled.AudioFormat;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

// Cấu hình âm thanh dùng chung cho Server và Client. */
public final class AudioConfig {
    public static final float SAMPLE_RATE = 16000f;
    public static final int BITS = 16;
    public static final int CHANNELS = 1;
    public static final int FRAME_MS = 20;
    /** 16000 * 0.02 * 2 byte = 640 byte mỗi gói. */
    public static final int FRAME_BYTES = (int) (SAMPLE_RATE * FRAME_MS / 1000) * (BITS / 8) * CHANNELS;
    public static final int BYTES_PER_MS = FRAME_BYTES / FRAME_MS;
    public static final int UDP_PORT = 5000;

    public static AudioFormat format() {
        // signed, little-endian PCM
        return new AudioFormat(SAMPLE_RATE, BITS, CHANNELS, true, false);
    }

    /** Tải trước dữ liệu PCM chuẩn của bài hát từ Server qua cổng TCP FILE_PORT (phòng mặc định). */
    public static byte[] downloadSongPcm(String host, int songIdx, int expectedBytes) throws IOException {
        return downloadSongPcm(host, "default", songIdx, expectedBytes);
    }

    /** Tải trước dữ liệu PCM chuẩn của bài hát từ một phòng cụ thể qua cổng TCP FILE_PORT. */
    public static byte[] downloadSongPcm(String host, String room, int songIdx, int expectedBytes) throws IOException {
        return downloadFileBytes("GET " + room + " " + songIdx, host, expectedBytes);
    }

    /** Tải trước luồng khung hình video MJPEG của bài hát từ một phòng cụ thể qua cổng TCP FILE_PORT. */
    public static byte[] downloadSongVideo(String host, String room, int songIdx, int expectedBytes) throws IOException {
        return downloadFileBytes("GET_VIDEO " + room + " " + songIdx, host, expectedBytes);
    }

    private static byte[] downloadFileBytes(String command, String host, int expectedBytes) throws IOException {
        try (Socket s = new Socket(host, Protocol.FILE_PORT)) {
            PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
            out.println(command);
            InputStream in = s.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(expectedBytes, 1024));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        }
    }

    /** Lọc bỏ tiếng ù tần số thấp (DC-block), giảm tạp âm nền nhẹ và khuếch đại khung PCM micro. */
    public static byte[] amplifyPcm(byte[] src, float gain) {
        if (src == null) return null;
        byte[] out = new byte[src.length];

        // 1. Lọc thông cao đơn giản loại bỏ nhiễu ù 50/60Hz và lệch DC
        int samples = src.length / 2;
        double[] filtered = new double[samples];
        double prevX = 0;
        double prevY = 0;
        double avgAbs = 0;
        for (int i = 0; i < samples; i++) {
            int idx = i * 2;
            short s = (short) ((src[idx] & 0xFF) | (src[idx + 1] << 8));
            double x = s;
            double y = x - prevX + 0.95 * prevY;
            prevX = x;
            prevY = y;
            filtered[i] = y;
            avgAbs += Math.abs(y);
        }
        avgAbs = samples > 0 ? (avgAbs / samples) : 0;

        // 2. Cổng giảm nhiễu nhẹ (Noise Gate) khi không nói để tránh khuếch đại tiếng quạt/ù nền
        double effectiveGain = gain;
        if (avgAbs < 45.0) {
            effectiveGain *= 0.15;
        } else if (avgAbs < 90.0) {
            effectiveGain *= 0.5;
        }

        for (int i = 0; i < samples; i++) {
            int idx = i * 2;
            int scaled = (int) Math.round(filtered[i] * effectiveGain);
            if (scaled > 32767) scaled = 32767;
            else if (scaled < -32768) scaled = -32768;
            out[idx] = (byte) (scaled & 0xFF);
            out[idx + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }

    /** Điều chỉnh âm lượng đầu ra tổng (loa/tai nghe) cho khung PCM đã phối trộn. */
    public static byte[] scaleOutputPcm(byte[] src, float gain) {
        if (src == null) return null;
        if (Math.abs(gain - 1.0f) < 0.01f) return src;
        byte[] out = new byte[src.length];
        for (int i = 0; i + 1 < src.length; i += 2) {
            short s = (short) ((src[i] & 0xFF) | (src[i + 1] << 8));
            int scaled = Math.round(s * gain);
            if (scaled > 32767) scaled = 32767;
            else if (scaled < -32768) scaled = -32768;
            out[i] = (byte) (scaled & 0xFF);
            out[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }

    /** Trộn khung nhạc nền và khung giọng hát theo phần trăm âm lượng riêng biệt. */
    public static byte[] mixAndScale(byte[] music, int musicVolPercent, byte[] voice, int voiceVolPercent) {
        byte[] out = new byte[FRAME_BYTES];
        double mScale = Math.max(0, Math.min(100, musicVolPercent)) / 100.0;
        double vScale = Math.max(0, Math.min(100, voiceVolPercent)) / 100.0;
        for (int i = 0; i + 1 < FRAME_BYTES; i += 2) {
            int sum = 0;
            if (music != null && i + 1 < music.length && mScale > 0) {
                short ms = (short) ((music[i] & 0xFF) | (music[i + 1] << 8));
                sum += (int) Math.round(ms * mScale);
            }
            if (voice != null && i + 1 < voice.length && vScale > 0) {
                short vs = (short) ((voice[i] & 0xFF) | (voice[i + 1] << 8));
                sum += (int) Math.round(vs * vScale);
            }
            if (sum > 32767) sum = 32767;
            else if (sum < -32768) sum = -32768;
            out[i] = (byte) (sum & 0xFF);
            out[i + 1] = (byte) ((sum >> 8) & 0xFF);
        }
        return out;
    }

    private AudioConfig() {}
}