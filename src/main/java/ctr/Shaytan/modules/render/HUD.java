package ctr.Shaytan.modules.render;

import com.google.common.collect.Lists;
import lombok.Getter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.StatusEffectSpriteManager;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffectUtil;
import net.minecraft.entity.player.ItemCooldownManager;
import net.minecraft.item.AirBlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.scoreboard.*;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.GameMode;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;
import org.joml.Vector4i;
import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.manager.themeManager.StyleManager;
import ctr.Shaytan.mixin.iface.ItemCooldownEntryAccessor;
import ctr.Shaytan.mixin.iface.ItemCooldownManagerAccessor;
import ctr.Shaytan.modules.setting.*;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.util.animations.Animation;
import ctr.Shaytan.util.animations.impl.EaseBackIn;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.math.MathUtil;
import ctr.Shaytan.util.player.ServerUtil;
import ctr.Shaytan.util.render.ColorRGBA;
import ctr.Shaytan.util.render.RenderAddon;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.Scissor;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import static ctr.Shaytan.util.color.ColorUtil.hud_color;
import static ctr.Shaytan.util.render.RenderUtil.*;

@SuppressWarnings("All")
@FunctionAnnotation(name = "HUD", desc = "Интерфейс клиента", type = Type.Render)
public class HUD extends Function {
    // Watermark, FPS, ник/пинг/BPS, координаты и TPS — отдельные элементы (каждый двигается сам по себе)
    private static final String EL_WATERMARK = "Watermark Shaytan";
    private static final String EL_FPS = "FPS";
    private static final String EL_INFO = "Nick / Ping / BPS";
    private static final String EL_COORDS = "Coordinates";
    private static final String EL_TPS = "TPS";
    private static final String[] ELEMENTS = {EL_WATERMARK, EL_FPS, EL_INFO, "TargetHUD", "KeyBinds", "StaffList", "PotionHUD", "ItemCoolDownHUD", EL_COORDS, EL_TPS, "ArmorHUD", "Notifications", "ArrayList"};

    public final MultiSetting setting = new MultiSetting("Элементы", Arrays.asList(ELEMENTS), ELEMENTS) {
        @Override
        public void setConfigValue(String value) {
            super.setConfigValue(migrateElements(value));
        }
    };

