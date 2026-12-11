package ctr.Shaytan.manager.macroManager;

import net.minecraft.client.MinecraftClient;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static ctr.Shaytan.manager.IMinecraft.mc;

/**
 * Макросы (бинды): кнопка → сообщение/команда в чат.
 * Редактируются командой .macro и меню KeyBinder. Хранятся в files/macros.ew строками "сообщение:код".
 */
public class MacroManager {
    public List<Macro> macros = new CopyOnWriteArrayList<>();
    private static final File macroFile = new File(MinecraftClient.getInstance().runDirectory, "files" + File.separator + "macros.ew");

    public List<Macro> getMacros() {
        return macros;
    }

    public void init() throws Exception {
        if (!macroFile.exists()) {
            macroFile.getParentFile().mkdirs();
            macroFile.createNewFile();
        } else {
            readMacro();
        }
    }

    public void addMacros(Macro macro) {
        macros.add(macro);
        updateFile();
    }

    public Macro getMacroByKey(int key) {
        for (Macro macro : macros) {
            if (macro.getKey() == key) {
                return macro;
            }
        }
        return null;
    }

    public void deleteMacro(int key) {
        macros.removeIf(macro -> macro.getKey() == key);
        updateFile();
    }

    public void removeMacro(Macro macro) {
        macros.remove(macro);
        updateFile();
    }

    public void onKeyPressed(int key) {
        if (mc.player == null || mc.player.networkHandler == null) return;
        try {
            int processedKey = key >= 0 ? key : -(100 + key + 2);
            for (Macro macro : macros) {
                if (macro.getKey() != processedKey) continue;
                send(macro.getMessage());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** "/команда" уходит командой, всё остальное — обычным сообщением в чат. */
    public static void send(String raw) {
        if (mc.player == null || raw == null) return;
        String msg = raw.trim();
        if (msg.isEmpty()) return;
        if (msg.startsWith("/")) {
            if (msg.length() > 1) mc.player.networkHandler.sendChatCommand(msg.substring(1));
        } else {
            mc.player.networkHandler.sendChatMessage(msg);
        }
    }

    public void updateFile() {
        try {
            StringBuilder builder = new StringBuilder();
            for (Macro macro : macros) {
                // переводы строк в сообщении сломали бы формат файла
                String msg = macro.getMessage().replace('\n', ' ').replace('\r', ' ');
                builder.append(msg).append(":").append(macro.getKey()).append("\n");
            }
            macroFile.getParentFile().mkdirs();
            Files.write(macroFile.toPath(), builder.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void readMacro() {
        macros.clear();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(macroFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String curLine = line.trim();
                // код кнопки — после последнего ':', само сообщение может содержать двоеточия
                int sep = curLine.lastIndexOf(':');
                if (sep <= 0) continue;
                try {
                    int key = Integer.parseInt(curLine.substring(sep + 1).trim());
                    macros.add(new Macro(curLine.substring(0, sep), key));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
