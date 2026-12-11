package ctr.Shaytan;

import lombok.Getter;
import net.fabricmc.api.ModInitializer;
import net.minecraft.client.MinecraftClient;
import ctr.Shaytan.manager.*;
import ctr.Shaytan.manager.accountManager.AccountManager;
import ctr.Shaytan.manager.modulesManager.ChestStealerManager;
import ctr.Shaytan.manager.proxyManager.ProxyManager;
import ctr.Shaytan.manager.themeManager.StyleManager;
import ctr.Shaytan.protect.NativeHelper;
import ctr.Shaytan.modules.setting.BindBooleanSetting;
import ctr.Shaytan.modules.setting.Setting;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.input.EventKey;
import ctr.Shaytan.manager.commandManager.CommandManager;
import ctr.Shaytan.manager.configManager.ConfigManager;
import ctr.Shaytan.manager.dragManager.DragManager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.friendManager.FriendManager;
import ctr.Shaytan.manager.macroManager.MacroManager;
import ctr.Shaytan.manager.notificationManager.NotificationManager;
import ctr.Shaytan.manager.staffManager.StaffManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionManager;
import ctr.Shaytan.modules.misc.UnHook;
import ctr.Shaytan.screens.dropdown.ClickGUI;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.player.AudioUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.Objects;

@SuppressWarnings("All")
public final class ShaytanClient implements ModInitializer {
	private static ShaytanClient instance;
	private final File directory;
	private final File directoryAddon;
	public final String name = "ShaytanClient";
	@Getter
	boolean initialized;

	public static ShaytanClient getInstance() {
		return instance;
	}

	public ShaytanClient() {
		instance = this;
		this.directory = new File(Objects.requireNonNull(MinecraftClient.getInstance().runDirectory), "files");
		this.directoryAddon = new File(Objects.requireNonNull(MinecraftClient.getInstance().runDirectory), "files/modules");
	}

	private void setupProtection() {
		NativeHelper.setProfile();
	}

	@Override
	public void onInitialize() {
		setupProtection();
		// косметика на голове — слой модели игрока (регистрируется до создания рендереров)
		ctr.Shaytan.modules.render.cosmetics.CosmeticFeatureRenderer.register();
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				shutDown();
			} catch (Exception ignored) {}
		}));
	}

	public void init() {
		ensureDirectoryExists();
		try {
			// Сохраняем оригинальную сессию лаунчера один раз при старте клиента,
			// чтобы потом можно было вернуться к своему нику через ClientManager.restoreOriginalSession().
			ClientManager.captureOriginalSession();
			
			Manager.SYNC_MANAGER = new SyncManager();
			Manager.FUNCTION_MANAGER = new FunctionManager();
			Manager.STYLE_MANAGER = new StyleManager();
			Manager.STYLE_MANAGER.init();
			Manager.ACCOUNT_MANAGER = new AccountManager();
			Manager.ACCOUNT_MANAGER.init();
			Manager.FONT_MANAGER = new FontUtils();
			Manager.FONT_MANAGER.init();
			Manager.COMMAND_MANAGER = new CommandManager();
			Manager.DRAG_MANAGER = new DragManager();
			Manager.DRAG_MANAGER.init();
			Manager.MACROS_MANAGER = new MacroManager();
			Manager.MACROS_MANAGER.init();
			Manager.FRIEND_MANAGER = new FriendManager();
			Manager.FRIEND_MANAGER.init();
			Manager.STAFF_MANAGER = new StaffManager();
			Manager.STAFF_MANAGER.init();
			Manager.NOTIFICATION_MANAGER = new NotificationManager();
			Manager.CHESTSTEALER_MANAGER = new ChestStealerManager();
			Manager.PROXY_MANAGER = new ProxyManager();
			Manager.PROXY_MANAGER.init();
			Manager.CONFIG_MANAGER = new ConfigManager();
			Manager.CONFIG_MANAGER.init();

			ColorUtil.loadImage(ResourceProvider.color_image);

			ctr.Shaytan.modules.misc.ClientSounds.play(ctr.Shaytan.modules.misc.ClientSounds.JOIN, "join.wav");
			initialized = true;
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public void keyPress(int key) {
		int processedKey = key >= 0 ? key : -(100 + key + 2);
		Event.call(new EventKey(processedKey));
		// меню Xray открывается своей клавишей, даже когда сам Xray выключен
		ctr.Shaytan.modules.render.Xray.onGlobalKey(processedKey);

		if (key == Manager.FUNCTION_MANAGER.unHook.unHookKey.getKey() && ClientManager.legitMode) {
			UnHook.functionsToBack.forEach(function -> function.setState(true));
			File folder = new File("C:\\ExosWare");
			if (folder.exists()) {
				try {
					Path folderPathObj = folder.toPath();
					DosFileAttributeView attributes = Files.getFileAttributeView(folderPathObj, DosFileAttributeView.class);
					attributes.setHidden(false);
				} catch (IOException ignored) {
				}
			}
			UnHook.functionsToBack.clear();
			ClientManager.legitMode = false;
		}

		if (!ClientManager.legitMode) {
			for (Function module : Manager.FUNCTION_MANAGER.getFunctions()) {
				if (module.bind == processedKey) {
					module.toggle();
				}
				for (Setting setting : module.getSettings()) {
					if (setting instanceof BindBooleanSetting bindSetting) {
						bindSetting.onKeyPress(key, true);
					}
				}
			}

			if (key == Manager.FUNCTION_MANAGER.clickGUI.getBindCode()) {
				MinecraftClient.getInstance().setScreen(new ClickGUI());
			}
			if (Manager.MACROS_MANAGER != null) {
				Manager.MACROS_MANAGER.onKeyPressed(key);
			}
		}
	}

	public void shutDown() {
		Manager.DRAG_MANAGER.save();
		Manager.ACCOUNT_MANAGER.saveAccounts();
		Manager.ACCOUNT_MANAGER.saveLastAlt();
		Manager.CONFIG_MANAGER.saveConfiguration("autocfg");
		System.out.println("[-] Client shutdown");
	}
	public static void openURL(String url) {
		try {
			String os = System.getProperty("os.name").toLowerCase();

			if (os.contains("win")) {
				Runtime.getRuntime().exec(new String[]{"cmd", "/c", "start", url});
			} else if (os.contains("mac")) {
				Runtime.getRuntime().exec(new String[]{"open", url});
			} else {
				Runtime.getRuntime().exec(new String[]{"xdg-open", url});
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public Dragging createDrag(Function function, String name, float x, float y) {
		DragManager.draggables.put(name, new Dragging(function, name, x, y));
		return DragManager.draggables.get(name);
	}
	private void ensureDirectoryExists() {
		if (!directory.exists() && !directory.mkdirs()) {
			System.err.println("Failed to create directory: " + directory.getAbsolutePath());
		}
		if (!directoryAddon.exists() && !directoryAddon.mkdirs()) {
			System.err.println("Failed to create directory: " + directoryAddon.getAbsolutePath());
		}
	}
}