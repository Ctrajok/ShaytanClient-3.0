package ctr.Shaytan.events;

import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;

public class Event implements IMinecraft {

    public boolean isCancel;

    public boolean isCancel() {
        return isCancel;
    }

    public void setCancel(boolean cancel) {
        this.isCancel = cancel;
    }

    public static void call(final Event event) {
        if (mc.player == null || mc.world == null || event.isCancel()) {
            return;
        }
        if (!ClientManager.legitMode) {
            for (final Function module : Manager.FUNCTION_MANAGER.getFunctions()) {
                if (module.isState()) {
                    try {
                        module.onEvent(event);
                    } catch (Throwable t) {
                        // ошибка в одном модуле не должна ронять игру: пишем в лог и сообщаем один раз
                        reportError(module, t);
                    }
                }
            }
            Manager.SYNC_MANAGER.onEvent(event);
            if (event instanceof ctr.Shaytan.events.impl.EventUpdate) ctr.Shaytan.modules.render.Xray.globalTick();
        }
    }

    private static final java.util.Map<String, Long> lastReport = new java.util.HashMap<>();

    private static void reportError(Function module, Throwable t) {
        long now = System.currentTimeMillis();
        Long prev = lastReport.get(module.name);
        if (prev != null && now - prev < 10_000L) return;
        lastReport.put(module.name, now);
        System.err.println("[Shaytan] Ошибка в модуле " + module.name + ":");
        t.printStackTrace();
        try {
            Manager.NOTIFICATION_MANAGER.add(ctr.Shaytan.manager.notificationManager.NotificationType.REMOVED, module.name,
                    "Ошибка в модуле, игра не упала: " + t.getClass().getSimpleName(), 4);
        } catch (Throwable ignored) {
        }
    }
}
