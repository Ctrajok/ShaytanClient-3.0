package ctr.Shaytan;

import net.fabricmc.loader.api.FabricLoader;

import java.security.CodeSource;
import java.util.Locale;

/**
 * Флаги сборки: dev/test vs release.
 *
 * Dev-сборка определяется так:
 * - запущен Fabric в development-окружении (runClient из IDEA и т.п.), или
 * - выставлен системный флаг -Dshaytan.dev=true, или
 * - код запущен из testJar (имя файла jar содержит "-test").
 *
 * Release-сборка определяется как jar с суффиксом "-release".
 */
public final class BuildFlags {

    private BuildFlags() {
    }

    public static boolean isDev() {
        // Основной признак — dev-окружение Fabric
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            return true;
        }

        // Дополнительный флаг: можно запустить jar с параметром -Dshaytan.dev=true
        if (Boolean.getBoolean("shaytan.dev")) {
            return true;
        }

        // Отдельный путь для тестового jar: classifier "test" в имени файла
        try {
            CodeSource codeSource = BuildFlags.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                String path = codeSource.getLocation().getPath();
                if (path != null) {
                    String lower = path.toLowerCase(Locale.ROOT);

                    // Если явно указан release-jar, считаем его прод-сборкой
                    if (lower.contains("-release")) {
                        return false;
                    }

                    // Если указан test-jar, относим его к dev/test-сборкам
                    if (lower.contains("-test")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        return false;
    }
}
