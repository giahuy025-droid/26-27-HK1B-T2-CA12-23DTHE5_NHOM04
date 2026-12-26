package karaoke;

import java.util.TreeMap;

/**
 * Bộ đệm chống dao động trễ (Jitter Buffer) cho luồng âm thanh UDP.
 * Sắp xếp gói tin theo Sequence Number, xử lý mất gói bằng cách lặp khung trước
 * và thống kê tỷ lệ mất gói, độ dao động trễ (jitter).
 */
public class JitterBuffer {
    private static final int TARGET_FRAMES = 3; // 60 ms đệm ban đầu
    private static final int MAX_FRAMES = 12;

    private final TreeMap<Integer, AudioPacket> buffer = new TreeMap<>();
    private final byte[] silence = new byte[AudioConfig.FRAME_BYTES];

    private int expectedSeq = -1;
    private boolean primed = false;
    private byte[] lastFrame;
    private int emptyPolls = 0;

    private long receivedCount = 0;
    private long lostCount = 0;
    private long lastArrivalMs = -1;
    private double jitterMs = 0;

    public synchronized void push(AudioPacket packet) {
        if (packet == null || packet.payload.length == 0) return;

        long now = System.currentTimeMillis();
        if (lastArrivalMs >= 0) {
            double diff = Math.abs((now - lastArrivalMs) - AudioConfig.FRAME_MS);
            jitterMs += (diff - jitterMs) / 16.0;
        }
        lastArrivalMs = now;
        receivedCount++;

        if (expectedSeq < 0) {
            expectedSeq = packet.seq;
        }
        // Bỏ qua gói đến quá trễ đã phát qua rồi
        if (packet.seq < expectedSeq) {
            return;
        }

        buffer.put(packet.seq, packet);
        while (buffer.size() > MAX_FRAMES) {
            buffer.pollFirstEntry();
        }
        if (!primed && buffer.size() >= TARGET_FRAMES) {
            primed = true;
        }
    }

    /**
     * Lấy khung PCM tiếp theo để phát. Trả về null nếu chưa đủ đệm ban đầu.
     */
    public synchronized byte[] poll() {
        if (!primed) return null;

        AudioPacket pkt = buffer.remove(expectedSeq);
        if (pkt != null) {
            expectedSeq++;
            emptyPolls = 0;
            lastFrame = pkt.payload;
            return pkt.payload;
        }

        // Nếu trong buffer có gói mới hơn -> gói expectedSeq đã bị mất
        if (!buffer.isEmpty() && buffer.firstKey() > expectedSeq) {
            lostCount++;
            expectedSeq++;
            emptyPolls = 0;
            return lastFrame != null ? lastFrame : silence;
        }

        // Buffer tạm rỗng: chỉ lặp tối đa 2 khung (40 ms) rồi chuyển về im lặng để tránh tiếng ù 50Hz
        emptyPolls++;
        if (emptyPolls <= 2 && lastFrame != null) {
            return lastFrame;
        }
        lastFrame = null;
        return silence;
    }

    public synchronized double getPacketLossPercent() {
        long total = receivedCount + lostCount;
        if (total == 0) return 0.0;
        return (lostCount * 100.0) / total;
    }

    public synchronized int getBufferSize() {
        return buffer.size();
    }

    public synchronized int getJitterMs() {
        return (int) Math.round(jitterMs);
    }

    public synchronized void reset() {
        buffer.clear();
        expectedSeq = -1;
        primed = false;
        lastFrame = null;
        emptyPolls = 0;
        receivedCount = 0;
        lostCount = 0;
        lastArrivalMs = -1;
        jitterMs = 0;
    }
}