    /**
     * Старые конфиги: "WaterMark" был одной полоской (лого + ник + fps + ms + bps), "Coordinates / TPS" — парой капсул.
     * Этих имён больше нет, поэтому они однозначно значат старый конфиг — включаем вместо них все части, ничего не теряется.
     */
    static String migrateElements(String value) {
        if (value == null || value.isEmpty()) return value;
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String s : value.split(",")) {
            switch (s) {
                case "WaterMark" -> { out.add(EL_WATERMARK); out.add(EL_FPS); out.add(EL_INFO); }
                case "Coordinates / TPS" -> { out.add(EL_COORDS); out.add(EL_TPS); }
                default -> out.add(s);
            }
        }
        return String.join(",", out);
    }


    private final ModeSetting hudColor = new ModeSetting("Цвет худа","Обычный","Обычный","Зависит от темы");
    private final ModeSetting gradientType = new ModeSetting(() -> hudColor.is("Зависит от темы"),"Тип градиента", "Слева направо", "Слева направо", "Справа налево");

    private final ModeSetting arraylistColor = new ModeSetting("Цвет ArrayList","Тема GUI","Тема GUI","Радужный");
    private final SliderSetting arraylistAlpha = new SliderSetting("Прозрачность ArrayList", 200, 50, 255, 5);
    private final BooleanSetting arraylistTextOnly = new BooleanSetting("ArrayList только текст", false);

    private final ModeSetting hudStyle = new ModeSetting("Стиль", "Стекло", "Стекло", "Обычный");

    private final SliderSetting customAlpha = new SliderSetting("Плотность панелей", 200, 90, 255, 5);
    private final BooleanSetting textShadow = new BooleanSetting("Тень текста", true, "Мягкая тень под надписями — читаемо на светлом фоне");
    private final BooleanSetting visibleCrosshair = new BooleanSetting("Показывать TargetHUD при навидении", false, "показывает таргетхуд при навидении на игрока", () -> setting.get("TargetHUD"));
    private final SliderSetting hoverRange = new SliderSetting("Дальность наведения", 8f, 3f, 30f, 1f, () -> setting.get("TargetHUD") && visibleCrosshair.get());
    private final BooleanSetting blur = new BooleanSetting("Размытие", true, "Матовое стекло под панелями");
    public final ModeSetting iconStyle = new ModeSetting("Стиль иконок", "Линии", "Линии", "Дуотон", "Жирные");
    public final ModeSetting iconColor = new ModeSetting("Цвет иконок", "Белый", "Белый", "Тема");
    public final BooleanSetting iconTile = new BooleanSetting("Подложка иконок", false, "Мягкая плитка цвета темы под иконками панелей");
    public final ModeSetting notifyPos = new ModeSetting("Позиция уведомлений", "Справа снизу",
            "Справа снизу", "Справа сверху", "Слева снизу", "Слева сверху", "По центру сверху", "Своя (перетащить)");
    public final BooleanSetting uniqueBinds = new BooleanSetting("Уникальные бинды", false, "Если включено, не даёт нескольким модулям иметь один и тот же бинд");
    private final SliderSetting roundingSilaSanya = new SliderSetting("Закругление головы", 7f, 0f, 12f, 1f);
    private static final Pattern NAME_PATTERN = Pattern.compile("^\\w{3,16}$");
    private static final Pattern PREFIX_MATCHES = Pattern.compile(".*(mod|мод|adm|адм|help|хелп|curat|курат|own|овн|dev|supp|сапп|yt|ют|сотруд).*", Pattern.CASE_INSENSITIVE);

    private static final Item[] TRACKED_ITEMS = {
            Items.ENDER_PEARL, Items.CHORUS_FRUIT, Items.FIREWORK_ROCKET, Items.SHIELD,
            Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.TOTEM_OF_UNDYING,
            Items.SNOWBALL, Items.DRIED_KELP, Items.ENDER_EYE, Items.NETHERITE_SCRAP,
            Items.EXPERIENCE_BOTTLE, Items.PHANTOM_MEMBRANE
    };

    private static final Map<Item, String> ITEM_NAMES;
    static {
        Map<Item, String> tmp = new HashMap<>(16);
        tmp.put(Items.ENDER_PEARL, "Эндер-жемчюг");
        tmp.put(Items.CHORUS_FRUIT, "Хорус");
        tmp.put(Items.FIREWORK_ROCKET, "Фейрверк");
        tmp.put(Items.SHIELD, "Щит");
        tmp.put(Items.GOLDEN_APPLE, "Золотое яблоко");
        tmp.put(Items.ENCHANTED_GOLDEN_APPLE, "Чарка");
        tmp.put(Items.TOTEM_OF_UNDYING, "Тотем");
        tmp.put(Items.SNOWBALL, "Снежок");
        tmp.put(Items.DRIED_KELP, "Пласт");
        tmp.put(Items.ENDER_EYE, "Дезориентация");
        tmp.put(Items.NETHERITE_SCRAP, "Трапка");
        tmp.put(Items.EXPERIENCE_BOTTLE, "Пузырёк опыта");
        tmp.put(Items.PHANTOM_MEMBRANE, "Аура");
        ITEM_NAMES = Collections.unmodifiableMap(tmp);
    }

    public HUD() {
        // всё оформление — общее (цвета берутся из темы клиента), в настройках только то, что реально нужно
        addSettings(setting, customAlpha, textShadow, blur, iconStyle, iconColor, iconTile, notifyPos, visibleCrosshair, hoverRange, uniqueBinds);
    }

    /**
     * Панель HUD в духе Apple: матовое тёмное стекло, широкая мягкая тень, едва заметный свет сверху
     * и тонкая светлая кромка. Никаких цветных заливок — цвет темы только точечно.
     */
    private void drawHudGlassPanel(MatrixStack matrices, float x, float y, float w, float h, Vector4f rounding, int alpha255) {
        // единое стекло клиента: размытие + линза у края + блик + зеркальная кромка (см. GlassUI)
        ctr.Shaytan.util.render.GlassUI.panel(matrices, x, y, w, h, rounding.x, MathHelper.clamp(alpha255 / 255f, 0f, 1f), 1f);
    }

    // размытие теперь внутри стекла панели — старые отдельные вызовы размытия гасим, чтобы не размывать дважды
    private static void drawBlur(MatrixStack m, float x, float y, float w, float h, float r, float blur, int color) {
    }

    private static void drawBlur(MatrixStack m, float x, float y, float w, float h, Vector4f r, float blur, int color) {
    }

    /** Шапка панели: без полос и заливок — только тонкий разделитель под заголовком, как в виджетах iOS. */
    private void drawHeader(MatrixStack matrices, float x, float y, float w, float headerH) {
        drawRoundedRect(matrices, x + 9f, y + headerH - 0.5f, w - 18f, 0.5f, 0f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.07f));
    }

    /** Капсула под значение (время, бинд): мягкая "таблетка" без рамки. */
    private void drawChip(MatrixStack matrices, float x, float y, float w, float h) {
        drawRoundedRect(matrices, x, y, w, h, h / 2f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.08f));
    }

    public final Dragging watermarkDrag = ShaytanClient.getInstance().createDrag(this, "WaterMark", 10, 10);
    public final Dragging targethudDrag = ShaytanClient.getInstance().createDrag(this, "TargetHUD", 10, 45);
    public final Dragging keybindsDrag = ShaytanClient.getInstance().createDrag(this, "KeyBindsHUD", 10, 95);
    public final Dragging stafflistDrag = ShaytanClient.getInstance().createDrag(this, "StaffListHUD", 10, 128);
    public final Dragging itemcooldownDrag = ShaytanClient.getInstance().createDrag(this, "CoolDownHUD", 10, 165);
    public final Dragging potionhudDrag = ShaytanClient.getInstance().createDrag(this, "PotionHUD", 10, 198);
    public final Dragging coordinateshudDrag = ShaytanClient.getInstance().createDrag(this, "CoordinatesHUD", 10, 198);
    // новые элементы; пока игрок их не двигал, встают рядом с соседом (см. placeNear)
    public final Dragging fpsDrag = ShaytanClient.getInstance().createDrag(this, "FpsHUD", 10, 40);
    public final Dragging infoDrag = ShaytanClient.getInstance().createDrag(this, "InfoHUD", 10, 70);
    public final Dragging tpsDrag = ShaytanClient.getInstance().createDrag(this, "TpsHUD", 10, 220);
    public final Dragging arraylistDrag = ShaytanClient.getInstance().createDrag(this, "ArrayListHUD", 10, 230);
    /** Место уведомлений в режиме "Своя (перетащить)" — двигается в чате, как остальные элементы. */
    public final Dragging notifyDrag = ShaytanClient.getInstance().createDrag(this, "Notifications", 600, 420);
    public final Dragging armorDrag = ShaytanClient.getInstance().createDrag(this, "ArmorHUD", 478, 468);

    Animation tHudAnimation = new EaseBackIn(300, 1, 1.5f);
    private final Vector4f corner = new Vector4f(9, 0, 0, 9);
    private static final Vector4f ROUND_3 = new Vector4f(9, 9, 9, 9);
    private static final Vector4f ROUND_0_3_3_0 = new Vector4f(0, 9, 9, 0);
    private static final Vector4f ROUND_3_0_0_3 = new Vector4f(9, 0, 0, 9);
    private static final Vector4f ROUND_5 = new Vector4f(9, 9, 9, 9);
    private static final Vector4f ROUND_6 = new Vector4f(11, 11, 11, 11);
    private static final Vector4f ROUND_1 = new Vector4f(1, 1, 1, 1);
    private static final Vector4f ROUND_1_2 = new Vector4f(1.2f, 1.2f, 1.2f, 1.2f);
    LivingEntity target = null;
    float health = 0f;
    float health2 = 0f;
    int activeModules = 0;
    private float heightDynamic = 0f;
    private double scale = 0.0D;

    private final Map<Function, Float> arraylistProgress = new HashMap<>();

    private final List<StaffPlayer> staffPlayers = new ArrayList<>(32);
    private final Set<String> addedPlayers = new HashSet<>(64);

    private String serverAddressCache = "";
    private boolean isLocalServerCache = false;

    private int lastScreenWidth = -1;
    private int lastScreenHeight = -1;

    private int arraylistBaseScreenW = -1;
    private int arraylistBaseScreenH = -1;

    private float watermarkBaseX = -1f, watermarkBaseY = -1f;
    private float targethudBaseX = -1f, targethudBaseY = -1f;
    private float keybindsBaseX = -1f, keybindsBaseY = -1f;
    private float stafflistBaseX = -1f, stafflistBaseY = -1f;
    private float itemcooldownBaseX = -1f, itemcooldownBaseY = -1f;
    private float potionhudBaseX = -1f, potionhudBaseY = -1f;
    private float coordinatesBaseX = -1f, coordinatesBaseY = -1f;
    private float arraylistBaseX = -1f, arraylistBaseY = -1f;
    private float armorBaseX = -1f, armorBaseY = -1f;

    private void handleScreenResize() {
        if (mc == null || mc.getWindow() == null) return;

        int currentW = mc.getWindow().getScaledWidth();
        int currentH = mc.getWindow().getScaledHeight();

        if (lastScreenWidth == -1 || lastScreenHeight == -1) {
            lastScreenWidth = currentW;
            lastScreenHeight = currentH;

            arraylistBaseScreenW = currentW;
            arraylistBaseScreenH = currentH;

            if (watermarkDrag != null) {
                watermarkBaseX = watermarkDrag.getX();
                watermarkBaseY = watermarkDrag.getY();
            }
            if (targethudDrag != null) {
                targethudBaseX = targethudDrag.getX();
                targethudBaseY = targethudDrag.getY();
            }
            if (keybindsDrag != null) {
                keybindsBaseX = keybindsDrag.getX();
                keybindsBaseY = keybindsDrag.getY();
            }
            if (stafflistDrag != null) {
                stafflistBaseX = stafflistDrag.getX();
                stafflistBaseY = stafflistDrag.getY();
            }
            if (itemcooldownDrag != null) {
                itemcooldownBaseX = itemcooldownDrag.getX();
                itemcooldownBaseY = itemcooldownDrag.getY();
            }
            if (potionhudDrag != null) {
                potionhudBaseX = potionhudDrag.getX();
                potionhudBaseY = potionhudDrag.getY();
            }
            if (coordinateshudDrag != null) {
                coordinatesBaseX = coordinateshudDrag.getX();
                coordinatesBaseY = coordinateshudDrag.getY();
            }
            if (arraylistDrag != null) {
                arraylistBaseX = arraylistDrag.getX();
                arraylistBaseY = arraylistDrag.getY();
            }
            if (armorDrag != null) {
                armorBaseX = armorDrag.getX();
                armorBaseY = armorDrag.getY();
            }
            return;
        }

        if (currentW == lastScreenWidth && currentH == lastScreenHeight) {
            return;
        }

        int prevW = lastScreenWidth;
        int prevH = lastScreenHeight;

        if (arraylistBaseScreenW == -1 || arraylistBaseScreenH == -1) {
            arraylistBaseScreenW = prevW;
            arraylistBaseScreenH = prevH;

            if (watermarkDrag != null) {
                watermarkBaseX = watermarkDrag.getX();
                watermarkBaseY = watermarkDrag.getY();
            }
            if (targethudDrag != null) {
                targethudBaseX = targethudDrag.getX();
                targethudBaseY = targethudDrag.getY();
            }
            if (keybindsDrag != null) {
                keybindsBaseX = keybindsDrag.getX();
                keybindsBaseY = keybindsDrag.getY();
            }
            if (stafflistDrag != null) {
                stafflistBaseX = stafflistDrag.getX();
                stafflistBaseY = stafflistDrag.getY();
            }
            if (itemcooldownDrag != null) {
                itemcooldownBaseX = itemcooldownDrag.getX();
                itemcooldownBaseY = itemcooldownDrag.getY();
            }
            if (potionhudDrag != null) {
                potionhudBaseX = potionhudDrag.getX();
                potionhudBaseY = potionhudDrag.getY();
            }
            if (coordinateshudDrag != null) {
                coordinatesBaseX = coordinateshudDrag.getX();
                coordinatesBaseY = coordinateshudDrag.getY();
            }
            if (arraylistDrag != null) {
                arraylistBaseX = arraylistDrag.getX();
                arraylistBaseY = arraylistDrag.getY();
            }
            if (armorDrag != null) {
                armorBaseX = armorDrag.getX();
                armorBaseY = armorDrag.getY();
            }
        } else if (prevW == arraylistBaseScreenW && prevH == arraylistBaseScreenH) {
            if (watermarkDrag != null) {
                watermarkBaseX = watermarkDrag.getX();
                watermarkBaseY = watermarkDrag.getY();
            }
            if (targethudDrag != null) {
                targethudBaseX = targethudDrag.getX();
                targethudBaseY = targethudDrag.getY();
            }
            if (keybindsDrag != null) {
                keybindsBaseX = keybindsDrag.getX();
                keybindsBaseY = keybindsDrag.getY();
            }
            if (stafflistDrag != null) {
                stafflistBaseX = stafflistDrag.getX();
                stafflistBaseY = stafflistDrag.getY();
            }
            if (itemcooldownDrag != null) {
                itemcooldownBaseX = itemcooldownDrag.getX();
                itemcooldownBaseY = itemcooldownDrag.getY();
            }
            if (potionhudDrag != null) {
                potionhudBaseX = potionhudDrag.getX();
                potionhudBaseY = potionhudDrag.getY();
            }
            if (coordinateshudDrag != null) {
                coordinatesBaseX = coordinateshudDrag.getX();
                coordinatesBaseY = coordinateshudDrag.getY();
            }
            if (arraylistDrag != null) {
                arraylistBaseX = arraylistDrag.getX();
                arraylistBaseY = arraylistDrag.getY();
            }
            if (armorDrag != null) {
                armorBaseX = armorDrag.getX();
                armorBaseY = armorDrag.getY();
            }
        }

        float scaleW = currentW / (float) prevW;
        float scaleH = currentH / (float) prevH;

        adjustDragPosition(watermarkDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(targethudDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(keybindsDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(stafflistDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(itemcooldownDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(potionhudDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(coordinateshudDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(arraylistDrag, scaleW, scaleH, currentW, currentH);
        adjustDragPosition(armorDrag, scaleW, scaleH, currentW, currentH);

        if (arraylistBaseScreenW == currentW
                && arraylistBaseScreenH == currentH) {

            if (watermarkDrag != null && watermarkBaseX >= 0 && watermarkBaseY >= 0) {
                float maxX = Math.max(0, currentW - watermarkDrag.getWidth());
                float maxY = Math.max(0, currentH - watermarkDrag.getHeight());
                watermarkDrag.setX(MathHelper.clamp(watermarkBaseX, 0, maxX));
                watermarkDrag.setY(MathHelper.clamp(watermarkBaseY, 0, maxY));
            }

            if (targethudDrag != null && targethudBaseX >= 0 && targethudBaseY >= 0) {
                float maxX = Math.max(0, currentW - targethudDrag.getWidth());
                float maxY = Math.max(0, currentH - targethudDrag.getHeight());
                targethudDrag.setX(MathHelper.clamp(targethudBaseX, 0, maxX));
                targethudDrag.setY(MathHelper.clamp(targethudBaseY, 0, maxY));
            }

            if (keybindsDrag != null && keybindsBaseX >= 0 && keybindsBaseY >= 0) {
                float maxX = Math.max(0, currentW - keybindsDrag.getWidth());
                float maxY = Math.max(0, currentH - keybindsDrag.getHeight());
                keybindsDrag.setX(MathHelper.clamp(keybindsBaseX, 0, maxX));
                keybindsDrag.setY(MathHelper.clamp(keybindsBaseY, 0, maxY));
            }

            if (stafflistDrag != null && stafflistBaseX >= 0 && stafflistBaseY >= 0) {
                float maxX = Math.max(0, currentW - stafflistDrag.getWidth());
                float maxY = Math.max(0, currentH - stafflistDrag.getHeight());
                stafflistDrag.setX(MathHelper.clamp(stafflistBaseX, 0, maxX));
                stafflistDrag.setY(MathHelper.clamp(stafflistBaseY, 0, maxY));
            }

            if (itemcooldownDrag != null && itemcooldownBaseX >= 0 && itemcooldownBaseY >= 0) {
                float maxX = Math.max(0, currentW - itemcooldownDrag.getWidth());
                float maxY = Math.max(0, currentH - itemcooldownDrag.getHeight());
                itemcooldownDrag.setX(MathHelper.clamp(itemcooldownBaseX, 0, maxX));
                itemcooldownDrag.setY(MathHelper.clamp(itemcooldownBaseY, 0, maxY));
            }

            if (potionhudDrag != null && potionhudBaseX >= 0 && potionhudBaseY >= 0) {
                float maxX = Math.max(0, currentW - potionhudDrag.getWidth());
                float maxY = Math.max(0, currentH - potionhudDrag.getHeight());
                potionhudDrag.setX(MathHelper.clamp(potionhudBaseX, 0, maxX));
                potionhudDrag.setY(MathHelper.clamp(potionhudBaseY, 0, maxY));
            }

            if (coordinateshudDrag != null && coordinatesBaseX >= 0 && coordinatesBaseY >= 0) {
                float maxX = Math.max(0, currentW - coordinateshudDrag.getWidth());
                float maxY = Math.max(0, currentH - coordinateshudDrag.getHeight());
                coordinateshudDrag.setX(MathHelper.clamp(coordinatesBaseX, 0, maxX));
                coordinateshudDrag.setY(MathHelper.clamp(coordinatesBaseY, 0, maxY));
            }

            if (arraylistDrag != null && arraylistBaseX >= 0 && arraylistBaseY >= 0) {
                float maxX = Math.max(0, currentW - arraylistDrag.getWidth());
                float maxY = Math.max(0, currentH - arraylistDrag.getHeight());
                arraylistDrag.setX(MathHelper.clamp(arraylistBaseX, 0, maxX));
                arraylistDrag.setY(MathHelper.clamp(arraylistBaseY, 0, maxY));
            }

            if (armorDrag != null && armorBaseX >= 0 && armorBaseY >= 0) {
                float maxX = Math.max(0, currentW - armorDrag.getWidth());
                float maxY = Math.max(0, currentH - armorDrag.getHeight());
                armorDrag.setX(MathHelper.clamp(armorBaseX, 0, maxX));
                armorDrag.setY(MathHelper.clamp(armorBaseY, 0, maxY));
            }
        }

        lastScreenWidth = currentW;
        lastScreenHeight = currentH;
    }

    private void adjustDragPosition(Dragging drag, float scaleW, float scaleH, int currentW, int currentH) {
        if (drag == null) return;

        float x = drag.getX() * scaleW;
        float y = drag.getY() * scaleH;

        float maxX = Math.max(0, currentW - drag.getWidth());
        float maxY = Math.max(0, currentH - drag.getHeight());

        x = MathHelper.clamp(x, 0, maxX);
        y = MathHelper.clamp(y, 0, maxY);

        drag.setX(x);
        drag.setY(y);
    }

    private float getHudScale() {
        if (true) return 1.0f; // масштаб под размер экрана теперь в Dragging.begin/end
        if (mc == null || mc.getWindow() == null) return 1.0f;

        int w = mc.getWindow().getScaledWidth();
        int h = mc.getWindow().getScaledHeight();
        int min = Math.min(w, h);

        if (min >= 400) return 1.0f;
        if (min <= 240) return 0.75f;

        float t = (min - 240) / 160.0f;
        return 0.75f + t * (1.0f - 0.75f);
    }
    @Override
    public void onEvent(Event event) {
        ctr.Shaytan.util.render.HudIcons.sync();
        if (mc == null || mc.player == null || mc.world == null) return;
        ctr.Shaytan.util.render.GlassUI.blurEnabled = blur.get();
        ctr.Shaytan.util.render.HudStyle.density = MathHelper.clamp(customAlpha.get().floatValue() / 255f, 0.3f, 1f);

        if (event instanceof EventUpdate) {
            if (setting.get("StaffList")) {
                updateStaffPlayers(mc);
            }
        }
        if (event instanceof EventRender2D eventRender2D) {
            boolean sWaterMark = setting.get(EL_WATERMARK);
            boolean sFps = setting.get(EL_FPS);
            boolean sInfo = setting.get(EL_INFO);
            boolean sTps = setting.get(EL_TPS);
            boolean sTargetHUD = setting.get("TargetHUD");
            boolean sStaffList = setting.get("StaffList");
            boolean sKeyBinds = setting.get("KeyBinds");
            boolean sItemCooldown = setting.get("ItemCoolDownHUD");
            boolean sPotion = setting.get("PotionHUD");
            boolean sCoordinates = setting.get(EL_COORDS);
            boolean sArmorHUD = setting.get("ArmorHUD");
            boolean sArrayList = setting.get("ArrayList");

            MatrixStack hm = eventRender2D.getDrawContext().getMatrices();
            ctr.Shaytan.manager.fontManager.RenderFonts.softShadow = textShadow.get();
            try {
            if (sWaterMark) { watermarkDrag.begin(hm); waterMark(eventRender2D); watermarkDrag.end(hm); }
            if (sFps) { placeNear(fpsDrag, watermarkDrag, sWaterMark); fpsDrag.begin(hm); fpsHud(eventRender2D); fpsDrag.end(hm); }
            if (sInfo) { placeNear(infoDrag, sFps ? fpsDrag : watermarkDrag, sFps || sWaterMark); infoDrag.begin(hm); infoHud(eventRender2D); infoDrag.end(hm); }
            if (sTargetHUD) { targethudDrag.begin(hm); targethud(eventRender2D); targethudDrag.end(hm); }
            if (sStaffList) { stafflistDrag.begin(hm); staffList(eventRender2D); stafflistDrag.end(hm); }
            if (sKeyBinds) { keybindsDrag.begin(hm); keybinds(eventRender2D); keybindsDrag.end(hm); }
            if (sItemCooldown) { itemcooldownDrag.begin(hm); cooldown(eventRender2D); itemcooldownDrag.end(hm); }
            if (sPotion) { potionhudDrag.begin(hm); potion(eventRender2D); potionhudDrag.end(hm); }
            if (sCoordinates) { coordinateshudDrag.begin(hm); сoordinates(eventRender2D); coordinateshudDrag.end(hm); }
            if (sTps) { placeNearBelow(tpsDrag, coordinateshudDrag, sCoordinates); tpsDrag.begin(hm); tpsHud(eventRender2D); tpsDrag.end(hm); }
            if (sArmorHUD) { armorDrag.begin(hm); armor(eventRender2D); armorDrag.end(hm); }
            if (sArrayList) { arraylistDrag.begin(hm); arrayList(eventRender2D); arraylistDrag.end(hm); }
            } finally {
                ctr.Shaytan.manager.fontManager.RenderFonts.softShadow = false;
            }
            eventRender2D.getDrawContext().draw();
        }
    }
    private void armor(EventRender2D eventRender2D) {
        float x = armorDrag.getX();
        float y = armorDrag.getY();
        int armorCount = 0;
        for (int i = 0; i < 4; i++) {
            if (!mc.player.getInventory().armor.get(i).isEmpty()) armorCount++;
        }

        int width = armorCount > 0 ? 20 * armorCount : 35;
        armorDrag.setWidth(width);
        armorDrag.setHeight(18);

        float startX = x + width - 20;
        for (int i = 0; i < 4; i++) {
            ItemStack itemStack = mc.player.getInventory().armor.get(i);
            if (!itemStack.isEmpty()) {
                eventRender2D.getDrawContext().getMatrices().push();
                eventRender2D.getDrawContext().getMatrices().translate(startX, y + 0.2f, 0);
                eventRender2D.getDrawContext().getMatrices().scale(1, 1, 1);
                eventRender2D.getDrawContext().drawItem(itemStack, 0, 0, 0);
                eventRender2D.getDrawContext().drawStackOverlay(mc.textRenderer, itemStack, 0, 0);
                eventRender2D.getDrawContext().getMatrices().pop();
                startX -= 20;
            }
        }
    }


    private void updateStaffPlayers(MinecraftClient mc) {
        staffPlayers.clear();
        addedPlayers.clear();

        Map<String, PlayerListEntry> nameToEntry = new HashMap<>(mc.player.networkHandler.getPlayerList().size() + 4);
        for (PlayerListEntry e : mc.player.networkHandler.getPlayerList()) {
            if (e.getProfile() != null && e.getProfile().getName() != null) {
                nameToEntry.put(e.getProfile().getName().toLowerCase(Locale.ROOT), e);
            }
        }

        String ourName = mc.player.getName().getString();
        Scoreboard scoreboard = mc.world.getScoreboard();

        for (Team team : scoreboard.getTeams()) {
            Text prefixComponent = team.getPrefix();
            String prefix = prefixComponent.getString();
            String cleanPrefixLower = repairString(prefix).toLowerCase(Locale.ROOT);

            for (String member : team.getPlayerList()) {
                if (member == null || member.equals(ourName) || addedPlayers.contains(member)) continue;
                if (!NAME_PATTERN.matcher(member).matches()) continue;

                PlayerListEntry entry = nameToEntry.get(member.toLowerCase(Locale.ROOT));
                boolean isVanished = (entry == null);

                if (!isVanished) {
                    if (PREFIX_MATCHES.matcher(cleanPrefixLower).matches() || Manager.STAFF_MANAGER.isStaff(member)) {
                        java.util.UUID uuid = entry.getProfile().getId();
                        staffPlayers.add(new StaffPlayer(member, prefixComponent, uuid));
                        addedPlayers.add(member);
                    }
                } else {
                    if (!prefix.isEmpty()) {
                        staffPlayers.add(new StaffPlayer(member, prefixComponent, null));
                        addedPlayers.add(member);
                    }
                }
            }
        }

        if (!staffPlayers.isEmpty()) {
            staffPlayers.sort(Comparator.comparing(StaffPlayer::getName));
        }
    }




    private float potionListHeightDynamic = 0;

    private void potion(EventRender2D eventRender2D) {
        float posX = potionhudDrag.getX();
        float posY = potionhudDrag.getY();
        float time = (System.currentTimeMillis() % 2000L) / 2000f;
        float pulse = (float)(Math.sin(time * Math.PI * 2) * 0.1f + 0.9f);

        int headerHeight = 18;
        int padding = 5;
        int lineHeight = 10;

        List<StatusEffectInstance> activeEffects = new ArrayList<>(mc.player.getStatusEffects());
        float maxWidth = 100;
        List<Runnable> list = Lists.newArrayListWithCapacity(activeEffects.size());

        float maxDurationWidth = 0;
        for (StatusEffectInstance eff : activeEffects) {
            String name = I18n.translate(eff.getEffectType().value().getTranslationKey());
            String displayName = name + levelSuffix(eff);
            float nameWidth = FontUtils.sf_medium[13].getWidth(displayName);

            String duration = formatDuration(eff);
            float durationWidth = FontUtils.sf_medium[13].getWidth(duration);
            maxDurationWidth = Math.max(maxDurationWidth, durationWidth);

            float totalWidth = padding * 2 + 25 + nameWidth + padding + durationWidth;
            if (totalWidth > maxWidth) maxWidth = totalWidth;
        }

        float listHeightTarget = activeEffects.size() * lineHeight;
        potionListHeightDynamic = MathUtil.fast(potionListHeightDynamic, listHeightTarget, 15);
        float totalHeight = headerHeight + potionListHeightDynamic;
        int alpha = customAlpha.get().intValue();

        var matrices = eventRender2D.getDrawContext().getMatrices();
        float hudScale = getHudScale();
        float centerX = posX + maxWidth / 2.0F;
        float centerY = posY + totalHeight / 2.0F;

        matrices.push();
        matrices.translate(centerX, centerY, 0);
        matrices.scale(hudScale, hudScale, 1.0f);
        matrices.translate(-centerX, -centerY, 0);

        float panelH = headerHeight + potionListHeightDynamic + 6;
        if (hudStyle.is("Стекло")) {
            if (alpha <= 240 && blur.get()) {
                drawBlur(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, panelH, 9, 12, Color.white.getRGB());
            }
            drawHudGlassPanel(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, panelH, ROUND_3, alpha);
        } else {
            if (alpha <= 240) {
                if (blur.get()) {
                    drawBlur(eventRender2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, maxWidth, potionListHeightDynamic + 6, ROUND_0_3_3_0, 12, Color.white.getRGB());
                }
            }
        }

        StyleManager theme = Manager.STYLE_MANAGER;
        Color upColor = new Color(theme.getFirstColor());
        Color downColor = new Color(theme.getSecondColor());

        drawHeader(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, headerHeight);

        ctr.Shaytan.util.render.HudIcons.draw(eventRender2D.getDrawContext().getMatrices(), "potion", posX + maxWidth - 16, posY + 4.5f, 11, 1f);

        FontUtils.sf_bold[15].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), "Effects", posX + 9, posY + 5f, 0xFFF5F5F7);

        if (!hudStyle.is("Стекло")) {
            drawRoundedRect(eventRender2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, maxWidth, potionListHeightDynamic + 6, ROUND_0_3_3_0, ColorUtil.applyAlpha(0xFF0C0D12, alpha / 255f));
        }

        Scissor.push();
        Scissor.setFromComponentCoordinates(posX, posY, maxWidth, (headerHeight + potionListHeightDynamic + padding / 2.0F + 5));

        float yOffset = posY + headerHeight + padding - 1;
        StatusEffectSpriteManager spriteManager = mc.getStatusEffectSpriteManager();

        for (StatusEffectInstance eff : activeEffects) {
            StatusEffect effect = eff.getEffectType().value();
            RegistryEntry<StatusEffect> holder = eff.getEffectType();
            String name = I18n.translate(effect.getTranslationKey());
            String displayName = name + levelSuffix(eff);
            String duration = formatDuration(eff);

            int ticksLeft = eff.getDuration();
            int colorAlpha;
            if (ticksLeft <= 60 && ticksLeft > 0) {
                colorAlpha = (int) ((Math.sin(System.currentTimeMillis() / 200.0) * 80 + 128));
            } else {
                colorAlpha = 255;
            }
            int color = ColorUtil.rgba(255, 255, 255, colorAlpha);
            Sprite texture = spriteManager.getSprite(holder);

            float finalYOffset = yOffset;
            list.add(() -> {eventRender2D.getDrawContext().drawSpriteStretched(RenderLayer::getGuiTextured, texture, (int) (posX + padding - 1.5f), (int) finalYOffset - 1, 9, 9, -1);});


            FontUtils.sf_medium[13].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), displayName, posX + padding + 14f, yOffset - 1f, color);

            drawChip(eventRender2D.getDrawContext().getMatrices(), posX + maxWidth - maxDurationWidth - padding - 7, yOffset - 1, 8 + maxDurationWidth, 10);

            FontUtils.sf_medium[13].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), duration, posX + maxWidth - maxDurationWidth - padding - 3, yOffset - 0.3f, color);

            yOffset += lineHeight;
        }

        Scissor.unset();
        Scissor.pop();
        list.forEach(Runnable::run);

        matrices.pop();

        potionhudDrag.setWidth(maxWidth * hudScale);
        potionhudDrag.setHeight((totalHeight + 5) * hudScale);
    }



    private static String levelSuffix(StatusEffectInstance eff) {
        int level = eff.getAmplifier() + 1;
        String[] roman = {"", "", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};
        return level >= 2 && level <= 10 ? roman[level] : "";
    }

    private String formatDuration(StatusEffectInstance eff) {
        if (eff.isInfinite() || eff.getDuration() > 18000) {
            return "—";
        }
        String raw = StatusEffectUtil.getDurationText(eff, 1.0F, 20.0f).getString();
        return raw.replace("{", "").replace("}", "");
    }

    private float cooldownListHeightDynamic = 0;

    private void cooldown(EventRender2D eventRender2D) {
        float posX = itemcooldownDrag.getX();
        float posY = itemcooldownDrag.getY();
        int headerHeight = 18;
        int padding = 5;
        int lineHeight = 10;

        List<Item> activeItems = new ArrayList<>();
        float maxWidth = 100;

        ItemCooldownManager manager = mc.player.getItemCooldownManager();
        ItemCooldownManagerAccessor accessor = (ItemCooldownManagerAccessor) manager;

        for (Item item : TRACKED_ITEMS) {
            ItemStack stack = new ItemStack(item);
            if (manager.isCoolingDown(stack)) {
                activeItems.add(item);

                String itemName = ITEM_NAMES.getOrDefault(item, stack.getName().getString());

                Identifier id = manager.getGroup(stack);
                Object rawEntry = accessor.getEntries().get(id);

                float remainingSeconds = 0f;
                if (rawEntry instanceof ItemCooldownEntryAccessor entry) {
                    int end = entry.getEndTick();
                    int current = accessor.getTick();
                    float remainingTicks = end - (current + mc.getRenderTickCounter().getTickDelta(true));
                    remainingSeconds = Math.max(0f, remainingTicks / 20.0f);
                }

                String timeLeft = formatCooldownTime(remainingSeconds);

                float nameWidth = FontUtils.sf_medium[13].getWidth(itemName);
                float timeWidth = FontUtils.sf_medium[13].getWidth(timeLeft);
                float totalWidth = padding * 2 + 25 + nameWidth + padding + timeWidth;

                if (totalWidth > maxWidth) maxWidth = totalWidth;
            }
        }

        float listHeightTarget = activeItems.size() * lineHeight;
        cooldownListHeightDynamic = MathUtil.fast(cooldownListHeightDynamic, listHeightTarget, 15);
        float totalHeight = headerHeight + cooldownListHeightDynamic;

        int alpha = customAlpha.get().intValue();
        float panelH = headerHeight + cooldownListHeightDynamic + 6;
        if (hudStyle.is("Стекло")) {
            if (alpha <= 240 && blur.get()) {
                drawBlur(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, panelH, 9, 12, Color.white.getRGB());
            }
            drawHudGlassPanel(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, panelH, ROUND_3, alpha);
        } else {
            if (alpha <= 240) {
                if (blur.get()) {
                    drawBlur(eventRender2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, maxWidth, cooldownListHeightDynamic + 6, ROUND_0_3_3_0, 12, Color.white.getRGB());
                }
            }
        }

        StyleManager theme = Manager.STYLE_MANAGER;
        Color upColor = new Color(theme.getFirstColor());
        Color downColor = new Color(theme.getSecondColor());

        drawHeader(eventRender2D.getDrawContext().getMatrices(), posX, posY, maxWidth, headerHeight);

        ctr.Shaytan.util.render.HudIcons.draw(eventRender2D.getDrawContext().getMatrices(), "cooldown", posX + maxWidth - 17, posY + 4.5f, 11, 1f);

        FontUtils.sf_bold[15].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), "Cooldowns", posX + 9, posY + 5f, 0xFFF5F5F7);

        if (!hudStyle.is("Стекло")) {
            drawRoundedRect(eventRender2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, maxWidth, cooldownListHeightDynamic + 6, ROUND_0_3_3_0, ColorUtil.applyAlpha(0xFF0C0D12, alpha / 255f));
        }

        Scissor.push();
        Scissor.setFromComponentCoordinates(posX, posY, maxWidth, (headerHeight + cooldownListHeightDynamic + padding / 2.0F + 5));

        float yOffset = posY + headerHeight + padding - 1;
        for (Item item : activeItems) {
            ItemStack stack = item.getDefaultStack();
            String itemName = ITEM_NAMES.getOrDefault(item, stack.getName().getString());

            Identifier id = manager.getGroup(stack);
            Object rawEntry = accessor.getEntries().get(id);

            float remainingSeconds = 0f;
            if (rawEntry instanceof ItemCooldownEntryAccessor entry) {
                int end = entry.getEndTick();
                int current = accessor.getTick();
                float remainingTicks = end - (current + mc.getRenderTickCounter().getTickDelta(true));
                remainingSeconds = Math.max(0f, remainingTicks / 20.0f);
            }

            String timeLeft = formatCooldownTime(remainingSeconds);

            RenderAddon.renderItem(eventRender2D.getDrawContext(), stack, posX + padding - 1.5f, yOffset - 1f, 0.6f,false);

            RenderUtil.drawRoundedRect(eventRender2D.getDrawContext().getMatrices(), posX + padding + 10, yOffset - 0.5f, 1.2f, 9, 0, new Color(255, 255, 255, 40).getRGB());

            FontUtils.sf_medium[13].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), itemName, posX + padding + 14f, yOffset - 0.3f, -1);

            float timeWidth = FontUtils.sf_medium[13].getWidth(timeLeft);
            drawChip(eventRender2D.getDrawContext().getMatrices(), posX + maxWidth - timeWidth - padding - 5, yOffset - 1, 6 + timeWidth, 10);

            FontUtils.sf_medium[13].drawLeftAligned(eventRender2D.getDrawContext().getMatrices(), timeLeft, posX + maxWidth - timeWidth - padding - 2, yOffset - 0.3f, -1);

            yOffset += lineHeight;
        }

        Scissor.unset();
        Scissor.pop();

        itemcooldownDrag.setWidth(maxWidth);
        itemcooldownDrag.setHeight(totalHeight + 5);
    }



    private int activeStaff = 0;
    private float hDynam = 0;
    private float widthDynamic = 0;
    private float nameWidth = 0;

    private void staffList(EventRender2D render2D) {
        float posX = stafflistDrag.getX();
        float posY = stafflistDrag.getY();

        var fontBig = FontUtils.sf_bold[15];
        var fontSmall = FontUtils.sf_medium[13];

        int headerHeight = 18;
        int padding = 4;
        int offset = 10;
        float width = Math.max(nameWidth + 60, 100);
        int index = 0;
        nameWidth = 0;

        hDynam = MathUtil.fast(this.hDynam, activeStaff * offset, 15);
        widthDynamic = MathUtil.fast(this.widthDynamic, width, 8);

        int alpha = customAlpha.get().intValue();
        if (alpha <= 240) {
            if (blur.get()) {
                drawBlur(render2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, widthDynamic, hDynam + 6, ROUND_0_3_3_0, 12, Color.white.getRGB());
            }
        }
        StyleManager theme = Manager.STYLE_MANAGER;
        Color upColor = new Color(theme.getFirstColor());
        Color downColor = new Color(theme.getSecondColor());

        drawHudGlassPanel(render2D.getDrawContext().getMatrices(), posX, posY, widthDynamic, headerHeight + hDynam + 6, ROUND_3, alpha);
        drawHeader(render2D.getDrawContext().getMatrices(), posX, posY, widthDynamic, headerHeight);


        ctr.Shaytan.util.render.HudIcons.draw(render2D.getDrawContext().getMatrices(), "staff", posX + widthDynamic - headerHeight, posY + 4, 12, 1f);

        fontBig.drawLeftAligned(render2D.getDrawContext().getMatrices(), "StaffList",posX + 11, posY + 5f,-1);

        

        if (!staffPlayers.isEmpty()) {
            Scissor.push();
            Scissor.setFromComponentCoordinates(posX, posY, widthDynamic, headerHeight + hDynam + padding / 2f + 5);

            Map<String, PlayerListEntry> playerInfoMap = new HashMap<>();
            for (PlayerListEntry info : mc.getNetworkHandler().getPlayerList()) {
                playerInfoMap.put(info.getProfile().getName(), info);
            }

            for (StaffPlayer staff : staffPlayers) {
                String staffname = staff.getName();
                String status = staff.getStatus().getString();
                float statusWidth = fontSmall.getWidth(status);
                float currentWidth = fontSmall.getWidth(staffname);
                if (currentWidth > nameWidth) nameWidth = currentWidth;

                float baseY = posY + headerHeight + padding + (index * offset);

                PlayerListEntry playerInfo = playerInfoMap.get(staffname);
                if (playerInfo != null) {
                    if (!(staff.getStatus() == StaffPlayer.Status.VANISHED || staff.getStatus() == StaffPlayer.Status.SPEC)) {
                        RenderAddon.drawStaffHead(render2D.getDrawContext().getMatrices(), playerInfo.getSkinTextures().texture(), posX + padding, baseY - 1f, 9, 3);
                    }
                } else {
                    RenderUtil.drawTexture(render2D.getDrawContext().getMatrices(), "images/hud/staffvanish.png", posX + padding, baseY - 1f, 9, 9, 3, Color.white.getRGB());
                }

                RenderUtil.drawRoundedRect(render2D.getDrawContext().getMatrices(), posX + padding + 11, baseY - 0.8f, 1.2f, 9, 0, new Color(255, 255, 255, 40).getRGB());

                fontSmall.drawLeftAligned(render2D.getDrawContext().getMatrices(), staffname, posX + padding + 16f, baseY - 0.5f, Color.WHITE.getRGB());

                fontSmall.drawLeftAligned(render2D.getDrawContext().getMatrices(), status, posX + widthDynamic - statusWidth - 4, baseY - 1, getStatusColor(staff.getStatus()));

                index++;
            }

            Scissor.unset();
            Scissor.pop();
        }

        activeStaff = index;
        stafflistDrag.setWidth(widthDynamic);
        stafflistDrag.setHeight(hDynam + headerHeight + padding + 1);
    }

    private float lastHealth = 0.0f;
    private float lastAbsorption = 0.0f;
    private LivingEntity lastHudTarget = null;

    private float getTargetMaxHealthPoints(LivingEntity entity) {
        if (entity instanceof net.minecraft.entity.player.PlayerEntity player) {
            float[] hs = ClientManager.getHealthFromScoreboard(player);
            if (hs != null && hs.length >= 2 && hs[1] > 0f) return hs[1];
        }
        return entity.getMaxHealth();
    }

    private float getTargetHealthPoints(LivingEntity entity) {
        if (entity instanceof net.minecraft.entity.player.PlayerEntity player) {
            float[] hs = ClientManager.getHealthFromScoreboard(player);
            if (hs != null && hs.length >= 2 && hs[1] > 0f) {
                return MathHelper.clamp(hs[0], 0f, hs[1]);
            }
        }
        return MathHelper.clamp(entity.getHealth(), 0f, entity.getMaxHealth());
    }

    private void targethud(EventRender2D render2D) {
        float x = targethudDrag.getX();
        float y = targethudDrag.getY();

        target = getTarget(target);
        scale = tHudAnimation.getOutput();
        if (scale == 0.0 || target == null) return;

        float hudScale = getHudScale();

        if (target != lastHudTarget) {
            lastHudTarget = target;
            float maxHp = getTargetMaxHealthPoints(target);
            float hpNow = getTargetHealthPoints(target);
            lastHealth = maxHp > 0f ? MathHelper.clamp(hpNow / maxHp, 0.0F, 1.0F) : 0.0F;
            lastAbsorption = MathHelper.clamp(target.getAbsorptionAmount(), 0.0F, 7.1F);
        }

        boolean closing = tHudAnimation.getDirection() == Direction.AxisDirection.NEGATIVE;
        if (!closing) {
            float maxHp = getTargetMaxHealthPoints(target);
            float hpNow = getTargetHealthPoints(target);
            float rawHealth = maxHp > 0f ? MathHelper.clamp(hpNow / maxHp, 0.0F, 1.0F) : 0.0F;
            float rawAbsorption = MathHelper.clamp(target.getAbsorptionAmount(), 0.0F, 7.1F);

            lastHealth = MathUtil.fast(lastHealth, rawHealth, 10);
            lastAbsorption = MathUtil.fast(lastAbsorption, rawAbsorption, 8);
        }

        float maxHpDisplay = getTargetMaxHealthPoints(target);
        float hpDisplay = lastHealth * maxHpDisplay;
        String healthDisplay = String.format(Locale.ENGLISH, "%.0f", hpDisplay);

        float boxWidth = 120.0F;
        float boxHeight = 44.0F;

        render2D.getMatrixStack().push();
        RenderAddon.sizeAnimation(render2D.getMatrixStack(), x + boxWidth / 2.0F, y + boxHeight / 2.0F, (float) (scale * hudScale));
        if (hudStyle.is("Стекло")) {
            int alpha = customAlpha.get().intValue();
            if (alpha <= 240 && blur.get()) {
                drawBlur(render2D.getDrawContext().getMatrices(), x, y, boxWidth, boxHeight, 11, 12, Color.white.getRGB());
            }
            drawHudGlassPanel(render2D.getDrawContext().getMatrices(), x, y, boxWidth, boxHeight, ROUND_6, alpha);
        } else {
            drawHudGlassPanel(render2D.getDrawContext().getMatrices(), x, y, boxWidth, boxHeight, ROUND_6, 255);
        }

        String displayName = Manager.FUNCTION_MANAGER.nameProtect.getProtectedName(target.getName().getString());
        if (displayName.length() > 12) displayName = displayName.substring(0, 12) + "...";
        FontUtils.sf_bold[15].drawLeftAligned(render2D.getDrawContext().getMatrices(), displayName, x + 35, y + 5f, -1);

        // круглая голова в кольце здоровья (шейдер ring); без шейдера — квадратная голова как раньше
        int hpCol = lastHealth > 0.5f ? ColorUtil.interpolateColor(0xFFFFD60A, 0xFF34C759, (lastHealth - 0.5f) * 2f) | 0xFF000000
                : ColorUtil.interpolateColor(0xFFFF453A, 0xFFFFD60A, lastHealth * 2f) | 0xFF000000;
        boolean ring = RenderUtil.drawRing(render2D.getDrawContext().getMatrices(), x + 18f, y + 19f, 34f, 2.4f, lastHealth,
                hpCol, ColorUtil.interpolateColor(hpCol, 0xFFFFFFFF, 0.35f) | 0xFF000000, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
        if (ring) {
            RenderAddon.drawHead(render2D.getDrawContext().getMatrices(), target, x + 6f, y + 7f, 24, 12f);
        } else {
            RenderAddon.drawHead(render2D.getDrawContext().getMatrices(), target, x + 4, y + 5f, 28, roundingSilaSanya.get().floatValue());
        }

        // Броня максимально близко под ником, чтобы не было лишнего воздуха под головой
        float armorOffset = 35.0F;
        float armorY = y + 15.0F;
        for (ItemStack armorStack : target.getArmorItems()) {
            if (armorStack.isEmpty()) continue;

            var matrices = render2D.getDrawContext().getMatrices();

            // ячейка под предмет
            drawRoundedRect(matrices, x + armorOffset - 1.5f, armorY - 1.5f, 11, 11, ROUND_3, ColorUtil.applyAlpha(0xFF000000, 0.35f));
            render2D.getDrawContext().draw();
            matrices.push();
            matrices.translate(x + armorOffset, armorY, 0);
            matrices.scale(0.5f, 0.5f, 1.0f);
            render2D.getDrawContext().drawItem(armorStack, 0, 0, 7, 0);
            matrices.pop();
            render2D.getDrawContext().draw();

            if (armorStack.isDamageable()) {
                int max = armorStack.getMaxDamage();
                int remain = Math.max(0, max - armorStack.getDamage());
                float percent = max > 0 ? (float) remain / (float) max : 0.0F;
                // плавно: красный (0%) -> жёлтый -> зелёный (100%)
                int color = Color.HSBtoRGB(0.33f * percent, 0.85f, 1f) | 0xFF000000;
                float a = percent < 0.15f ? 0.55f + 0.45f * (float) Math.abs(Math.sin(System.currentTimeMillis() / 160.0)) : 1f;
                float barWidth = 11.0F;
                drawRoundedRect(matrices, x + armorOffset - 1.5f, armorY + 9.8F, barWidth, 2.0F, ROUND_1, new Color(0, 0, 0, 150).getRGB());
                if (percent > 0.01f) {
                    drawRoundedRect(matrices, x + armorOffset - 1.5f, armorY + 9.8F, Math.max(1.5f, barWidth * percent), 2.0F, ROUND_1, ColorUtil.applyAlpha(color, a));
                }
            }

            armorOffset += 14.0F;
        }

        // Далее оружие / еда чуть ниже, чтобы не заезжали на броню
        List<ItemStack> stacks = new ArrayList<>();
        stacks.add(target.getMainHandStack());
        stacks.add(target.getOffHandStack());
        stacks.removeIf(i -> i.getItem() instanceof AirBlockItem || i.isEmpty());

        float itemsY = y + 27.0F;
        float renderOffset = 0;
        for (ItemStack stack : stacks) {
            render2D.getDrawContext().getMatrices().push();
            render2D.getDrawContext().getMatrices().translate(x + 35 + renderOffset, itemsY, 0);
            render2D.getDrawContext().getMatrices().scale(0.5f, 0.5f, 1.0f);
            render2D.getDrawContext().drawItem(stack, 0, 0, 7, 0);
            render2D.getDrawContext().drawStackOverlay(mc.textRenderer, stack, 0, 0);
            render2D.getDrawContext().getMatrices().pop();
            renderOffset += 15;
        }

        // Полоска здоровья сразу под рядом предметов, но всё ещё в компактном боксе
        float barX = x + 34.2F;
        float barY = y + 36.0F;
        float barWidth = boxWidth - (barX - x) - 8.0F;

        // скруглённая "капсула": тёмный трек + заливка градиентом темы, у краёв радиус = половина высоты
        drawRoundedRect(render2D.getDrawContext().getMatrices(), barX, barY, barWidth, 5.0F, 2.5F, ColorUtil.applyAlpha(0xFF000000, 0.40f));
        drawRoundedRect(render2D.getDrawContext().getMatrices(), barX, barY, barWidth, 5.0F, 2.5F, ColorUtil.applyAlpha(0xFFFFFFFF, 0.06f));

        StyleManager theme = Manager.STYLE_MANAGER;
        java.awt.Color upColor = new java.awt.Color(theme.getFirstColor());
        java.awt.Color downColor = new java.awt.Color(theme.getSecondColor());
        final Vector4i vec = new Vector4i(ColorUtil.gradient(5, 90, upColor.getRGB(), downColor.getRGB()), ColorUtil.gradient(5, 0, upColor.getRGB(), downColor.getRGB()), ColorUtil.gradient(5, 180, upColor.getRGB(), downColor.getRGB()), ColorUtil.gradient(5, 270, upColor.getRGB(), downColor.getRGB()));
        float fillW = Math.max(0f, barWidth * lastHealth);
        if (fillW > 0.5f) {
            float fr = Math.min(2.5F, fillW / 2f);
            rectRGB(render2D.getDrawContext().getMatrices(), barX, barY, fillW, 5.0F, fr, vec.w, vec.x, vec.y, vec.z);
            // блик сверху — полоска выглядит объёмной
            drawRoundedRect(render2D.getDrawContext().getMatrices(), barX + 0.6f, barY + 0.6f, Math.max(0f, fillW - 1.2f), 1.6F, Math.min(0.8F, fillW / 2f), ColorUtil.applyAlpha(0xFFFFFFFF, 0.22f));
        }

        // Абсорбция поверх основной полоски
        if (lastAbsorption > 0.0F) {
            float absorbWidth = Math.min(barWidth, lastAbsorption * 4.0F);
            drawRoundedRect(render2D.getDrawContext().getMatrices(), barX, barY, absorbWidth, 5.0F, Math.min(2.5F, absorbWidth / 2f), ColorUtil.applyAlpha(0xFFFFD60A, 0.85f));
        }

        FontUtils.sf_bold[13].centeredDraw(render2D.getDrawContext().getMatrices(), healthDisplay + " HP", x + boxWidth - 15.0F, y + 28.0F, -1);

        render2D.getMatrixStack().pop();

        targethudDrag.setWidth(boxWidth * hudScale);
        targethudDrag.setHeight(boxHeight * hudScale);
    }



    private static final float WM_H = 20f;

    /** Watermark: только логотип клиента и градиентное "Shaytan". */
    private void waterMark(EventRender2D render2D) {
        float x = watermarkDrag.getX();
        float y = watermarkDrag.getY();
        var m = render2D.getDrawContext().getMatrices();
        var bold = FontUtils.sf_bold[15];
        if (bold == null) return;

        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        int c2 = ColorUtil.getColorStyle(150) | 0xFF000000;
        float h = WM_H;
        float logo = 14f;
        String brand = "Shaytan";
        float w = 5f + logo + 5f + bold.getWidth(brand) + 9f;

        drawHudGlassPanel(m, x, y, w, h, ROUND_5, customAlpha.get().intValue());

        // логотип клиента (рогатая S) крупно, с мягким свечением цвета темы
        float lx = x + 5f, ly = y + (h - logo) / 2f;
        ctr.Shaytan.util.render.ShaytanLogo.draw(m, lx - 1f, ly - 1f, logo + 2f, 1f, 1f);

        float tx = lx + logo + 5f;
        float ty = y + (h - bold.getHeight()) / 2f;
        bold.renderGradientText(m, brand, tx, ty, ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.2f), ColorUtil.interpolateColor(c2, 0xFFFFFFFF, 0.2f));

        watermarkDrag.setHeight(h);
        watermarkDrag.setWidth(w);
    }

    private static final float PILL_H = 16f;

    /** FPS: мелкая капсула, как у координат (ширина под 3 цифры — капсула не дёргается). */
    private void fpsHud(EventRender2D render2D) {
        var m = render2D.getDrawContext().getMatrices();
        var font = FontUtils.sf_medium[14];
        if (font == null) return;
        float x = fpsDrag.getX();
        float y = fpsDrag.getY();
        String[][] fps = {{"FPS ", String.valueOf(ClientManager.getFps())}};
        float w = Math.max(pillWidth(font, fps), pillWidth(font, new String[][]{{"FPS ", "000"}})) + 13f;
        drawPill(m, font, fps, x, y, w, PILL_H, pillLabelColor(), "monitor");
        fpsDrag.setWidth(w);
        fpsDrag.setHeight(PILL_H);
    }

    /** Ник · пинг · скорость — мелкая капсула, как у координат. */
    private void infoHud(EventRender2D render2D) {
        var m = render2D.getDrawContext().getMatrices();
        var font = FontUtils.sf_medium[14];
        if (font == null) return;
        float x = infoDrag.getX();
        float y = infoDrag.getY();
        String[][] parts = {
                {"", Manager.USER_PROFILE.getName()},
                {"MS ", String.valueOf(ClientManager.getPing())},
                {"BPS ", String.valueOf(ClientManager.getBps(mc.player))}
        };
        float w = pillWidth(font, parts) + 13f;
        drawPill(m, font, parts, x, y, w, PILL_H, pillLabelColor(), "user");
        infoDrag.setWidth(w);
        infoDrag.setHeight(PILL_H);
    }


    /** Координаты: одна капсула X Y Z. */
    private void сoordinates(EventRender2D render2D) {
        var m = render2D.getDrawContext().getMatrices();
        var font = FontUtils.sf_medium[14];
        if (font == null) return;
        float x = coordinateshudDrag.getX();
        float y = coordinateshudDrag.getY();
        String[][] coords = {
                {"X ", String.valueOf((int) mc.player.getX())},
                {"Y ", String.valueOf((int) mc.player.getY())},
                {"Z ", String.valueOf((int) mc.player.getZ())}
        };
        float w = pillWidth(font, coords) + 13f;
        drawPill(m, font, coords, x, y, w, PILL_H, pillLabelColor(), "pin");
        coordinateshudDrag.setWidth(w);
        coordinateshudDrag.setHeight(PILL_H);
    }

    /** TPS сервера: своя капсула. */
    private void tpsHud(EventRender2D render2D) {
        var m = render2D.getDrawContext().getMatrices();
        var font = FontUtils.sf_medium[14];
        if (font == null) return;
        float x = tpsDrag.getX();
        float y = tpsDrag.getY();
        String[][] tps = {{"TPS ", String.valueOf(ClientManager.getTPS())}};
        float w = pillWidth(font, tps) + 13f;
        drawPill(m, font, tps, x, y, w, PILL_H, pillLabelColor(), "pulse");
        tpsDrag.setWidth(w);
        tpsDrag.setHeight(PILL_H);
    }

    private static int pillLabelColor() {
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        return ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.35f);
    }

    /**
     * Новый элемент, который игрок ещё ни разу не двигал, ставим вплотную справа от соседа (как было в общей полоске),
     * а если справа не влезает — под ним. Срабатывает один раз: после этого позиция уже не "по умолчанию" и сохраняется.
     */
    private void placeNear(Dragging drag, Dragging anchor, boolean anchorShown) {
        if (!anchorShown || !drag.isDefaultPosition()) return;
        float dw = drag.getWidth(), dh = drag.getHeight();
        float aw = anchor.getScaledWidth(), ah = anchor.getScaledHeight();
        if (dw <= 0 || aw <= 0) return; // размеры станут известны после первого кадра
        float ax = anchor.getX(), ay = anchor.getY();
        int sw = mc.getWindow().getScaledWidth();
        boolean rightSide = ax + aw / 2f > sw / 2f;
        if (!rightSide && ax + aw + 4f + dw <= sw) {
            drag.setX(ax + aw + 4f);
            drag.setY(ay + (ah - dh) / 2f);
        } else if (rightSide && ax - 4f - dw >= 0) {
            drag.setX(ax - 4f - dw);
            drag.setY(ay + (ah - dh) / 2f);
        } else {
            drag.setX(ax);
            drag.setY(ay + ah + 3f);
        }
    }

    /** То же, но сразу под соседом (TPS под координатами — как раньше стояли две капсулы). */
    private void placeNearBelow(Dragging drag, Dragging anchor, boolean anchorShown) {
        if (!anchorShown || !drag.isDefaultPosition()) return;
        float dw = drag.getWidth(), aw = anchor.getScaledWidth();
        if (dw <= 0 || aw <= 0) return;
        int sw = mc.getWindow().getScaledWidth();
        float ax = anchor.getX();
        // у правого края экрана выравниваем по правой кромке соседа
        drag.setX(ax + aw / 2f > sw / 2f ? ax + aw - dw : ax);
        drag.setY(anchor.getY() + anchor.getScaledHeight() + 3f);
    }

    private float pillWidth(ctr.Shaytan.manager.fontManager.RenderFonts font, String[][] parts) {
        float w = 18f;
        for (int i = 0; i < parts.length; i++) {
            w += font.getWidth(parts[i][0]) + font.getWidth(parts[i][1]) + (i > 0 ? 7f : 0f);
        }
        return w;
    }

    private void drawPill(MatrixStack m, ctr.Shaytan.manager.fontManager.RenderFonts font, String[][] parts, float x, float y, float w, float h, int labelColor) {
        drawPill(m, font, parts, x, y, w, h, labelColor, null);
    }

    private void drawPill(MatrixStack m, ctr.Shaytan.manager.fontManager.RenderFonts font, String[][] parts, float x, float y, float w, float h, int labelColor, String icon) {
        int alpha = customAlpha.get().intValue();
        // капсула: полностью скруглённые края, текст с отступом от закругления
        ctr.Shaytan.util.render.GlassUI.pill(m, x, y, w, h, MathHelper.clamp(Math.min(alpha, 200) / 255f, 0f, 1f), 1f);
        float tx = x + 9f;
        if (icon != null) {
            // в капсуле подложка не влезает
            ctr.Shaytan.util.render.HudIcons.draw(m, icon, tx - 1.5f, y + (h - 9f) / 2f, 9f, 1f, false);
            tx += 11.5f;
        }
        float ty = y + (h - font.getHeight()) / 2f + 0.5f;
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) tx += 7f;
            font.drawLeftAligned(m, parts[i][0], tx, ty, labelColor);
            tx += font.getWidth(parts[i][0]);
            font.drawLeftAligned(m, parts[i][1], tx, ty, 0xFFF2F3F6);
            tx += font.getWidth(parts[i][1]);
        }
    }




    private float arraylistHeightDynamic = 0;
    private float keybindsHeightDynamic = 0;

    private void arrayList(EventRender2D render2D) {
        float posX = arraylistDrag.getX();
        float posY = arraylistDrag.getY();
        int headerHeight = 18;
        int padding = 4;
        int lineHeight = 10;

        var font = FontUtils.sf_bold[15];

        // Фиксированный крупный масштаб ArrayList, без динамического изменения размера
        float scaleFactor = getHudScale();

        List<Function> enabled = new ArrayList<>();
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (!f.state) continue;
            if (f == this || f == Manager.FUNCTION_MANAGER.clickGUI) continue;
            enabled.add(f);
        }

        Set<Function> enabledSet = new HashSet<>(enabled);
        Set<Function> candidates = new HashSet<>(enabled);
        candidates.addAll(arraylistProgress.keySet());

        List<Function> display = new ArrayList<>();
        for (Function f : candidates) {
            if (f == null) continue;
            if (f == this || f == Manager.FUNCTION_MANAGER.clickGUI) continue;

            boolean isEnabled = enabledSet.contains(f);
            float target = isEnabled ? 1f : 0f;
            float prog = arraylistProgress.getOrDefault(f, target);
            prog = MathUtil.fast(prog, target, 12);
            if (Math.abs(prog - target) < 0.001f) prog = target;

            if (!isEnabled && prog <= 0.02f) {
                arraylistProgress.remove(f);
                continue;
            }

            arraylistProgress.put(f, prog);
            display.add(f);
        }

        if (display.isEmpty()) {
            arraylistDrag.setWidth(80);
            arraylistDrag.setHeight(headerHeight);
            return;
        }

        display.sort((a, b) -> Float.compare(font.getWidth(b.name), font.getWidth(a.name)));

        boolean textOnly = arraylistTextOnly.get();

        float maxWidth = 100;
        for (Function f : display) {
            float nameWidth = font.getWidth(f.name);
            float totalWidth = padding * 2 + (textOnly ? 0 : 6) + nameWidth;
            if (totalWidth > maxWidth) maxWidth = totalWidth;
        }

        float listHeightTarget = display.size() * lineHeight;
        arraylistHeightDynamic = MathUtil.fast(arraylistHeightDynamic, listHeightTarget, 15);
        float headerPart = textOnly ? 0 : headerHeight;
        float totalHeight = headerPart + arraylistHeightDynamic;

        int globalAlpha = customAlpha.get().intValue();
        int bodyAlpha = globalAlpha;

        var matrices = render2D.getDrawContext().getMatrices();
        matrices.push();
        matrices.translate(posX, posY, 0);
        matrices.scale(scaleFactor, scaleFactor, 1.0f);
        matrices.translate(-posX, -posY, 0);

        float panelH = headerHeight + arraylistHeightDynamic + 6;
        if (!textOnly && hudStyle.is("Стекло")) {
            if (globalAlpha <= 240 && blur.get()) {
                drawBlur(matrices, posX, posY, maxWidth, panelH, 9, 12, Color.white.getRGB());
            }
            drawHudGlassPanel(matrices, posX, posY, maxWidth, panelH, ROUND_3, globalAlpha);
        } else if (!textOnly && globalAlpha <= 240 && blur.get()) {
            drawBlur(matrices, posX, posY + headerHeight - 1, maxWidth, arraylistHeightDynamic + 6, ROUND_0_3_3_0, 12, Color.white.getRGB());
        }

        if (!textOnly) {
            StyleManager theme = Manager.STYLE_MANAGER;
            Color upColor = new Color(theme.getFirstColor());
            Color downColor = new Color(theme.getSecondColor());

            drawHeader(render2D.getDrawContext().getMatrices(), posX, posY, maxWidth, headerHeight);

            ctr.Shaytan.util.render.HudIcons.draw(render2D.getDrawContext().getMatrices(), "layers", posX + maxWidth - 17, posY + 4.5f, 11, 1f);

            FontUtils.sf_bold[15].drawLeftAligned(render2D.getDrawContext().getMatrices(), "ArrayList", posX + 9, posY + 5f, 0xFFF5F5F7);

            if (!hudStyle.is("Стекло")) {
                int listBgColor = ColorUtil.applyAlpha(0xFF0C0D12, bodyAlpha / 255f);
                drawRoundedRect(render2D.getDrawContext().getMatrices(), posX, posY + headerHeight - 1, maxWidth, arraylistHeightDynamic + 6, ROUND_0_3_3_0, listBgColor);
            }
        }

        float finalWidth = maxWidth * scaleFactor;
        float finalHeight = (totalHeight + 5) * scaleFactor;

        Scissor.push();
        Scissor.setFromComponentCoordinates(posX - 1, posY - 1, finalWidth + 2, finalHeight + 2);

        boolean alignLeft = (posX + (maxWidth * scaleFactor) / 2f) < mc.getWindow().getScaledWidth() / 2f;

        float yOffset = posY + headerPart + padding - 1;
        int index = 0;
        for (Function f : display) {
            String name = f.name;
            float nameWidth = font.getWidth(name);

            float prog = arraylistProgress.getOrDefault(f, 1f);
            float slide = (1f - prog) * 8f;
            float xSlide = alignLeft ? -slide : slide;

            int baseIndex = index * 12;

            int moduleColor = 0;
            if (!textOnly) {
                moduleColor = getArraylistModuleColor(baseIndex);
            }

            int textColor;
            if (arraylistColor.is("Радужный")) {
                textColor = ColorUtil.gradient(6, baseIndex,
                        Color.RED.getRGB(),
                        Color.ORANGE.getRGB(),
                        Color.YELLOW.getRGB(),
                        Color.GREEN.getRGB(),
                        Color.CYAN.getRGB(),
                        Color.BLUE.getRGB());
            } else {
                textColor = ColorUtil.getColorHud(baseIndex);
            }

            textColor = ColorUtil.applyAlpha(textColor, prog);

            if (textOnly) {
                if (alignLeft) {
                    font.drawLeftAligned(render2D.getDrawContext().getMatrices(), name, posX + padding + xSlide, yOffset - 0.3f, textColor);
                } else {
                    float textX = posX + maxWidth - padding - nameWidth + xSlide;
                    font.drawLeftAligned(render2D.getDrawContext().getMatrices(), name, textX, yOffset - 0.3f, textColor);
                }
            } else {
                int rowBg = new Color(255, 255, 255, (int) (18f * prog)).getRGB();
                if (alignLeft) {
                    float rowX = posX + padding + xSlide;
                    float rowW = 1.2f + 4 + nameWidth + 6;
                    float bgX = rowX - 2;
                    float bgW = rowW + 4;
                    float maxBgW = (posX + maxWidth) - bgX;
                    if (maxBgW > 0) bgW = Math.min(bgW, maxBgW);
                    RenderUtil.drawRoundedRect(render2D.getDrawContext().getMatrices(), bgX, yOffset - 1.2f, bgW, 9.6f, 2.5f, rowBg);
                    RenderUtil.drawRoundedRect(render2D.getDrawContext().getMatrices(), rowX, yOffset - 0.5f, 1.2f, 9, ROUND_1_2, ColorUtil.applyAlpha(moduleColor, prog));
                    font.drawLeftAligned(render2D.getDrawContext().getMatrices(), name, rowX + 4, yOffset - 0.3f, textColor);
                } else {
                    float barX = posX + maxWidth - padding - 1.2f + xSlide;
                    float rowW = 1.2f + 4 + nameWidth + 6;
                    float rowX = barX - rowW + 1.2f;
                    float bgX = rowX - 2;
                    float bgW = rowW + 4;
                    float minBgX = posX;
                    float maxBgX = posX + maxWidth;
                    if (bgX < minBgX) {
                        bgW -= (minBgX - bgX);
                        bgX = minBgX;
                    }
                    if (bgX + bgW > maxBgX) {
                        bgW = maxBgX - bgX;
                    }
                    if (bgW > 0) {
                        RenderUtil.drawRoundedRect(render2D.getDrawContext().getMatrices(), bgX, yOffset - 1.2f, bgW, 9.6f, 2.5f, rowBg);
                    }
                    RenderUtil.drawRoundedRect(render2D.getDrawContext().getMatrices(), barX, yOffset - 0.5f, 1.2f, 9, ROUND_1_2, ColorUtil.applyAlpha(moduleColor, prog));
                    float textX = barX - 4 - nameWidth;
                    font.drawLeftAligned(render2D.getDrawContext().getMatrices(), name, textX, yOffset - 0.3f, textColor);
                }
            }

            yOffset += lineHeight;
            index++;
        }

        Scissor.unset();
        Scissor.pop();

        matrices.pop();

        arraylistDrag.setWidth(finalWidth);
        arraylistDrag.setHeight(finalHeight);
    }

    private void keybinds(EventRender2D render2D) {
        float posX = keybindsDrag.getX();
        float posY = keybindsDrag.getY();
        int headerHeight = 18;
        int padding = 5;
        int lineHeight = 12;
        int index = 0;

        var matrices = render2D.getDrawContext().getMatrices();
        var font = FontUtils.sf_medium[13];

        int alpha = customAlpha.get().intValue();

        float maxWidth = 100;

        for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f.bind != 0 && f.state) {
                String bindKey = getShortKey(ClientManager.getKey(f.bind));
                float nameWidth = font.getWidth(f.name);
                float bindWidth = font.getWidth(bindKey);
                float totalWidth = padding * 2 + nameWidth + 14 + bindWidth;
                if (totalWidth > maxWidth) maxWidth = totalWidth;
            }
            for (Setting setting : f.getSettings()) {
                if (setting instanceof BindBooleanSetting bindSetting && bindSetting.isVisible() && bindSetting.getBindKey() != 0 && bindSetting.get()) {
                    String bindKey = getShortKey(ClientManager.getKey(bindSetting.getBindKey()));
                    float nameWidth = font.getWidth(bindSetting.getName());
                    float bindWidth = font.getWidth(bindKey);
                    float totalWidth = padding * 2 + nameWidth + 14 + bindWidth;
                    if (totalWidth > maxWidth) maxWidth = totalWidth;
                }
            }
        }

        float listHeightTarget = activeModules * lineHeight;
        keybindsHeightDynamic = MathUtil.fast(keybindsHeightDynamic, listHeightTarget, 15);
        float totalHeight = headerHeight + keybindsHeightDynamic;

        float animatedWidth = MathUtil.fast(keybindsDrag.getWidth(), maxWidth, 15);

        float panelH = headerHeight + keybindsHeightDynamic + 6;
        if (hudStyle.is("Стекло")) {
            if (alpha <= 240 && blur.get()) {
                drawBlur(matrices, posX, posY, animatedWidth, panelH, 9, 12, Color.white.getRGB());
            }
            drawHudGlassPanel(matrices, posX, posY, animatedWidth, panelH, ROUND_3, alpha);
        } else {
            if (alpha <= 240) {
                if (blur.get()) {
                    drawBlur(matrices, posX, posY + headerHeight - 1, animatedWidth, keybindsHeightDynamic + 6, ROUND_0_3_3_0, 12, Color.white.getRGB());
                }
            }
        }

        StyleManager theme = Manager.STYLE_MANAGER;
        Color upColor = new Color(theme.getFirstColor());
        Color downColor = new Color(theme.getSecondColor());

        drawHeader(matrices, posX, posY, animatedWidth, headerHeight);

        ctr.Shaytan.util.render.HudIcons.draw(matrices, "keybinds", posX + animatedWidth - 17, posY + 4.5f, 11, 1f);

        FontUtils.sf_bold[15].drawLeftAligned(matrices, "KeyBinds", posX + 9, posY + 5f, 0xFFF5F5F7);

        if (!hudStyle.is("Стекло")) {
            drawRoundedRect(matrices, posX, posY + headerHeight - 1, animatedWidth, keybindsHeightDynamic + 6, ROUND_0_3_3_0, ColorUtil.applyAlpha(0xFF0C0D12, alpha / 255f));
        }

        Scissor.push();
        Scissor.setFromComponentCoordinates(posX, posY, animatedWidth, headerHeight + keybindsHeightDynamic + padding / 2.0F + 5);

        float yOffset = posY + headerHeight + padding - 1;
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f.bind != 0 && f.state) {
                String bindKey = getShortKey(ClientManager.getKey(f.bind));
                float bindWidth = font.getWidth(bindKey);

                font.drawLeftAligned(matrices, f.name, posX + padding + 2, yOffset, -1);

                drawChip(matrices, posX + animatedWidth - bindWidth - padding - 6, yOffset - 1f, bindWidth + 8, 10);

                font.drawLeftAligned(matrices, bindKey, posX + animatedWidth - bindWidth - padding - 2, yOffset - 0.3f, -1);

                yOffset += lineHeight;
                index++;
            }

            for (Setting setting : f.getSettings()) {
                if (setting instanceof BindBooleanSetting bindSetting && bindSetting.isVisible() && bindSetting.getBindKey() != 0 && bindSetting.get()) {
                    String bindKey = getShortKey(ClientManager.getKey(bindSetting.getBindKey()));
                    float bindWidth = font.getWidth(bindKey);

                    font.drawLeftAligned(matrices, bindSetting.getName(), posX + padding + 2, yOffset, -1);

                    drawChip(matrices, posX + animatedWidth - bindWidth - padding - 6, yOffset - 1f, bindWidth + 8, 10);

                    font.drawLeftAligned(matrices, bindKey, posX + animatedWidth - bindWidth - padding - 2, yOffset - 0.3f, -1);

                    yOffset += lineHeight;
                    index++;
                }
            }
        }

        Scissor.unset();
        Scissor.pop();

        activeModules = index;
        keybindsDrag.setWidth(animatedWidth);
        keybindsDrag.setHeight(totalHeight + 5);
    }


    private String getShortKey(String key) {
        if (key == null) return "";
        String bindText = key.toUpperCase();
        return bindText.length() > 6 ? bindText.substring(0, 6) + "…" : bindText;
    }

    private int getArraylistModuleColor(int index) {
        int alpha = customAlpha.get().intValue();

        if (arraylistColor.is("Радужный")) {
            int rainbow = ColorUtil.gradient(6, index,
                    Color.RED.getRGB(),
                    Color.ORANGE.getRGB(),
                    Color.YELLOW.getRGB(),
                    Color.GREEN.getRGB(),
                    Color.CYAN.getRGB(),
                    Color.BLUE.getRGB());
            return ColorUtil.reAlphaInt(rainbow, alpha);
        } else {
            return ColorUtil.getColorHud(index, alpha);
        }
    }


    /** Существо под прицелом: сначала ванильная цель, затем свой луч на настраиваемую дальность. */
    private LivingEntity findAimedEntity() {
        if (mc.player == null || mc.world == null) return null;
        if (mc.crosshairTarget instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity living && living.isAlive()) {
            return living;
        }
        try {
            double range = hoverRange.get().doubleValue();
            float yaw = mc.player.getYaw();
            float pitch = mc.player.getPitch();
            EntityHitResult hit = ctr.Shaytan.util.math.RayTraceUtil.rayCastEntity(range, yaw, pitch,
                    e -> e instanceof LivingEntity && e != mc.player && !e.isSpectator() && e.isAlive()
                            && !(e instanceof net.minecraft.entity.decoration.ArmorStandEntity));
            if (hit == null || !(hit.getEntity() instanceof LivingEntity living)) return null;

            net.minecraft.util.math.Vec3d eye = mc.player.getCameraPosVec(1.0F);
            net.minecraft.util.hit.BlockHitResult block = ctr.Shaytan.util.math.RayTraceUtil.rayCast(range, yaw, pitch, false);
            if (block != null && block.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK
                    && block.getPos().squaredDistanceTo(eye) < hit.getPos().squaredDistanceTo(eye)) {
                return null; // цель за стеной
            }
            return living;
        } catch (Exception ignored) {
            return null;
        }
    }

    public LivingEntity getTarget(LivingEntity nullTarget) {
        LivingEntity target = nullTarget;

        LivingEntity aimed = visibleCrosshair.get() ? findAimedEntity() : null;
        if (aimed != null) {
            target = aimed;
            tHudAnimation.setDirection(Direction.AxisDirection.POSITIVE);
        }
        else if (mc.currentScreen instanceof ChatScreen) {
            target = mc.player;
            tHudAnimation.setDirection(Direction.AxisDirection.POSITIVE);
        }
        else {
            tHudAnimation.setDirection(Direction.AxisDirection.NEGATIVE);
        }

        return target;
    }

    private String repairString(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (char c : input.toCharArray()) {
            if (c >= 65281 && c <= 65374) {
                sb.append((char) (c - 65248));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @Override
    public void onDisable() {
        staffPlayers.clear();
        addedPlayers.clear();
    }
    public class StaffPlayer {
        @Getter
        private final String name;
        @Getter
        private final Text prefix;
        @Getter
        private Status status;
        @Getter
        private final long joinTime;
        @Getter
        private GameMode gameMode;
        @Getter
        private boolean isOnPlayerList;
        @Getter
        private final java.util.UUID uuid;

        public StaffPlayer(String name, Text prefix, @Nullable java.util.UUID uuid) {
            this.name = name;
            this.prefix = prefix;
            this.uuid = uuid;
            this.joinTime = System.currentTimeMillis();
            updateStatus();
        }

        public void updateStatus() {
            if (mc == null || mc.world == null || mc.getNetworkHandler() == null) {
                this.status = Status.VANISHED;
                this.isOnPlayerList = false;
                this.gameMode = null;
                return;
            }

            PlayerListEntry entry = null;
            if (this.uuid != null) {
                for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
                    if (this.uuid.equals(e.getProfile().getId())) {
                        entry = e;
                        break;
                    }
                }
            } else {
                for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
                    if (e.getProfile() != null && e.getProfile().getName() != null && e.getProfile().getName().equalsIgnoreCase(this.name)) {
                        entry = e;
                        break;
                    }
                }
            }

            this.isOnPlayerList = (entry != null);
            this.gameMode = (entry != null) ? entry.getGameMode() : null;

            boolean entityLoaded = false;
            if (entry != null) {
                var loaded = mc.world.getPlayerByUuid(entry.getProfile().getId());
                entityLoaded = (loaded != null);
            }

            if (!this.isOnPlayerList) {
                this.status = Status.VANISHED;
            } else if (this.gameMode == GameMode.SPECTATOR) {
                this.status = Status.SPEC;
            } else if (entityLoaded) {
                this.status = Status.NEAR;
            } else {
                this.status = Status.NONE;
            }
        }

        public enum Status {
            NONE("§2[ON]"),
            NEAR("§6[N]"),
            SPEC("§e[GM3]"),
            VANISHED("§c[V]");

            @Getter
            final String string;

            Status(String string) {
                this.string = string;
            }
        }
    }

    private String processName(String original) {
        if (original.length() > 12 || original.matches(".*\\d.*")) {
            return original.substring(0, Math.min(9, original.length())) + "...";
        }
        return original;
    }

    private int getStatusColor(StaffPlayer.Status status) {
        switch(status) {
            case NEAR: return Color.ORANGE.getRGB();
            case SPEC: return Color.YELLOW.getRGB();
            case VANISHED: return Color.RED.getRGB();
            default: return Color.GREEN.getRGB();
        }
    }
    private String formatCooldownTime(float seconds) {
        int totalSeconds = (int) Math.floor(seconds);
        int minutes = totalSeconds / 60;
        int secs = totalSeconds % 60;

        if (minutes > 0) {
            if (secs > 0) {
                return String.format("%dм %02dс", minutes, secs);
            } else {
                return String.format("%dм", minutes);
            }
        } else {
            return String.format("%dс", secs);
        }
    }
}