package karaoke;

import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Dịch vụ tìm kiếm, tải âm thanh online bằng yt-dlp + ffmpeg,
 * chuẩn hóa về PCM 16kHz Mono 16-bit và lấy ảnh nền + lời LRC từ LRCLIB.
 */
public class OnlineSongService {

    public record SearchItem(String videoId, String duration, String title, String thumbUrl) {}

    private final String ytDlpCmd;
    private final String ffmpegCmd;
    private final HttpClient httpClient;
    private final ConcurrentHashMap<String, Object> downloadLocks = new ConcurrentHashMap<>();

    public OnlineSongService() {
        this.ytDlpCmd  = resolveTool("tools/yt-dlp.exe", "yt-dlp");
        this.ffmpegCmd = resolveTool("tools/ffmpeg.exe", "ffmpeg");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    private String resolveTool(String localPath, String fallbackCmd) {
        Path p = Paths.get(localPath);
        return Files.exists(p) ? p.toAbsolutePath().toString() : fallbackCmd;
    }

    /** Tìm kiếm top video karaoke/beat trên YouTube qua yt-dlp. */
    public List<SearchItem> search(String keyword, int limit) throws Exception {
        String query = keyword.trim();
        String lower = query.toLowerCase(Locale.ROOT);
        if (!lower.contains("karaoke") && !lower.contains("beat") && !lower.contains("instrumental")) {
            query = query + " karaoke beat";
        }

        List<String> cmd = List.of(
                ytDlpCmd,
                "--flat-playlist",
                "--no-warnings",
                "--encoding", "utf-8",
                "--print", "%(id)s|%(duration_string)s|%(title)s|%(thumbnail)s",
                "ytsearch" + limit + ":" + query
        );

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process proc = pb.start();

        List<SearchItem> results = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\\|", 4);
                if (parts.length == 4 && parts[0].matches("[A-Za-z0-9_-]{6,15}")) {
                    String dur = parts[1].equals("NA") ? "--:--" : parts[1];
                    results.add(new SearchItem(parts[0], dur, parts[2].trim(), parts[3].trim()));
                }
            }
        }
        boolean ok = proc.waitFor(20, TimeUnit.SECONDS);
        if (!ok) {
            proc.destroyForcibly();
            throw new IOException("Tìm kiếm quá thời gian chờ (timeout).");
        }
        return results;
    }

    /**
     * Tải audio từ YouTube, chuẩn hóa về WAV 16kHz Mono 16-bit PCM,
     * tải ảnh nền và tìm lời LRC từ LRCLIB, lưu cache vào thư mục songsDir.
     */
    public String downloadAndPrepare(
            String videoId,
            String rawTitle,
            String thumbUrl,
            Path songsDir,
            Consumer<String> onStatus
    ) throws Exception {
        if (!videoId.matches("[A-Za-z0-9_-]{6,15}")) {
            throw new IllegalArgumentException("Video ID không hợp lệ.");
        }

        Object lock = downloadLocks.computeIfAbsent(videoId, k -> new Object());
        synchronized (lock) {
            try {
                Files.createDirectories(songsDir);
                Path bgDir = songsDir.resolve("nen");
                Files.createDirectories(bgDir);

                String safeName = sanitizeSongName(rawTitle, videoId);
                Path wavFile = songsDir.resolve(safeName + ".wav");
                Path vidFile = songsDir.resolve(safeName + ".vid");
                Path lrcFile = songsDir.resolve(safeName + ".lrc");
                Path bgFile  = bgDir.resolve(safeName + ".jpg");

                if (Files.exists(wavFile) && Files.size(wavFile) > 44 && Files.exists(vidFile)) {
                    if (!Files.exists(bgFile)) {
                        onStatus.accept("Đang tải bổ sung ảnh nền bài hát...");
                        downloadYoutubeThumbnail(videoId, thumbUrl, bgFile);
                    }
                    if (!Files.exists(lrcFile)) {
                        onStatus.accept("Đang tìm bổ sung lời bài hát...");
                        fetchLyricsFromLrcLib(rawTitle, lrcFile);
                    }
                    onStatus.accept("Đã có sẵn trong bộ nhớ đệm: " + safeName);
                    return safeName;
                }

                onStatus.accept("Đang tải video karaoke từ máy chủ online...");
                Path tempPrefix = songsDir.resolve(".tmp_" + videoId);
                Path tempWav = songsDir.resolve(".tmp_" + videoId + ".wav");
                Path tempVid = songsDir.resolve(".tmp_" + videoId + ".vid");
                String url = "https://www.youtube.com/watch?v=" + videoId;

                List<String> dlCmd = List.of(
                        ytDlpCmd,
                        "-f", "best[height<=360]/bestvideo[height<=360]+bestaudio/bestaudio/best",
                        "--no-playlist",
                        "--no-warnings",
                        "-o", tempPrefix.toAbsolutePath() + ".%(ext)s",
                        url
                );
                runProcess(dlCmd, 120);

                Path downloadedRaw;
                try (Stream<Path> st = Files.list(songsDir)) {
                    downloadedRaw = st
                            .filter(p -> p.getFileName().toString().startsWith(".tmp_" + videoId + "."))
                            .findFirst()
                            .orElseThrow(() -> new IOException("Không tải được luồng âm thanh."));
                }

                if (!Files.exists(wavFile) || Files.size(wavFile) <= 44) {
                    onStatus.accept("Đang chuẩn hóa âm thanh 16kHz Mono PCM...");
                    List<String> ffCmd = List.of(
                            ffmpegCmd, "-y",
                            "-i", downloadedRaw.toAbsolutePath().toString(),
                            "-vn",
                            "-ar", String.valueOf((int) AudioConfig.SAMPLE_RATE),
                            "-ac", String.valueOf(AudioConfig.CHANNELS),
                            "-c:a", "pcm_s16le",
                            tempWav.toAbsolutePath().toString()
                    );
                    runProcess(ffCmd, 60);
                    Files.move(tempWav, wavFile, StandardCopyOption.REPLACE_EXISTING);
                }

                if (!Files.exists(vidFile)) {
                    onStatus.accept("Đang trích xuất khung hình video karaoke...");
                    try {
                        List<String> vidCmd = List.of(
                                ffmpegCmd, "-y",
                                "-i", downloadedRaw.toAbsolutePath().toString(),
                                "-an",
                                "-vf", "fps=8,scale=512:-2",
                                "-fps_mode", "cfr",
                                "-q:v", "7",
                                "-f", "mjpeg",
                                tempVid.toAbsolutePath().toString()
                        );
                        runProcess(vidCmd, 90);
                        if (Files.exists(tempVid) && Files.size(tempVid) > 0) {
                            Files.move(tempVid, vidFile, StandardCopyOption.REPLACE_EXISTING);
                        }
                    } catch (Exception ignored) {
                        Files.deleteIfExists(tempVid);
                    }
                }
                Files.deleteIfExists(downloadedRaw);

                if (!Files.exists(bgFile)) {
                    onStatus.accept("Đang tải ảnh nền bài hát...");
                    downloadYoutubeThumbnail(videoId, thumbUrl, bgFile);
                }

                // Chỉ tìm lời LRC khi không trích xuất được video (vì video karaoke YouTube đã có sẵn chữ)
                if (!Files.exists(vidFile) && !Files.exists(lrcFile)) {
                    onStatus.accept("Đang tìm lời karaoke đồng bộ (LRC)...");
                    fetchLyricsFromLrcLib(rawTitle, lrcFile);
                }

                onStatus.accept("Hoàn tất chuẩn bị bài: " + safeName);
                return safeName;
            } finally {
                downloadLocks.remove(videoId);
            }
        }
    }

    private void runProcess(List<String> cmd, int timeoutSec) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (output.length() < 1500) output.append(line).append('\n');
            }
        }
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("Tiến trình xử lý âm thanh bị timeout.");
        }
        if (p.exitValue() != 0) {
            String errText = output.toString();
            if (errText.contains("403: Forbidden") || errText.contains("DRM protected")) {
                throw new IOException("Video bị YouTube chặn hoặc bảo vệ bản quyền (403/DRM), vui lòng chọn bản khác.");
            }
            throw new IOException("Lỗi thực thi tool (" + p.exitValue() + "): " + errText);
        }
    }

    private void downloadYoutubeThumbnail(String videoId, String thumbUrl, Path dest) {
        List<String> candidates = new ArrayList<>();
        if (thumbUrl != null && thumbUrl.startsWith("http") && !thumbUrl.contains(".webp")) {
            candidates.add(thumbUrl);
        }
        candidates.add("https://i.ytimg.com/vi/" + videoId + "/maxresdefault.jpg");
        candidates.add("https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg");
        for (String url : candidates) {
            if (downloadThumbnail(url, dest)) {
                return;
            }
        }
    }

    private boolean downloadThumbnail(String thumbUrl, Path dest) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(thumbUrl))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<byte[]> res = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 200 && res.body().length > 1024) {
                Files.write(dest, res.body());
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void fetchLyricsFromLrcLib(String rawTitle, Path destLrc) {
        try {
            String cleanQuery = cleanTitleForLyrics(rawTitle);
            if (tryFetchLrcLib(cleanQuery, destLrc)) return;

            // Thử lại với phần tên bài trước dấu '-' hoặc bỏ số/từ phụ nếu lần đầu không có
            int dash = cleanQuery.indexOf('-');
            if (dash > 0) {
                String beforeDash = cleanQuery.substring(0, dash).trim();
                if (!beforeDash.isEmpty() && tryFetchLrcLib(beforeDash, destLrc)) return;
            }
            String[] words = cleanQuery.replace("-", " ").trim().split("\\s+");
            if (words.length > 3) {
                String shorter = String.join(" ", Arrays.copyOfRange(words, 0, Math.min(4, words.length)));
                tryFetchLrcLib(shorter, destLrc);
            }
        } catch (Exception ignored) {}
    }

    private boolean tryFetchLrcLib(String query, Path destLrc) {
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://lrclib.net/api/search?q=" + encoded))
                    .header("User-Agent", "KaraokeNhom04/1.0")
                    .timeout(Duration.ofSeconds(10))
                    .GET().build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) return false;

            String synced = extractFirstJsonStringField(res.body(), "syncedLyrics", true);
            if (synced != null && !synced.isBlank()) {
                Files.writeString(destLrc, synced, StandardCharsets.UTF_8);
                return true;
            }
            String plain = extractFirstJsonStringField(res.body(), "plainLyrics", false);
            if (plain != null && !plain.isBlank()) {
                Files.writeString(destLrc, convertPlainToLrc(plain), StandardCharsets.UTF_8);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static String convertPlainToLrc(String plain) {
        StringBuilder sb = new StringBuilder();
        long ms = 5000L;
        for (String line : plain.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            long min = (ms / 1000L) / 60L;
            long sec = (ms / 1000L) % 60L;
            long cs = (ms % 1000L) / 10L;
            sb.append(String.format("[%02d:%02d.%02d]%s%n", min, sec, cs, t));
            ms += 4000L;
        }
        return sb.toString();
    }

    private String cleanTitleForLyrics(String title) {
        String s = title
                .replaceAll("(?i)\\[.*?\\]|\\(.*?\\)", " ")
                .replaceAll("(?i)\\b(karaoke|beat|nhac song|nhạc sống|tone nam|tone nu|tone nữ|official|mv|hd|4k|lyrics|lyric|cover|gốc|goc|chuẩn|chuan|version|ver|r&b|remix|lofi|acoustic|ballad|playback|song ca|duet|piano|guitar)\\b", " ")
                .replaceAll("[|–—_]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return s.isEmpty() ? title : s;
    }

    private String extractFirstJsonStringField(String json, String fieldName, boolean requireTimestamp) {
        Pattern p = Pattern.compile("\"" + fieldName + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = p.matcher(json);
        while (m.find()) {
            String raw = m.group(1);
            if (raw != null && (!requireTimestamp || raw.contains("[0"))) {
                return unescapeJsonString(raw);
            }
        }
        return null;
    }

    private String unescapeJsonString(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case 'u' -> {
                        if (i + 4 < s.length()) {
                            int code = Integer.parseInt(s.substring(i + 1, i + 5), 16);
                            sb.append((char) code);
                            i += 4;
                        }
                    }
                    default -> sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private String sanitizeSongName(String rawTitle, String videoId) {
        String base = Normalizer.normalize(rawTitle, Normalizer.Form.NFC)
                .replaceAll("[\\\\/:*?\"<>|]", "")
                .replaceAll("\\s+", "_")
                .trim();
        if (base.length() > 45) base = base.substring(0, 45);
        if (base.isEmpty()) base = "OnlineSong";
        return base + "_" + videoId.substring(0, Math.min(4, videoId.length()));
    }
}
