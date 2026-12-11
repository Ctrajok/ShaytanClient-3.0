package ctr.Shaytan.util.player;

import java.lang.reflect.Method;

/**
 * Версия протокола сервера, к которому подключён клиент (через ViaFabricPlus).
 * Работает через рефлексию — ViaVersion в compile-classpath нет, а без ViaFabricPlus считаем, что версия родная (1.21.4).
 */
public final class ProtocolUtil {
    /** 1.21.2 — с неё пакет использования предмета несёт yaw/pitch. */
    public static final int V1_21_2 = 768;
    private static final int NATIVE = 769; // 1.21.4

    private static Method getTarget, getVersion;
    private static boolean failed;

    private ProtocolUtil() {
    }

    public static int serverProtocol() {
        if (failed) return NATIVE;
        try {
            if (getTarget == null) {
                Class<?> c = Class.forName("com.viaversion.viafabricplus.protocoltranslator.ProtocolTranslator");
                getTarget = c.getMethod("getTargetVersion");
            }
            Object v = getTarget.invoke(null);
            if (v == null) return NATIVE;
            if (getVersion == null) getVersion = v.getClass().getMethod("getVersion");
            return (int) getVersion.invoke(v);
        } catch (Throwable t) {
            failed = true;
            return NATIVE;
        }
    }

    /** Сервер старше 1.21.2: поворот для использования предмета нужно отдельно отправить пакетом взгляда. */
    public static boolean useItemNeedsLookPacket() {
        int v = serverProtocol();
        return v < V1_21_2;
    }
}
