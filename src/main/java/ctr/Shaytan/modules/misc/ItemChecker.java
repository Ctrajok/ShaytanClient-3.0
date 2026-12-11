package ctr.Shaytan.modules.misc;

import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PotionItem;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector4f;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.themeManager.StyleManager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.math.MathUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.ColorRGBA;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static ctr.Shaytan.util.color.ColorUtil.hud_color;
import static ctr.Shaytan.util.render.RenderUtil.drawRoundedRect;
import static ctr.Shaytan.util.render.RenderUtil.rectRGB;

@FunctionAnnotation(name = "ItemChecker", desc = "Отслеживает ресы и действия целей (перки/геплы/зелья) с HUD", type = Type.Player)
public class ItemChecker extends Function {

    private final SliderSetting radius = new SliderSetting("Радиус", 30f, 5f, 80f, 1f);
    private final BooleanSetting showInvisible = new BooleanSetting("Показывать инвиз", true);
    private final BooleanSetting showPearls = new BooleanSetting("Перки", true);
    private final BooleanSetting showFireworks = new BooleanSetting("Фейерверки", true);
    private final BooleanSetting showPotions = new BooleanSetting("Зелья", true);
    private final BooleanSetting showGapples = new BooleanSetting("Геплы", true);
    private final BooleanSetting showEnchGapples = new BooleanSetting("Чарки", true);
    private final BooleanSetting showCrystals = new BooleanSetting("Кристаллы", true);
    private final BooleanSetting showSplashPotions = new BooleanSetting("Сплэш-зелья", true);

    public final Dragging hudDrag = ShaytanClient.getInstance().createDrag(this, "ItemCheckerHUD", 10, 300);

    private static class PlayerInfo {
        String name;
        UUID uuid;
        int pearlsThrown;
        int fireworksUsed;
        int gapplesEaten;
        int enchGapplesEaten;
        final LinkedHashMap<String, Integer> potionsUsed = new LinkedHashMap<>();
        final Set<Item> seenItems = new HashSet<>();
        long lastSeen;
        boolean wasUsing;
        Item lastUsingItem;
        int lastGapplesCount = -1;
        int lastEnchGapplesCount = -1;
        int lastPearlCount = -1;
        int lastFireworkCount = -1;
        int lastCrystalsCount = -1;
        int lastSplashPotionsCount = -1;

        long lastPearlThrowTime;
        long lastFireworkUseTime;

        // сверка бросков с падением стака в руке (без двойного вычитания)
        int pearlUnclaimedDrop, pearlPreClaimed;
        long pearlDropTime;
        int fireworkUnclaimedDrop, fireworkPreClaimed;
        long fireworkDropTime;
        Item lastUsedItem;
        long lastUseTime;

        int currentGapples;
        int currentEnchGapples;
        int currentPearls;
        int currentFireworks;
        int currentCrystals;
        int currentSplashPotions;
    }

    private final Map<UUID, PlayerInfo> tracked = new HashMap<>();
    private final Set<Integer> seenPearlEntities = new HashSet<>();
    private final Set<Integer> seenFireworkEntities = new HashSet<>();

    private int lastPlayerEntityId = -1;
    private double lastSelfX, lastSelfY, lastSelfZ;
    private boolean hadSelfPos = false;

    private void drawGlassPanel(MatrixStack matrices, float x, float y, float w, float h, Vector4f rounding, int alpha255) {
        float a = MathHelper.clamp(alpha255 / 255f, 0f, 1f);

        int baseFill = ColorUtil.applyAlpha(0xFF0F0F14, 0.62f * a);
        RenderUtil.drawRoundedRect(matrices, x, y, w, h, rounding, baseFill);
        RenderUtil.drawLiquidRect(matrices, x, y, w, h, rounding, 1.0f, 2.15f, 0.22f * a, 0.06f * a, false, 0.58f, 0.00f,
                new ColorRGBA(255, 255, 255, (int) (255 * a)));
        RenderUtil.drawRoundedBorder(matrices, x, y, w, h, rounding, 0.25f, ColorUtil.applyAlpha(Color.WHITE.getRGB(), 0.22f * a));

        int t1 = ColorUtil.applyAlpha(ColorUtil.getColorStyle(30), 0.08f * a);
        int t2 = ColorUtil.applyAlpha(ColorUtil.getColorStyle(120), 0.08f * a);
        RenderUtil.rectRGB(matrices, x, y, w, h, rounding, t1, t2, t2, t1);
    }

