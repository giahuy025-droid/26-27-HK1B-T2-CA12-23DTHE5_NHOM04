package karaoke;

import javax.sound.sampled.AudioFormat;

// Cấu hình âm thanh dùng chung cho Server và Client. */
public final class AudioConfig {
    public static final float SAMPLE_RATE = 16000f;
    public static final int BITS = 16;
    public static final int CHANNELS = 1;
    public static final int FRAME_MS = 20;
    /** 16000 * 0.02 * 2 byte = 640 byte mỗi gói. */
    public static final int FRAME_BYTES = (int) (SAMPLE_RATE * FRAME_MS / 1000) * (BITS / 8) * CHANNELS;
    public static final int UDP_PORT = 5000;

    public static AudioFormat format() {
        // signed, little-endian PCM
        return new AudioFormat(SAMPLE_RATE, BITS, CHANNELS, true, false);
    }

    private AudioConfig() {}
}