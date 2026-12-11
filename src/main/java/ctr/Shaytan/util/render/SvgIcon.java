package ctr.Shaytan.util.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Настоящая отрисовка SVG-иконок из ресурсов: файл разбирается и рисуется Java2D со сглаживанием
 * в текстуру нужного размера (в реальных пикселях экрана), поэтому иконка чёткая на любом масштабе GUI.
 *
 * Поддерживается то, что нужно иконкам: path (M L H V C S Q Z, абсолютные и относительные),
 * circle, ellipse, rect (rx), g с transform (translate/rotate/scale), fill/stroke/opacity,
 * linearGradient (в долях фигуры) и CSS-переменные: style="fill: var(--accent1, #FF6FD8)" —
 * значения переменных передаются из кода (цвета темы).
 */
public final class SvgIcon {
    private final String resource;
    private final Identifier id;
    private Document doc;
    private int lastKey = 0;
    private boolean failed = false;

    public SvgIcon(String resource, String textureName) {
        this.resource = resource;
        this.id = Identifier.of("shaytanclient", "dynamic/" + textureName);
    }

    /** @return id текстуры, перерисованной под этот размер и цвета (кэшируется). null — не удалось. */
    public Identifier get(int px, Map<String, Integer> vars) {
        if (failed) return null;
        px = Math.max(8, Math.min(512, px));
        int key = px * 31 + vars.hashCode();
        if (key == lastKey) return id;
        try {
            if (doc == null) {
                try (InputStream in = SvgIcon.class.getResourceAsStream(resource)) {
                    if (in == null) throw new IllegalStateException("нет ресурса " + resource);
                    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
                    f.setNamespaceAware(false);
                    doc = f.newDocumentBuilder().parse(in);
                }
            }
            BufferedImage img = render(px, vars);
            NativeImage ni = new NativeImage(px, px, true);
            for (int y = 0; y < px; y++) for (int x = 0; x < px; x++) ni.setColorArgb(x, y, img.getRGB(x, y));
            NativeImageBackedTexture tex = new NativeImageBackedTexture(ni);
            tex.setFilter(true, false);
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
            lastKey = key;
            return id;
        } catch (Throwable t) {
            failed = true;
            t.printStackTrace();
            return null;
        }
    }

    // ------------------------------------------------------------------ рендер

    private Map<String, Integer> vars;
    private final Map<String, Element> defs = new HashMap<>();

    private BufferedImage render(int px, Map<String, Integer> vars) {
        this.vars = vars;
        Element root = doc.getDocumentElement();
        defs.clear();
        collectIds(root);
        float[] vb = {0, 0, 24, 24};
        String vbs = root.getAttribute("viewBox");
        if (!vbs.isBlank()) {
            String[] p = vbs.trim().split("[\\s,]+");
            for (int i = 0; i < 4 && i < p.length; i++) vb[i] = Float.parseFloat(p[i]);
        }
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.scale(px / vb[2], px / vb[3]);
        g.translate(-vb[0], -vb[1]);
        draw(g, root, 1f);
        g.dispose();
        return img;
    }

    private void collectIds(Element e) {
        if (!e.getAttribute("id").isEmpty()) defs.put(e.getAttribute("id"), e);
        NodeList ch = e.getChildNodes();
        for (int i = 0; i < ch.getLength(); i++) if (ch.item(i) instanceof Element c) collectIds(c);
    }