    public static class ItemEvent {
        public final String player;
        public final String text;
        public final long time;

        public ItemEvent(String player, String text, long time) {
            this.player = player;
            this.text = text;
            this.time = time;
        }
    }

    public static final List<ItemEvent> EVENT_LOG = Collections.synchronizedList(new ArrayList<>());

    private boolean isNpcName(String name) {
        if (name == null) return false;
        name = name.trim();
        if (name.length() != 3) return false;
        for (int i = 0; i < name.length(); i++) {
            if (!Character.isDigit(name.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public ItemChecker() {
        addSettings(radius, showInvisible, showPearls, showFireworks, showPotions, showGapples, showEnchGapples,
                showCrystals, showSplashPotions);
    }

    public static void logEvent(String playerName, String text) {
        EVENT_LOG.add(new ItemEvent(playerName, text, System.currentTimeMillis()));
        if (EVENT_LOG.size() > 64) {
            EVENT_LOG.remove(0);
        }
    }

    @Override
    public void onEvent(Event event) {
        if (mc == null || mc.player == null || mc.world == null) return;

        if (event instanceof EventUpdate) {
            onUpdate();
        }
        if (event instanceof EventRender2D render2D) {
            hudDrag.begin(render2D.getDrawContext().getMatrices());
            try {
                onRender(render2D);
            } finally {
                hudDrag.end(render2D.getDrawContext().getMatrices());
            }
        }
    }

    private void onUpdate() {
        checkSelfState();

        double rad = radius.get().doubleValue();
        tracked.values().forEach(info -> info.lastSeen = System.currentTimeMillis());

        // Сначала обрабатываем игроков (руки, зелья, геплы/чарки/перки)
        for (Entity e : Manager.SYNC_MANAGER.getEntities()) {
            if (e instanceof PlayerEntity player && player != mc.player) {
                String name = player.getName().getString();
                if (isNpcName(name)) continue;
                if (player.isDead() || !player.isAlive()) continue;
                if (!showInvisible.get() && player.hasStatusEffect(StatusEffects.INVISIBILITY)) continue;

                double dist = mc.player.distanceTo(player);
                if (dist > rad) continue;

                PlayerInfo info = tracked.computeIfAbsent(player.getUuid(), id -> {
                    PlayerInfo pi = new PlayerInfo();
                    pi.uuid = id;
                    pi.name = player.getName().getString();
                    return pi;
                });
                info.name = player.getName().getString();
                info.lastSeen = System.currentTimeMillis();

                trackHeldItems(player, info);
                trackUsages(player, info);
            }
        }

        // Отдельным проходом обрабатываем перки/фейерверки (факт кидка/запуска)
        Set<Integer> alivePearls = new HashSet<>(), aliveRockets = new HashSet<>();
        for (Entity e : Manager.SYNC_MANAGER.getEntities()) {
            if (e instanceof EnderPearlEntity pearl) {
                alivePearls.add(pearl.getId());
                handlePearl(pearl);
            } else if (e instanceof FireworkRocketEntity rocket) {
                aliveRockets.add(rocket.getId());
                handleFirework(rocket);
            }
        }
        // id сущностей переиспользуются сервером — забываем улетевшие, иначе новые броски с тем же id терялись
        seenPearlEntities.retainAll(alivePearls);
        seenFireworkEntities.retainAll(aliveRockets);
    }

    private void trackHeldItems(PlayerEntity player, PlayerInfo info) {
        ItemStack main = player.getMainHandStack();
        ItemStack off = player.getOffHandStack();

        markSeen(main, info);
        markSeen(off, info);

        int gapples = handCount(main, off, Items.GOLDEN_APPLE);
        int enchGapples = handCount(main, off, Items.ENCHANTED_GOLDEN_APPLE);
        int pearls = handCount(main, off, Items.ENDER_PEARL);
        int fireworks = handCount(main, off, Items.FIREWORK_ROCKET);
        int crystals = handCount(main, off, Items.END_CRYSTAL);
        int splashPotions = handCount(main, off, Items.SPLASH_POTION);

        info.currentGapples = gapples;
        info.currentEnchGapples = enchGapples;
        info.currentPearls = pearls;
        info.currentFireworks = fireworks;
        info.currentCrystals = crystals;
        info.currentSplashPotions = splashPotions;

        // Запоминаем последнее ненулевое количество кристаллов/сплэшей,
        // чтобы при смене слота не сбрасывать счётчик до 0.
        if (crystals > 0) info.lastCrystalsCount = crystals;
        if (splashPotions > 0) info.lastSplashPotionsCount = splashPotions;

        updateGappleCounts(info, gapples, enchGapples);
        updatePearlCount(info, pearls);
        updateFireworkCount(info, fireworks);
    }

    /** Сколько предмета в обеих руках (сервер присылает только их). */
    private static int handCount(ItemStack main, ItemStack off, Item item) {
        int n = 0;
        if (main.isOf(item)) n += main.getCount();
        if (off.isOf(item)) n += off.getCount();
        return n;
    }

    private void markSeen(ItemStack stack, PlayerInfo info) {
        if (stack.isEmpty()) return;
        Item item = stack.getItem();
        if (!showPearls.get() && item == Items.ENDER_PEARL) return;
        if (!showFireworks.get() && item == Items.FIREWORK_ROCKET) return;
        if (!showPotions.get() && item instanceof PotionItem) return;
        if (!showGapples.get() && item == Items.GOLDEN_APPLE) return;
        if (!showEnchGapples.get() && item == Items.ENCHANTED_GOLDEN_APPLE) return;

        info.seenItems.add(item);
    }

    private void trackUsages(PlayerEntity player, PlayerInfo info) {
        boolean using = player.isUsingItem();
        ItemStack activeStack = using ? player.getActiveItem() : ItemStack.EMPTY;
        Item activeItem = activeStack.isEmpty() ? null : activeStack.getItem();
        long now = System.currentTimeMillis();

        if (using && activeItem != null) {
            info.lastUsedItem = activeItem;
            info.lastUseTime = now;
            boolean isNewUse = !info.wasUsing || info.lastUsingItem != activeItem;
            if (isNewUse) {
                if (activeItem instanceof PotionItem) {
                    String potionName = resolvePotionName(activeStack);
                    info.potionsUsed.merge(potionName, 1, Integer::sum);

                    if (activeItem == Items.SPLASH_POTION) {
                        logEvent(info.name, "кинул сплэш " + potionName);
                    } else {
                        logEvent(info.name, "запил " + potionName);
                    }
                }
            }
        }

        info.wasUsing = using;
        info.lastUsingItem = activeItem;
    }

    /** Ел ли игрок этот предмет только что (сервер шлёт флаг "использует предмет" всем вокруг). */
    private static boolean recentlyUsed(PlayerInfo info, Item item, long now) {
        return info.lastUsedItem == item && now - info.lastUseTime < 2500L;
    }

    private void updateGappleCounts(PlayerInfo info, int gapples, int enchGapples) {
        long now = System.currentTimeMillis();
        // Остаток обновляем всегда, когда стак виден в руке. Съеденным считаем только падение стака,
        // если перед этим игрок реально ел этот предмет — иначе это выброс/перекладка, а не гепл.
        if (gapples > 0) {
            if (info.lastGapplesCount > gapples && recentlyUsed(info, Items.GOLDEN_APPLE, now)) {
                int used = info.lastGapplesCount - gapples;
                info.gapplesEaten += used;
                logEvent(info.name, (used == 1 ? "заел гепл" : "заел геплы x" + used) + " (осталось " + gapples + ")");
            }
            info.lastGapplesCount = gapples;
        } else if (info.lastGapplesCount == 1 && recentlyUsed(info, Items.GOLDEN_APPLE, now) && info.lastUsingItem == null) {
            // доел последний гепл — стак исчез из руки
            info.gapplesEaten++;
            info.lastGapplesCount = 0;
            logEvent(info.name, "заел последний гепл");
        }

        if (enchGapples > 0) {
            if (info.lastEnchGapplesCount > enchGapples && recentlyUsed(info, Items.ENCHANTED_GOLDEN_APPLE, now)) {
                int used = info.lastEnchGapplesCount - enchGapples;
                info.enchGapplesEaten += used;
                logEvent(info.name, (used == 1 ? "заел чарку" : "заел чарки x" + used) + " (осталось " + enchGapples + ")");
            }
            info.lastEnchGapplesCount = enchGapples;
        } else if (info.lastEnchGapplesCount == 1 && recentlyUsed(info, Items.ENCHANTED_GOLDEN_APPLE, now) && info.lastUsingItem == null) {
            info.enchGapplesEaten++;
            info.lastEnchGapplesCount = 0;
            logEvent(info.name, "заел последнюю чарку");
        }
    }

    /**
     * Остаток перок по руке — главный источник правды. Если стак в руке уменьшился, запоминаем
     * "непривязанное" падение: когда прилетит сущность перки, она спишется с него, а не второй раз со стака.
     */
    private void updatePearlCount(PlayerInfo info, int pearls) {
        if (!showPearls.get() || pearls <= 0) return;
        long now = System.currentTimeMillis();
        if (info.lastPearlCount < 0) {
            info.lastPearlCount = pearls;
        } else if (pearls < info.lastPearlCount) {
            int drop = info.lastPearlCount - pearls;
            // сущность перки уже пришла и списала одну — второй раз не считаем
            int claimed = Math.min(drop, info.pearlPreClaimed);
            info.pearlPreClaimed -= claimed;
            info.pearlUnclaimedDrop += drop - claimed;
            info.pearlDropTime = now;
            info.lastPearlCount = pearls;
        } else if (pearls > info.lastPearlCount) {
            info.lastPearlCount = pearls; // подобрал / доложил
            info.pearlUnclaimedDrop = 0;
            info.pearlPreClaimed = 0;
        }
        if (now - info.lastPearlThrowTime > 1500L) info.pearlPreClaimed = 0;
        if (now - info.pearlDropTime > 1500L) info.pearlUnclaimedDrop = 0;
    }

    private void updateFireworkCount(PlayerInfo info, int fireworks) {
        if (!showFireworks.get() || fireworks <= 0) return;
        long now = System.currentTimeMillis();
        if (info.lastFireworkCount < 0) {
            info.lastFireworkCount = fireworks;
        } else if (fireworks < info.lastFireworkCount) {
            int drop = info.lastFireworkCount - fireworks;
            int claimed = Math.min(drop, info.fireworkPreClaimed);
            info.fireworkPreClaimed -= claimed;
            info.fireworkUnclaimedDrop += drop - claimed;
            info.fireworkDropTime = now;
            info.lastFireworkCount = fireworks;
        } else if (fireworks > info.lastFireworkCount) {
            info.lastFireworkCount = fireworks;
            info.fireworkUnclaimedDrop = 0;
            info.fireworkPreClaimed = 0;
        }
        if (now - info.lastFireworkUseTime > 1500L) info.fireworkPreClaimed = 0;
        if (now - info.fireworkDropTime > 1500L) info.fireworkUnclaimedDrop = 0;
    }

    private String resolvePotionName(ItemStack stack) {
        // В актуальной версии клиента PotionUtil недоступен,
        // поэтому используем отображаемое имя стака ("Зелье скорости" и т.п.).
        return stack.getName().getString();
    }

    private PlayerInfo infoFor(PlayerEntity player) {
        PlayerInfo info = tracked.computeIfAbsent(player.getUuid(), uid -> {
            PlayerInfo pi = new PlayerInfo();
            pi.uuid = uid;
            pi.name = player.getName().getString();
            return pi;
        });
        info.name = player.getName().getString();
        info.lastSeen = System.currentTimeMillis();
        return info;
    }

    private void handlePearl(EnderPearlEntity pearl) {
        int id = pearl.getId();
        if (!seenPearlEntities.add(id)) return;
        // перка, которую мы увидели уже летящей издалека (не на старте броска) — не наш бросок рядом
        if (pearl.age > 10) return;

        Entity owner = pearl.getOwner();
        if (!(owner instanceof PlayerEntity player)) return;
        if (player == mc.player) return;
        if (isNpcName(player.getName().getString())) return;
        if (mc.player.distanceTo(player) > radius.get().doubleValue()) return;

        PlayerInfo info = infoFor(player);
        long now = System.currentTimeMillis();
        info.pearlsThrown++;
        info.seenItems.add(Items.ENDER_PEARL);
        info.lastPearlThrowTime = now;

        if (info.pearlUnclaimedDrop > 0 && now - info.pearlDropTime < 1500L) {
            // стак в руке уже уменьшился раньше, чем пришла сущность — остаток уже верный
            info.pearlUnclaimedDrop--;
        } else if (info.lastPearlCount > 0) {
            info.lastPearlCount--;
            info.pearlPreClaimed++;
        }
        if (info.lastPearlCount >= 0) {
            logEvent(info.name, "откинул перку (осталось " + info.lastPearlCount + ")");
        } else {
            logEvent(info.name, "откинул перку");
        }
    }

    private void handleFirework(FireworkRocketEntity rocket) {
        int id = rocket.getId();
        if (!seenFireworkEntities.add(id)) return;
        if (rocket.age > 10) return;

        Entity owner = rocket.getOwner();
        if (!(owner instanceof PlayerEntity player)) return;
        if (player == mc.player) return;
        if (isNpcName(player.getName().getString())) return;
        if (mc.player.distanceTo(player) > radius.get().doubleValue()) return;

        PlayerInfo info = infoFor(player);
        long now = System.currentTimeMillis();
        info.fireworksUsed++;
        info.seenItems.add(Items.FIREWORK_ROCKET);
        info.lastFireworkUseTime = now;

        if (info.fireworkUnclaimedDrop > 0 && now - info.fireworkDropTime < 1500L) {
            info.fireworkUnclaimedDrop--;
        } else if (info.lastFireworkCount > 0) {
            info.lastFireworkCount--;
            info.fireworkPreClaimed++;
        }
        if (info.lastFireworkCount >= 0) {
            logEvent(info.name, "запустил фейерверк (осталось " + info.lastFireworkCount + ")");
        } else {
            logEvent(info.name, "запустил фейерверк");
        }
    }

    private void clearHistory() {
        tracked.clear();
        seenPearlEntities.clear();
        seenFireworkEntities.clear();
        EVENT_LOG.clear();
    }

    private void checkSelfState() {
        if (mc == null || mc.player == null || mc.world == null) return;

        int id = mc.player.getId();
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();

        boolean respawned = lastPlayerEntityId != -1 && id != lastPlayerEntityId;

        boolean teleported = false;
        if (hadSelfPos && !respawned) {
            double dx = x - lastSelfX;
            double dy = y - lastSelfY;
            double dz = z - lastSelfZ;
            double distSq = dx * dx + dy * dy + dz * dz;
            // Считаем телепортом резкий прыжок позиции > 256 блоков
            if (distSq > 256 * 256) {
                teleported = true;
            }
        }

        if (respawned || teleported) {
            // При смене мира/респавне очищаем только мир-зависимые кэши и лог,
            // но не сбрасываем счётчики по игрокам, чтобы ItemChecker не "обнулялся" посреди пвп
            seenPearlEntities.clear();
            seenFireworkEntities.clear();
            EVENT_LOG.clear();
        }

        lastPlayerEntityId = id;
        lastSelfX = x;
        lastSelfY = y;
        lastSelfZ = z;
        hadSelfPos = true;
    }

    private void onRender(EventRender2D render2D) {
        // Единый HUD лога: "ник: откинул/заел/запил (осталось N)" + нижняя панель предметов по фокусу
        List<ItemEvent> events = new ArrayList<>(EVENT_LOG);

        long now = System.currentTimeMillis();
        boolean chatOpen = mc.currentScreen instanceof ChatScreen;
        boolean hasRecentEvents = false;
        for (ItemEvent ev : events) {
            if (now - ev.time <= 30000L) {
                hasRecentEvents = true;
                break;
            }
        }

        if (!chatOpen && !hasRecentEvents) {
            hudDrag.setWidth(0);
            hudDrag.setHeight(0);
            return;
        }
        float x = hudDrag.getX();
        float y = hudDrag.getY();

        // общий стиль HUD: то же стекло, шрифты, радиусы и палитра, что у остальных панелей
        var fontTitle = FontUtils.sf_bold[15];
        var fontLine = FontUtils.sf_medium[13];
        var smallFont = FontUtils.sf_medium[11];
        int TEXT = ctr.Shaytan.util.render.HudStyle.TEXT, MUTED = ctr.Shaytan.util.render.HudStyle.MUTED;

        String header = "ItemChecker";
        float pad = 9f, headerH = 21f, lineH = 12f;
        int maxLines = 6;
        int from = Math.max(0, events.size() - maxLines);
        List<ItemEvent> shown = new ArrayList<>(events.subList(from, events.size()));
        float maxWidth = fontTitle.getWidth(header) + 20;
        for (ItemEvent ev : shown) maxWidth = Math.max(maxWidth, fontLine.getWidth(ev.player + "  " + ev.text));

        PlayerInfo focus = getFocusPlayer();
        if (focus == null) {
            focus = new PlayerInfo();
            focus.name = "—";
        }
        int pearlsCount = focus.currentPearls > 0 ? focus.currentPearls : Math.max(0, focus.lastPearlCount);
        int gapplesCount = focus.currentGapples > 0 ? focus.currentGapples : Math.max(0, focus.lastGapplesCount);
        int enchGapplesCount = focus.currentEnchGapples > 0 ? focus.currentEnchGapples : Math.max(0, focus.lastEnchGapplesCount);
        int fireworksCount = focus.currentFireworks > 0 ? focus.currentFireworks : Math.max(0, focus.lastFireworkCount);
        int crystalsCount = focus.currentCrystals > 0 ? focus.currentCrystals : Math.max(0, focus.lastCrystalsCount);
        int splashCount = focus.currentSplashPotions > 0 ? focus.currentSplashPotions : Math.max(0, focus.lastSplashPotionsCount);
        int potionsCount = 0;
        for (Integer v : focus.potionsUsed.values()) potionsCount += v;
        List<ItemIcon> icons = new ArrayList<>();
        if (showPearls.get()) icons.add(new ItemIcon("images/iventcheck/pearl.png", pearlsCount));
        if (showGapples.get()) icons.add(new ItemIcon("images/iventcheck/goldenapple.png", gapplesCount));
        if (showEnchGapples.get()) icons.add(new ItemIcon("images/iventcheck/enchantgold.png", enchGapplesCount));
        if (showFireworks.get()) icons.add(new ItemIcon("images/iventcheck/firework.png", fireworksCount));
        if (showPotions.get()) icons.add(new ItemIcon("images/iventcheck/waterbottle.png", potionsCount));
        if (showCrystals.get()) icons.add(new ItemIcon("images/iventcheck/crystall.png", crystalsCount));
        if (showSplashPotions.get()) icons.add(new ItemIcon("images/iventcheck/splash_potion.png", splashCount));

        float iconCell = 22f;
        float width = Math.max(150f, Math.max(maxWidth, icons.size() * iconCell) + pad * 2);
        float height = headerH + 4 + shown.size() * lineH + (shown.isEmpty() ? 0 : 4) + lineH + 4 + 24 + 4;

        var matrices = render2D.getDrawContext().getMatrices();
        ctr.Shaytan.util.render.HudStyle.panel(matrices, x, y, width, height, 1f);
        fontTitle.drawLeftAligned(matrices, header, x + pad, y + 6f, TEXT);
        ctr.Shaytan.util.render.HudIcons.draw(matrices, "checker", x + width - pad - 9, y + 6f, 9, 1f);
        ctr.Shaytan.util.render.HudStyle.divider(matrices, x + pad, y + headerH - 0.5f, width - pad * 2);

        float yy = y + headerH + 4;
        for (ItemEvent ev : shown) {
            fontLine.drawLeftAligned(matrices, ev.player, x + pad, yy, TEXT);
            fontLine.drawLeftAligned(matrices, ev.text, x + pad + fontLine.getWidth(ev.player + "  "), yy, MUTED);
            yy += lineH;
        }
        if (!shown.isEmpty()) yy += 4;
        String focusName = focus.name != null ? focus.name : "—";
        fontLine.drawLeftAligned(matrices, "Фокус", x + pad, yy, MUTED);
        fontLine.drawLeftAligned(matrices, focusName, x + pad + fontLine.getWidth("Фокус  "), yy, TEXT);
        yy += lineH + 4;

        float ix = x + pad;
        for (ItemIcon icon : icons) {
            RenderUtil.drawRoundedRect(matrices, ix, yy, iconCell - 4, 24, 5, ColorUtil.applyAlpha(0xFFFFFFFF, 0.05f));
            RenderUtil.drawTexture(matrices, icon.texture, ix + (iconCell - 4 - 11) / 2f, yy + 2, 11, 11, 0, -1);
            String text = String.valueOf(icon.count);
            smallFont.drawLeftAligned(matrices, text, ix + (iconCell - 4 - smallFont.getWidth(text)) / 2f, yy + 15, icon.count > 0 ? TEXT : MUTED);
            ix += iconCell;
        }

        hudDrag.setWidth(width);
        hudDrag.setHeight(height);
    }

    /**
     * Определяет игрока для панели предметов:
     * 1) Если Lock включен и есть живая цель-игрок — берём её.
     * 2) Иначе берём ближайшего отслеживаемого игрока в радиусе.
     */
    private PlayerInfo getFocusPlayer() {
        if (mc == null || mc.player == null || mc.world == null) return null;

        // Иначе — ближайший отслеживаемый игрок в радиусе
        double rad = radius.get().doubleValue();
        double bestDistSq = rad * rad;
        PlayerInfo best = null;

        for (Entity e : Manager.SYNC_MANAGER.getEntities()) {
            if (e instanceof PlayerEntity player && player != mc.player) {
                String name = player.getName().getString();
                if (isNpcName(name)) continue;
                if (player.isDead() || !player.isAlive()) continue;

                PlayerInfo info = tracked.get(player.getUuid());
                if (info == null) continue;

                double distSq = mc.player.squaredDistanceTo(player);
                if (distSq <= bestDistSq) {
                    bestDistSq = distSq;
                    best = info;
                }
            }
        }

        return best;
    }

    private static class ItemIcon {
        final String texture;
        final int count;

        ItemIcon(String texture, int count) {
            this.texture = texture;
            this.count = count;
        }
    }
}
