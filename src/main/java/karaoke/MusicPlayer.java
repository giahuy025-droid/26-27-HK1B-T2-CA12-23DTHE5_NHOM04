package karaoke;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

// Đọc file WAV, đổi về định dạng chuẩn và đưa từng gói 20 ms vào hàng đợi phát. */
public final class MusicPlayer extends Thread {
    private final Path file;
    private final BlockingQueue<byte[]> queue;
    private final Runnable onFinished;
    private final Object pauseLock = new Object();
    private volatile boolean stopped;
    private volatile boolean paused;

    public MusicPlayer(Path file, BlockingQueue<byte[]> queue, Runnable onFinished) {
        super("music-player");
        this.file = file;
        this.queue = queue;
        this.onFinished = onFinished;
        setDaemon(true);
    }

    public boolean isPaused() {
        return paused;
    }

    public void pausePlayback() {
        paused = true;
    }

    public void resumePlayback() {
        synchronized (pauseLock) {
            paused = false;
            pauseLock.notifyAll();
        }
    }

    public void end() {
        stopped = true;
        resumePlayback();
        interrupt();
    }

    @Override
    public void run() {
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream in = AudioSystem.getAudioInputStream(AudioConfig.format(), raw)) {
            byte[] frame = new byte[AudioConfig.FRAME_BYTES];
            while (!stopped) {
                synchronized (pauseLock) {
                    while (paused && !stopped) {
                        pauseLock.wait();
                    }
                }
                if (stopped) break;
                int n = in.readNBytes(frame, 0, frame.length);
                if (n <= 0) break;
                if (n < frame.length) Arrays.fill(frame, n, frame.length, (byte) 0);
                byte[] copy = frame.clone();
                while (!stopped && !queue.offer(copy, 50, TimeUnit.MILLISECONDS)) {
                    // Đợi hàng đợi trống bớt
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.out.println("Audio playback error (" + file.getFileName() + "): " + e);
        }
        if (!stopped && onFinished != null) onFinished.run();
    }
}