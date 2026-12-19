package karaoke;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc và phân tích tệp lời bài hát định dạng .lrc ([mm:ss.xx] lời bài hát).
 */
public class LrcParser {

    public static class LrcLine {
        public final long timeMs;
        public final String text;

        public LrcLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    private static final Pattern LINE_PATTERN = Pattern.compile("\\[(\\d{2}):(\\d{2})(?:\\.(\\d{2,3}))?](.*)");

    public static List<LrcLine> parse(Path lrcFile) throws IOException {
        List<LrcLine> lines = new ArrayList<>();
        if (lrcFile == null || !Files.isRegularFile(lrcFile)) {
            return lines;
        }
        for (String raw : Files.readAllLines(lrcFile, StandardCharsets.UTF_8)) {
            Matcher m = LINE_PATTERN.matcher(raw.trim());
            if (m.matches()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String fracStr = m.group(3);
                long ms = 0;
                if (fracStr != null) {
                    ms = fracStr.length() == 2 ? Long.parseLong(fracStr) * 10 : Long.parseLong(fracStr);
                }
                long totalMs = min * 60_000L + sec * 1_000L + ms;
                String text = m.group(4).trim();
                lines.add(new LrcLine(totalMs, text));
            }
        }
        lines.sort(Comparator.comparingLong(l -> l.timeMs));
        return lines;
    }

    public static int getLineIndexAt(List<LrcLine> lines, long elapsedMs) {
        if (lines == null || lines.isEmpty()) return -1;
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs <= elapsedMs) {
                idx = i;
            } else {
                break;
            }
        }
        return idx;
    }
}
