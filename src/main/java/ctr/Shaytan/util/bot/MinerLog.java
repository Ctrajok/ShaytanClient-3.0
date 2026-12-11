package ctr.Shaytan.util.bot;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Текстовый журнал NeuroMiner: files/neurominer_logs/<вид>_<дата>.log.
 * Строка = "секунды_с_начала  событие". Пишется буферно, сбрасывается раз в секунду и при закрытии.
 */
public final class MinerLog {
    public static final File DIR = new File("files/neurominer_logs");
    private static final int MAX_LINES = 300_000;

    private BufferedWriter out;
    private File file;
    private long startMs, lastFlush;
    private int lines;
    private String lastState = "";

    public boolean open(String kind) {
        close(null);
        try {
            DIR.mkdirs();
            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
            file = new File(DIR, kind + "_" + stamp + ".log");
            out = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8);
            startMs = lastFlush = System.currentTimeMillis();
            lines = 0;
            lastState = "";
            return true;
        } catch (IOException e) {
            out = null;
            return false;
        }
    }

    public boolean isOpen() {
        return out != null;
    }

    public File file() {
        return file;
    }

    public void line(String s) {
        if (out == null || lines >= MAX_LINES) return;
        long now = System.currentTimeMillis();
        try {
            out.write(String.format(Locale.ROOT, "%8.2f  ", (now - startMs) / 1000.0));
            out.write(s);
            out.newLine();
            if (++lines == MAX_LINES) out.write("... журнал слишком длинный, дальше не пишу\n");
            if (now - lastFlush > 1000) {
                out.flush();
                lastFlush = now;
            }
        } catch (IOException e) {
            out = null;
        }
    }

    /** Пишет состояние, только если оно поменялось (чтобы не забивать журнал одинаковыми строками). */
    public void state(String s) {
        if (s.equals(lastState)) return;
        lastState = s;
        line("STATE " + s);
    }

    public void close(String summary) {
        if (out == null) return;
        try {
            if (summary != null) {
                out.write(summary);
                out.newLine();
            }
            out.close();
        } catch (IOException ignored) {
        }
        out = null;
    }
}
