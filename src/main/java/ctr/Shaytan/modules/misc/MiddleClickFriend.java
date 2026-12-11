package ctr.Shaytan.modules.misc;

import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.input.EventMouse;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import net.minecraft.entity.player.PlayerEntity;
import org.lwjgl.glfw.GLFW;

/**
 * Друзья по колёсику: навёлся на игрока, нажал колёсико — добавлен в друзья, ещё раз — удалён.
 * Друзей не бьют NeuroAura и AutoClicker, они подсвечиваются в ESP/NameTags.
 * То же командой в чате: .friend add Ник / .friend remove Ник / .friend list / .friend clear
 */
@FunctionAnnotation(name = "MiddleClickFriend", desc = "Колёсико на игроке — добавить/убрать из друзей (.friend add Ник)", type = Type.Misc,
        keywords = {"друг", "друзья", "friend", "friends", "колёсико", "mcf"})
public class MiddleClickFriend extends Function {

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventMouse e) || e.getButton() != GLFW.GLFW_MOUSE_BUTTON_MIDDLE) return;
        if (mc.player == null || mc.currentScreen != null) return;
        if (!(mc.targetedEntity instanceof PlayerEntity p) || p == mc.player) return;
        String name = p.getGameProfile().getName();
        var fm = Manager.FRIEND_MANAGER;
        if (fm.isFriend(name)) {
            fm.removeFriend(name);
            Manager.NOTIFICATION_MANAGER.add(NotificationType.REMOVED, "Друзья", name + " удалён из друзей", 2);
        } else {
            fm.addFriend(name);
            Manager.NOTIFICATION_MANAGER.add(NotificationType.SUCCESS, "Друзья", name + " добавлен в друзья", 2);
        }
        // колёсико уже "занято": ни перку (MiddleClickPearl), ни выбор блока не трогаем
        e.setCancel(true);
    }
}
