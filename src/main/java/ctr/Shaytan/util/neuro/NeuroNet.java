package ctr.Shaytan.util.neuro;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * Маленькая нейросеть (многослойный перцептрон) на чистой Java: вход → 2 скрытых слоя (tanh) → выход.
 * Учится методом Adam. Выходы делятся на "регрессию" (числа, ошибка MSE)
 * и "решения" (вероятности через сигмоиду, ошибка — бинарная кросс-энтропия).
 */
public final class NeuroNet {
    public final int in, h1, h2, out;
    /** Какие выходы — вероятности (сигмоида), остальные — обычные числа. */
    private final boolean[] binary;

    private final double[][] w1, w2, w3;
    private final double[] b1, b2, b3;
    // моменты Adam
    private final double[][] mw1, vw1, mw2, vw2, mw3, vw3;
    private final double[] mb1, vb1, mb2, vb2, mb3, vb3;
    private long step = 0;

    public double lr = 0.002;
    private static final double BETA1 = 0.9, BETA2 = 0.999, EPS = 1e-8;

    public NeuroNet(int in, int h1, int h2, int out, boolean[] binary, long seed) {
        this.in = in;
        this.h1 = h1;
        this.h2 = h2;
        this.out = out;
        this.binary = binary.clone();
        Random r = new Random(seed);
        w1 = init(h1, in, r);
        w2 = init(h2, h1, r);
        w3 = init(out, h2, r);
        b1 = new double[h1];
        b2 = new double[h2];
        b3 = new double[out];
        mw1 = new double[h1][in]; vw1 = new double[h1][in];
        mw2 = new double[h2][h1]; vw2 = new double[h2][h1];
        mw3 = new double[out][h2]; vw3 = new double[out][h2];
        mb1 = new double[h1]; vb1 = new double[h1];
        mb2 = new double[h2]; vb2 = new double[h2];
        mb3 = new double[out]; vb3 = new double[out];
    }

    private static double[][] init(int rows, int cols, Random r) {
        double[][] m = new double[rows][cols];
        double s = Math.sqrt(1.0 / cols);
        for (double[] row : m) for (int j = 0; j < cols; j++) row[j] = r.nextGaussian() * s;
        return m;
    }

    /** Прямой проход. Возвращает выходы: для бинарных — вероятность 0..1. */
    public double[] predict(double[] x) {
        double[] a1 = new double[h1], a2 = new double[h2], y = new double[out];
        forward(x, a1, a2, y);
        return y;
    }

    private void forward(double[] x, double[] a1, double[] a2, double[] y) {
        for (int i = 0; i < h1; i++) {
            double s = b1[i];
            for (int j = 0; j < in; j++) s += w1[i][j] * x[j];
            a1[i] = Math.tanh(s);
        }
        for (int i = 0; i < h2; i++) {
            double s = b2[i];
            for (int j = 0; j < h1; j++) s += w2[i][j] * a1[j];
            a2[i] = Math.tanh(s);
        }
        for (int i = 0; i < out; i++) {
            double s = b3[i];
            for (int j = 0; j < h2; j++) s += w3[i][j] * a2[j];
            y[i] = binary[i] ? sigmoid(s) : s;
        }
    }

    private static double sigmoid(double s) {
        return 1.0 / (1.0 + Math.exp(-Math.max(-30, Math.min(30, s))));
    }

