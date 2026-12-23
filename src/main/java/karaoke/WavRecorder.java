package karaoke;

import javax.sound.sampled.AudioFormat;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Ghi các khung âm thanh PCM đã phối trộn thành tệp .wav chuẩn.
 */
public class WavRecorder {
    private final Path outputPath;
    private final RandomAccessFile raf;
    private int dataBytes = 0;
    private boolean closed = false;

    public WavRecorder(Path outputPath) throws IOException {
        this.outputPath = outputPath;
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        this.raf = new RandomAccessFile(outputPath.toFile(), "rw");
        raf.setLength(0);
        // Chừa 44 byte đầu cho header WAV, sẽ cập nhật kích thước khi đóng file
        raf.write(new byte[44]);
    }

    public synchronized void writeFrame(byte[] pcm) throws IOException {
        if (closed || pcm == null || pcm.length == 0) return;
        raf.write(pcm);
        dataBytes += pcm.length;
    }

    public Path getOutputPath() {
        return outputPath;
    }

    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            raf.seek(0);
            raf.write(buildWavHeader(AudioConfig.format(), dataBytes));
        } finally {
            raf.close();
        }
    }

    private static byte[] buildWavHeader(AudioFormat fmt, int pcmBytes) throws IOException {
        int channels = fmt.getChannels();
        int sampleRate = (int) fmt.getSampleRate();
        int bitsPerSample = fmt.getSampleSizeInBits();
        int byteRate = sampleRate * channels * bitsPerSample / 8;
        int blockAlign = channels * bitsPerSample / 8;

        ByteArrayOutputStream out = new ByteArrayOutputStream(44);
        ByteBuffer buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(new byte[]{'R', 'I', 'F', 'F'});
        buf.putInt(36 + pcmBytes);
        buf.put(new byte[]{'W', 'A', 'V', 'E'});
        buf.put(new byte[]{'f', 'm', 't', ' '});
        buf.putInt(16); // kích thước chunk fmt (PCM)
        buf.putShort((short) 1); // PCM = 1
        buf.putShort((short) channels);
        buf.putInt(sampleRate);
        buf.putInt(byteRate);
        buf.putShort((short) blockAlign);
        buf.putShort((short) bitsPerSample);
        buf.put(new byte[]{'d', 'a', 't', 'a'});
        buf.putInt(pcmBytes);
        out.write(buf.array());
        return out.toByteArray();
    }
}
