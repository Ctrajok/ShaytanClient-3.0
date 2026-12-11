package ctr.Shaytan.modules.misc;

import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.screens.unhook.UnHookScreen;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@FunctionAnnotation(name = "UnHook",keywords = {"SelfDestruct"}, desc = "Отключение чита для прохождения проверки", type = Type.Misc)
public class UnHook extends Function {
    public static BindSetting unHookKey = new BindSetting("Кнопка возврата", GLFW.GLFW_KEY_INSERT);
    public static final List<Function> functionsToBack = new CopyOnWriteArrayList<>();
    private static boolean unhookInProgress = false;
    public UnHook() {
        addSettings(unHookKey);
    }


    @Override
    public void onEvent(Event event) {
    }

    @Override
    protected void onEnable() {
        mc.setScreen(new UnHookScreen());
        super.onEnable();
    }

    public void onUnhook() {
        if (unhookInProgress) return;
        unhookInProgress = true;

        ClientManager.legitMode = true;

        if (Manager.NOTIFICATION_MANAGER != null) {
            Manager.NOTIFICATION_MANAGER.clear();
        }

        clearChat();

        functionsToBack.clear();
        for (int i = 0; i < Manager.FUNCTION_MANAGER.getFunctions().size(); i++) {
            Function function = Manager.FUNCTION_MANAGER.getFunctions().get(i);
            if (function.state && function != this) {
                functionsToBack.add(function);
                function.setState(false);
            }
        }
        File folder = new File("C:\\ExosWare");

        if (folder.exists()) {
            try {
                Path folderPathObj = folder.toPath();
                DosFileAttributeView attributes = Files.getFileAttributeView(folderPathObj, DosFileAttributeView.class);
                attributes.setHidden(true);
            } catch (IOException e) {
            }

        }
        setState(false);
        unhookInProgress = false;
    }

    private void clearChat() {
        if (mc == null || mc.inGameHud == null) return;
        Object chatHud = mc.inGameHud.getChatHud();
        if (chatHud == null) return;

        try {
            chatHud.getClass().getMethod("clear", boolean.class).invoke(chatHud, true);
            return;
        } catch (Throwable ignored) {
        }
        try {
            chatHud.getClass().getMethod("clear", boolean.class, boolean.class).invoke(chatHud, true, true);
            return;
        } catch (Throwable ignored) {
        }
        try {
            chatHud.getClass().getMethod("clearMessages", boolean.class).invoke(chatHud, true);
        } catch (Throwable ignored) {
        }
    }
}
