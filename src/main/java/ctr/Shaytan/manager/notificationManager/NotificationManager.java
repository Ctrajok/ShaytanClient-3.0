package ctr.Shaytan.manager.notificationManager;

import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.math.MathUtil;
import ctr.Shaytan.util.render.RenderUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.util.math.Direction;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Уведомления. Позиция — в HUD → "Позиция уведомлений": углы экрана, центр сверху или своя
 * (перетаскивается в чате за рамку-заглушку). Стопка растёт от края: снизу — вверх, сверху — вниз;
 * уезжают к ближнему краю экрана.
 */
public class NotificationManager implements IMinecraft {

    private final CopyOnWriteArrayList<Notification> notifications = new CopyOnWriteArrayList<>();

    private static final float DRAG_W = 150f, DRAG_H = 26f, MARGIN = 8f;

    public void clear() {
        notifications.clear();
    }

    public void add(NotificationType type, String name, String desc, int time) {
        notifications.add(new Notification(type, name, desc, time));
    }

    public void draw(DrawContext context) {
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        var hud = Manager.FUNCTION_MANAGER == null ? null : Manager.FUNCTION_MANAGER.hud;
        String pos = hud == null ? "Справа снизу" : hud.notifyPos.get();

        // якорь: (ax, ay) — точка начала стопки; align: -1 слева, 0 центр, 1 справа; top — растём вниз
        float ax, ay;
        int align;
        boolean top;
        switch (pos) {
            case "Справа сверху" -> { ax = sw - MARGIN; ay = MARGIN + 22; align = 1; top = true; }
            case "Слева снизу" -> { ax = MARGIN; ay = sh - 30; align = -1; top = false; }
            case "Слева сверху" -> { ax = MARGIN; ay = MARGIN + 40; align = -1; top = true; }
            case "По центру сверху" -> { ax = sw / 2f; ay = MARGIN + 24; align = 0; top = true; }
            case "Своя (перетащить)" -> {
                var d = hud.notifyDrag;
                d.setWidth(DRAG_W);
                d.setHeight(DRAG_H);
                float dx = d.getX(), dy = d.getY();
                float cx = dx + DRAG_W / 2f;
                align = cx < sw * 0.4f ? -1 : cx > sw * 0.6f ? 1 : 0;
                ax = align < 0 ? dx : align > 0 ? dx + DRAG_W : cx;
                top = dy + DRAG_H / 2f < sh / 2f;
                ay = top ? dy : dy + DRAG_H - 22;
                if (mc.currentScreen instanceof ChatScreen) drawPlaceholder(context, dx, dy);
            }
            default -> { ax = sw - MARGIN; ay = sh - 30; align = 1; top = false; }
        }

        int yoffset = 0;
        for (Notification notification : notifications) {
            long timePassed = System.currentTimeMillis() - notification.getTime();
            long totalDuration = notification.times * 1000L;

            if (timePassed > totalDuration - 222) {
                notification.animation.setDirection(Direction.AxisDirection.NEGATIVE);
            }
            notification.alpha = (float) notification.animation.getOutput();
            if (timePassed > totalDuration) {
                notification.animationy.setDirection(Direction.AxisDirection.NEGATIVE);
            }
            if (notification.animationy.finished(Direction.AxisDirection.NEGATIVE)) {
                notifications.remove(notification);
                continue;
            }

            float width = notification.getWidth();
            float baseX = align > 0 ? ax - width : align < 0 ? ax : ax - width / 2f;
            float dirY = top ? 1f : -1f;

            notification.animationy.setEndPoint(yoffset * 1.1f);
            notification.animationy.setDuration(300);

            float step;
            if (notification.animationy.getDirection() == Direction.AxisDirection.NEGATIVE) {
                step = (float) (notification.draw(context) * notification.animationy.getOutput());
            } else {
                step = notification.draw(context) * yoffset * 1.1f;
            }
            float y = ay + dirY * step;

            float x = baseX;
            if (notification.animation.getDirection() == Direction.AxisDirection.NEGATIVE) {
                float out = (float) (1.0 - notification.animation.getOutput());
                // уезжает к своему краю; по центру — уходит вверх
                if (align > 0) x = baseX + width * out;
                else if (align < 0) x = baseX - width * out;
                else y -= 14f * out;
            }

            notification.setX(x);
            // новые — сразу на место, сдвиг остальных — плавно
            boolean jump = top ? y >= notification.getY() : y <= notification.getY();
            if (jump || notification.getY() == 0) notification.setY(y);
            else notification.setY(MathUtil.fast(notification.getY(), y, 10));

            yoffset++;
        }
    }

    /** Рамка в чате, за которую уведомления перетаскиваются. */
    private void drawPlaceholder(DrawContext context, float x, float y) {
        var m = context.getMatrices();
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        RenderUtil.drawRoundedRect(m, x, y, DRAG_W, DRAG_H, 8f, ColorUtil.applyAlpha(0xFF0B0B12, 0.45f));
        RenderUtil.drawRoundedBorder(m, x, y, DRAG_W, DRAG_H, 8f, 0.6f, ColorUtil.applyAlpha(c1, 0.8f));
        var f = FontUtils.sf_medium[12];
        if (f != null) {
            String t = "Уведомления";
            ctr.Shaytan.util.render.HudIcons.draw(m, "bell", x + 9, y + DRAG_H / 2f - 4.5f, 9f, 0.9f, false);
            f.drawLeftAligned(m, t, x + 22, y + DRAG_H / 2f - f.getHeight() / 2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.85f));
        }
    }
}