    private void draw(Graphics2D g, Element e, float opacity) {
        String tag = e.getTagName();
        if (tag.equals("defs") || tag.equals("linearGradient") || tag.equals("radialGradient")) return;
        AffineTransform saved = g.getTransform();
        applyTransform(g, attr(e, "transform"));
        float op = opacity * num(attr(e, "opacity"), 1f);
        Shape shape = switch (tag) {
            case "path" -> path(attr(e, "d"));
            case "circle" -> {
                float r = num(attr(e, "r"), 0);
                yield new Ellipse2D.Float(num(attr(e, "cx"), 0) - r, num(attr(e, "cy"), 0) - r, r * 2, r * 2);
            }
            case "ellipse" -> {
                float rx = num(attr(e, "rx"), 0), ry = num(attr(e, "ry"), 0);
                yield new Ellipse2D.Float(num(attr(e, "cx"), 0) - rx, num(attr(e, "cy"), 0) - ry, rx * 2, ry * 2);
            }
            case "rect" -> {
                float rx = num(attr(e, "rx"), 0);
                yield new RoundRectangle2D.Float(num(attr(e, "x"), 0), num(attr(e, "y"), 0), num(attr(e, "width"), 0),
                        num(attr(e, "height"), 0), rx * 2, num(attr(e, "ry"), rx) * 2);
            }
            default -> null;
        };
        if (shape != null) {
            String fill = attr(e, "fill");
            if (fill.isEmpty()) fill = "#000";
            Paint fp = paint(fill, shape, op * num(attr(e, "fill-opacity"), 1f));
            if (fp != null) {
                g.setPaint(fp);
                g.fill(shape);
            }
            String stroke = attr(e, "stroke");
            Paint sp = stroke.isEmpty() ? null : paint(stroke, shape, op * num(attr(e, "stroke-opacity"), 1f));
            if (sp != null) {
                g.setPaint(sp);
                g.setStroke(new BasicStroke(num(attr(e, "stroke-width"), 1f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }
        }
        NodeList ch = e.getChildNodes();
        for (int i = 0; i < ch.getLength(); i++) {
            Node n = ch.item(i);
            if (n instanceof Element c) draw(g, c, op);
        }
        g.setTransform(saved);
    }

    /** Атрибут с учётом style="prop: value; ..." (style важнее). */
    private static String attr(Element e, String name) {
        String style = e.getAttribute("style");
        if (!style.isEmpty()) {
            for (String part : style.split(";")) {
                int c = part.indexOf(':');
                if (c > 0 && part.substring(0, c).trim().equals(name)) return part.substring(c + 1).trim();
            }
        }
        return e.getAttribute(name).trim();
    }

    private static float num(String s, float def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return Float.parseFloat(s.replace("px", ""));
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private Paint paint(String v, Shape shape, float opacity) {
        v = v.trim();
        if (v.equals("none")) return null;
        if (v.startsWith("url(")) {
            String ref = v.substring(v.indexOf('#') + 1, v.indexOf(')'));
            Element grad = defs.get(ref);
            if (grad != null && grad.getTagName().equals("linearGradient")) return gradient(grad, shape, opacity);
            return null;
        }
        Integer c = color(v);
        if (c == null) return null;
        return withOpacity(c, opacity);
    }

    private static Color withOpacity(int argb, float opacity) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0, Math.min(1, opacity)));
        return new Color((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, a);
    }

    private Paint gradient(Element grad, Shape shape, float opacity) {
        Rectangle2D b = shape.getBounds2D();
        float x1 = num(grad.getAttribute("x1"), 0), y1 = num(grad.getAttribute("y1"), 0);
        float x2 = num(grad.getAttribute("x2"), 1), y2 = num(grad.getAttribute("y2"), 0);
        NodeList stops = grad.getElementsByTagName("stop");
        int n = stops.getLength();
        if (n == 0) return null;
        float[] fr = new float[n];
        Color[] cols = new Color[n];
        float last = -1;
        for (int i = 0; i < n; i++) {
            Element s = (Element) stops.item(i);
            float off = num(s.getAttribute("offset").replace("%", ""), 0);
            if (s.getAttribute("offset").contains("%")) off /= 100f;
            off = Math.max(off, last + 1e-4f);
            last = off;
            fr[i] = Math.min(1f, off);
            String sc = attr(s, "stop-color");
            Integer c = color(sc.isEmpty() ? "#000" : sc);
            cols[i] = withOpacity(c == null ? 0xFF000000 : c, opacity * num(attr(s, "stop-opacity"), 1f));
        }
        if (n == 1) return cols[0];
        Point2D p1 = new Point2D.Double(b.getX() + b.getWidth() * x1, b.getY() + b.getHeight() * y1);
        Point2D p2 = new Point2D.Double(b.getX() + b.getWidth() * x2, b.getY() + b.getHeight() * y2);
        if (p1.distance(p2) < 1e-4) return cols[0];
        return new LinearGradientPaint(p1, p2, fr, cols);
    }

    private static final Pattern VAR = Pattern.compile("var\\(\\s*--([\\w-]+)\\s*(?:,\\s*([^)]+))?\\)");

    private Integer color(String v) {
        Matcher m = VAR.matcher(v);
        if (m.matches()) {
            Integer c = vars.get(m.group(1));
            if (c != null) return c | 0xFF000000;
            return m.group(2) == null ? null : color(m.group(2).trim());
        }
        if (v.startsWith("#")) {
            String h = v.substring(1);
            if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
            if (h.length() == 6) return 0xFF000000 | Integer.parseInt(h, 16);
            if (h.length() == 8) return (int) Long.parseLong(h.substring(6) + h.substring(0, 6), 16);
        }
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "white" -> 0xFFFFFFFF;
            case "black" -> 0xFF000000;
            case "transparent" -> 0;
            default -> null;
        };
    }

    private static final Pattern TF = Pattern.compile("(\\w+)\\s*\\(([^)]*)\\)");

    private static void applyTransform(Graphics2D g, String t) {
        if (t == null || t.isEmpty()) return;
        Matcher m = TF.matcher(t);
        while (m.find()) {
            String[] a = m.group(2).trim().split("[\\s,]+");
            float[] v = new float[a.length];
            for (int i = 0; i < a.length; i++) v[i] = num(a[i], 0);
            switch (m.group(1)) {
                case "translate" -> g.translate(v[0], v.length > 1 ? v[1] : 0);
                case "scale" -> g.scale(v[0], v.length > 1 ? v[1] : v[0]);
                case "rotate" -> {
                    if (v.length >= 3) g.rotate(Math.toRadians(v[0]), v[1], v[2]);
                    else g.rotate(Math.toRadians(v[0]));
                }
                default -> {
                }
            }
        }
    }

    private static final Pattern TOK = Pattern.compile("[MmLlHhVvCcSsQqZz]|[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?");

    /** Разбор атрибута d (без дуг A — в иконках не используются). */
    private static Path2D path(String d) {
        Path2D.Float p = new Path2D.Float();
        Matcher m = TOK.matcher(d);
        java.util.List<String> t = new java.util.ArrayList<>();
        while (m.find()) t.add(m.group());
        char cmd = 'M';
        float cx = 0, cy = 0, sx = 0, sy = 0, lcx = 0, lcy = 0;
        int i = 0;
        while (i < t.size()) {
            String tok = t.get(i);
            if (Character.isLetter(tok.charAt(0))) {
                cmd = tok.charAt(0);
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    p.closePath();
                    cx = sx;
                    cy = sy;
                    continue;
                }
            }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? cx : 0, oy = rel ? cy : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M' -> {
                    cx = ox + Float.parseFloat(t.get(i++));
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.moveTo(cx, cy);
                    sx = cx;
                    sy = cy;
                    cmd = rel ? 'l' : 'L'; // последующие пары — линии
                    lcx = cx;
                    lcy = cy;
                }
                case 'L' -> {
                    cx = ox + Float.parseFloat(t.get(i++));
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.lineTo(cx, cy);
                    lcx = cx;
                    lcy = cy;
                }
                case 'H' -> {
                    cx = ox + Float.parseFloat(t.get(i++));
                    p.lineTo(cx, cy);
                    lcx = cx;
                    lcy = cy;
                }
                case 'V' -> {
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.lineTo(cx, cy);
                    lcx = cx;
                    lcy = cy;
                }
                case 'C' -> {
                    float x1 = ox + Float.parseFloat(t.get(i++)), y1 = oy + Float.parseFloat(t.get(i++));
                    float x2 = ox + Float.parseFloat(t.get(i++)), y2 = oy + Float.parseFloat(t.get(i++));
                    cx = ox + Float.parseFloat(t.get(i++));
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.curveTo(x1, y1, x2, y2, cx, cy);
                    lcx = x2;
                    lcy = y2;
                }
                case 'S' -> {
                    float x1 = 2 * cx - lcx, y1 = 2 * cy - lcy;
                    float x2 = ox + Float.parseFloat(t.get(i++)), y2 = oy + Float.parseFloat(t.get(i++));
                    cx = ox + Float.parseFloat(t.get(i++));
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.curveTo(x1, y1, x2, y2, cx, cy);
                    lcx = x2;
                    lcy = y2;
                }
                case 'Q' -> {
                    float x1 = ox + Float.parseFloat(t.get(i++)), y1 = oy + Float.parseFloat(t.get(i++));
                    cx = ox + Float.parseFloat(t.get(i++));
                    cy = oy + Float.parseFloat(t.get(i++));
                    p.quadTo(x1, y1, cx, cy);
                    lcx = x1;
                    lcy = y1;
                }
                default -> i++;
            }
        }
        return p;
    }
}
