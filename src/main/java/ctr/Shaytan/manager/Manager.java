package ctr.Shaytan.manager;

import ctr.Shaytan.manager.accountManager.AccountManager;
import ctr.Shaytan.manager.commandManager.CommandManager;
import ctr.Shaytan.manager.configManager.ConfigManager;
import ctr.Shaytan.manager.dragManager.DragManager;
import ctr.Shaytan.manager.friendManager.FriendManager;
import ctr.Shaytan.manager.macroManager.MacroManager;
import ctr.Shaytan.manager.modulesManager.ChestStealerManager;
import ctr.Shaytan.manager.notificationManager.NotificationManager;
import ctr.Shaytan.manager.proxyManager.ProxyManager;
import ctr.Shaytan.manager.staffManager.StaffManager;
import ctr.Shaytan.manager.themeManager.StyleManager;
import ctr.Shaytan.modules.FunctionManager;
import ctr.Shaytan.protect.UserProfile;
import ctr.Shaytan.manager.fontManager.FontUtils;

public class Manager {
    public static UserProfile USER_PROFILE;
    public static FunctionManager FUNCTION_MANAGER;
    public static StyleManager STYLE_MANAGER;
    public static NotificationManager NOTIFICATION_MANAGER;
    public static FriendManager FRIEND_MANAGER;
    public static ConfigManager CONFIG_MANAGER;
    public static MacroManager MACROS_MANAGER;
    public static StaffManager STAFF_MANAGER;
    public static CommandManager COMMAND_MANAGER;
    public static DragManager DRAG_MANAGER;
    public static SyncManager SYNC_MANAGER;
    public static FontUtils FONT_MANAGER;
    public static AccountManager ACCOUNT_MANAGER;
    public static ChestStealerManager CHESTSTEALER_MANAGER;
    public static ProxyManager PROXY_MANAGER;
}
