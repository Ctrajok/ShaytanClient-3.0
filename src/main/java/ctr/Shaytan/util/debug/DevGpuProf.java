package ctr.Shaytan.util.debug;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Только для разработки (-Dshaytan.devperf=true): сколько времени GPU и CPU уходит на наши проходы за кадр.
 * GPU — метки времени (glQueryCounter, можно вкладывать), результаты читаются через несколько кадров, без остановки
 * конвейера. Без флага все методы — одна проверка static final boolean.
 */
public final class DevGpuProf {
    private DevGpuProf() {
    }

    public static final boolean ON = Boolean.getBoolean("shaytan.devperf");
    /** Заморозить время шейдеров (для сравнения кадров до/после). */
    public static boolean freezeTime;

    private static final int RING = 8;

    private static final class Sec {
        final int[] a = new int[RING], b = new int[RING];
        final boolean[] pending = new boolean[RING];
        int idx;
        long gpuSum, cpuSum, cpuStart;
        int gpuN, cpuN;
    }

    private static final Map<String, Sec> SECS = new LinkedHashMap<>();
    private static long frames, frameT0 = -1L, frameT1;

    public static void frame() {
        if (!ON) return;
        long now = System.nanoTime();
        if (frameT0 < 0) frameT0 = now;
        frameT1 = now;
        frames++;
    }

    public static void begin(String name) {
        if (!ON) return;
        Sec s = SECS.computeIfAbsent(name, k -> new Sec());
        int i = s.idx;
        if (s.a[i] == 0) {
            s.a[i] = GL15.glGenQueries();
            s.b[i] = GL15.glGenQueries();
        } else if (s.pending[i]) {
            collect(s, i);
        }
        GL33.glQueryCounter(s.a[i], GL33.GL_TIMESTAMP);
        s.cpuStart = System.nanoTime();
    }

    public static void end(String name) {
        if (!ON) return;
        Sec s = SECS.get(name);
        if (s == null || s.cpuStart == 0L) return;
        int i = s.idx;
        GL33.glQueryCounter(s.b[i], GL33.GL_TIMESTAMP);
        s.cpuSum += System.nanoTime() - s.cpuStart;
        s.cpuN++;
        s.cpuStart = 0L;
        s.pending[i] = true;
        s.idx = (i + 1) % RING;
    }

    /** Только CPU (вызовы, которых много за кадр: сумма делится на число кадров). */
    public static void cpu(String name, long ns) {
        if (!ON) return;
        Sec s = SECS.computeIfAbsent(name, k -> new Sec());
        s.cpuSum += ns;
    }

    private static void collect(Sec s, int i) {
        long t0 = GL33.glGetQueryObjecti64(s.a[i], GL15.GL_QUERY_RESULT);
        long t1 = GL33.glGetQueryObjecti64(s.b[i], GL15.GL_QUERY_RESULT);
        s.pending[i] = false;
        if (t1 > t0) {
            s.gpuSum += t1 - t0;
            s.gpuN++;
        }
    }

    public static void reset() {
        for (Sec s : SECS.values()) {
            s.gpuSum = s.cpuSum = 0L;
            s.gpuN = s.cpuN = 0;
        }
        frames = 0;
        frameT0 = -1L;
    }

    public static String report(String label) {
        StringBuilder sb = new StringBuilder();
        double ms = frames > 1 ? (frameT1 - frameT0) / 1e6 / (frames - 1) : 0;
        sb.append(String.format(Locale.ROOT, "[DevPerf] %-22s кадр %.2f мс (%.0f fps, кадров %d)", label, ms, ms > 0 ? 1000.0 / ms : 0, frames));
        for (Map.Entry<String, Sec> e : SECS.entrySet()) {
            Sec s = e.getValue();
            if (s.gpuN == 0 && s.cpuSum == 0) continue;
            double gpu = s.gpuN > 0 ? s.gpuSum / 1e6 / s.gpuN : 0;
            double cpu = frames > 0 ? s.cpuSum / 1e6 / frames : 0;
            sb.append(String.format(Locale.ROOT, "\n[DevPerf]     %-14s GPU %.3f мс  CPU %.3f мс/кадр", e.getKey(), gpu, cpu));
        }
        return sb.toString();
    }
}