    /**
     * Шаг обучения на пачке примеров.
     * @param weights вес каждого выхода (например, поднять вес редких ударов)
     * @return средняя ошибка
     */
    public double train(double[][] xs, double[][] ys, double[] weights) {
        int n = xs.length;
        double[][] gw1 = new double[h1][in], gw2 = new double[h2][h1], gw3 = new double[out][h2];
        double[] gb1 = new double[h1], gb2 = new double[h2], gb3 = new double[out];
        double[] a1 = new double[h1], a2 = new double[h2], y = new double[out];
        double[] d3 = new double[out], d2 = new double[h2], d1 = new double[h1];
        double loss = 0;

        for (int k = 0; k < n; k++) {
            double[] x = xs[k], t = ys[k];
            forward(x, a1, a2, y);
            for (int i = 0; i < out; i++) {
                double wgt = weights == null ? 1 : weights[i];
                if (Double.isNaN(t[i])) { // метки нет — этот выход не учим
                    d3[i] = 0;
                    continue;
                }
                if (binary[i]) {
                    // сигмоида + кросс-энтропия: градиент по логиту = p - t
                    d3[i] = (y[i] - t[i]) * wgt;
                    double p = Math.max(1e-7, Math.min(1 - 1e-7, y[i]));
                    loss += -wgt * (t[i] * Math.log(p) + (1 - t[i]) * Math.log(1 - p));
                } else {
                    d3[i] = (y[i] - t[i]) * wgt;
                    loss += 0.5 * wgt * (y[i] - t[i]) * (y[i] - t[i]);
                }
            }
            for (int j = 0; j < h2; j++) {
                double s = 0;
                for (int i = 0; i < out; i++) s += w3[i][j] * d3[i];
                d2[j] = s * (1 - a2[j] * a2[j]);
            }
            for (int j = 0; j < h1; j++) {
                double s = 0;
                for (int i = 0; i < h2; i++) s += w2[i][j] * d2[i];
                d1[j] = s * (1 - a1[j] * a1[j]);
            }
            for (int i = 0; i < out; i++) {
                gb3[i] += d3[i];
                for (int j = 0; j < h2; j++) gw3[i][j] += d3[i] * a2[j];
            }
            for (int i = 0; i < h2; i++) {
                gb2[i] += d2[i];
                for (int j = 0; j < h1; j++) gw2[i][j] += d2[i] * a1[j];
            }
            for (int i = 0; i < h1; i++) {
                gb1[i] += d1[i];
                for (int j = 0; j < in; j++) gw1[i][j] += d1[i] * x[j];
            }
        }

        step++;
        double c1 = 1 - Math.pow(BETA1, step), c2 = 1 - Math.pow(BETA2, step);
        adam(w1, gw1, mw1, vw1, n, c1, c2);
        adam(w2, gw2, mw2, vw2, n, c1, c2);
        adam(w3, gw3, mw3, vw3, n, c1, c2);
        adam(b1, gb1, mb1, vb1, n, c1, c2);
        adam(b2, gb2, mb2, vb2, n, c1, c2);
        adam(b3, gb3, mb3, vb3, n, c1, c2);
        return loss / n;
    }

    private void adam(double[][] w, double[][] g, double[][] m, double[][] v, int n, double c1, double c2) {
        for (int i = 0; i < w.length; i++) adam(w[i], g[i], m[i], v[i], n, c1, c2);
    }

    private void adam(double[] w, double[] g, double[] m, double[] v, int n, double c1, double c2) {
        for (int i = 0; i < w.length; i++) {
            double gi = Math.max(-5, Math.min(5, g[i] / n));
            m[i] = BETA1 * m[i] + (1 - BETA1) * gi;
            v[i] = BETA2 * v[i] + (1 - BETA2) * gi * gi;
            w[i] -= lr * (m[i] / c1) / (Math.sqrt(v[i] / c2) + EPS);
        }
    }

    // ------------------------------------------------------------- сохранение

    public void write(DataOutputStream o) throws IOException {
        o.writeInt(in); o.writeInt(h1); o.writeInt(h2); o.writeInt(out);
        o.writeLong(step);
        for (double[][] w : new double[][][]{w1, w2, w3}) for (double[] row : w) for (double d : row) o.writeDouble(d);
        for (double[] b : new double[][]{b1, b2, b3}) for (double d : b) o.writeDouble(d);
    }

    /** Загрузить веса; false — файл от другой версии сети. */
    public boolean read(DataInputStream i) throws IOException {
        if (i.readInt() != in || i.readInt() != h1 || i.readInt() != h2 || i.readInt() != out) return false;
        step = i.readLong();
        for (double[][] w : new double[][][]{w1, w2, w3}) for (double[] row : w) for (int j = 0; j < row.length; j++) row[j] = i.readDouble();
        for (double[] b : new double[][]{b1, b2, b3}) for (int j = 0; j < b.length; j++) b[j] = i.readDouble();
        return true;
    }

    public long steps() {
        return step;
    }
}
