package karaoke;

import java.nio.ByteBuffer;

// Gói UDP: [userId:2][token:4][seq:4][timestampMs:4][payload PCM]. */
public final class AudioPacket {
    public static final int HEADER = 14;

    public final short userId;
    public final int token;
    public final int seq;
    public final int timestamp;
    public final byte[] payload;

    public AudioPacket(short userId, int seq, int timestamp, byte[] payload) {
        this(userId, 0, seq, timestamp, payload);
    }

    public AudioPacket(short userId, int token, int seq, int timestamp, byte[] payload) {
        this.userId = userId;
        this.token = token;
        this.seq = seq;
        this.timestamp = timestamp;
        this.payload = payload;
    }

    public byte[] toBytes() {
        ByteBuffer b = ByteBuffer.allocate(HEADER + payload.length);
        b.putShort(userId).putInt(token).putInt(seq).putInt(timestamp).put(payload);
        return b.array();
    }

    public static AudioPacket parse(byte[] data, int len) {
        if (len < HEADER) return null;
        ByteBuffer b = ByteBuffer.wrap(data, 0, len);
        short uid = b.getShort();
        int token = b.getInt();
        int seq = b.getInt();
        int ts = b.getInt();
        byte[] pcm = new byte[len - HEADER];
        b.get(pcm);
        return new AudioPacket(uid, token, seq, ts, pcm);
    }
}