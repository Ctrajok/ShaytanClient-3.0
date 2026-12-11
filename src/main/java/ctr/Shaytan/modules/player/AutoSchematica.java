package ctr.Shaytan.modules.player;

import ctr.Shaytan.ShaytanClient;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.move.EventMotion;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.dragManager.Dragging;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.player.schematica.PlacementPlanner;
import ctr.Shaytan.modules.player.schematica.Schematic;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.GlassUI;
import ctr.Shaytan.util.render.Render3DUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.vector.VectorUtil;
import net.minecraft.block.*;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.ComparatorMode;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AutoSchematica — постройки по схемам.
 *
 *  1. В одиночном мире выделяешь область топором (.schem wand) и сохраняешь (.schem save имя). Вместе с
 *     блоками запоминаются мобы внутри области — потом подскажем, кого и куда привести, чтобы схема
 *     заработала (жители в ферме, зомби в фабрике и т.д.).
 *  2. На сервере загружаешь (.schem load имя) — схема ставится от твоих ног; .schem rotate / mirror / move.
 *     Поддерживаются свои схемы, ванильные структуры .nbt, Litematica (.litematic) и WorldEdit (.schem).
 *  3. В мире видна проекция: полупрозрачные блоки там, где их не хватает, красным — чужой блок, жёлтым —
 *     блок есть, но повёрнут не так. Справа — список ресурсов: сколько нужно, сколько есть с собой.
 *  4. Постройка:
 *       ПКМ  — наводишься на призрачный блок и жмёшь ПКМ: нужный предмет берётся сам и ставится сразу с
 *              правильным поворотом (наблюдатели, поршни, раздатчики, ступеньки, плиты, люки...);
 *       Авто — модуль сам ставит недостающие блоки в радиусе досягаемости, снизу вверх.
 *     Повторители, компараторы и нотные блоки после установки сами докручиваются до нужного значения.
 */
@FunctionAnnotation(name = "AutoSchematica", desc = "Схемы построек: сохранить, показать проекцию и построить", type = Type.Player,
        keywords = {"схема", "схематика", "litematica", "schematic", "постройка", "проекция", "ферма", "строитель"})
public class AutoSchematica extends Function {

    private final ModeSetting build = new ModeSetting("Постройка", "ПКМ", "Только проекция", "ПКМ", "Авто");
    private final SliderSetting perTick = new SliderSetting("Блоков за тик", 1, 1, 4, 1, () -> build.is("Авто"));
    private final SliderSetting delay = new SliderSetting("Пауза между блоками, тиков", 1, 0, 10, 1, () -> !build.is("Только проекция"));
    private final BooleanSetting fromInventory = new BooleanSetting("Брать из инвентаря", true, "Нужный блок сам переносится в хотбар", () -> !build.is("Только проекция"));
    private final BooleanSetting fixStates = new BooleanSetting("Настраивать механизмы", true, "Задержка повторителей, режим компараторов, ноты нотных блоков");
    private final ModeSetting layers = new ModeSetting("Показывать", "Всё", "Всё", "Нижний слой", "До уровня глаз");
    private final SliderSetting radius = new SliderSetting("Радиус проекции", 32, 8, 96, 1);
    private final SliderSetting ghostAlpha = new SliderSetting("Прозрачность проекции", 0.6f, 0.15f, 0.9f, 0.05f);
    private final BooleanSetting ghostOutline = new BooleanSetting("Контур блоков", true, "Тонкая рамка вокруг недостающих блоков — их видно издалека");
    private final BooleanSetting skipGround = new BooleanSetting("Не требовать грунт", true,
            "Земля, дёрн, камень, песок, незерак из схемы не подсвечиваются: если там уже есть любой твёрдый блок или это нижний слой схемы");
    private final BooleanSetting mobHints = new BooleanSetting("Подсказки мобов", true, "Куда привести мобов, чтобы схема заработала");
    private final BooleanSetting materials = new BooleanSetting("Список ресурсов", true);
    private final BooleanSetting fixWrong = new BooleanSetting("Исправлять поворот", true,
            "Авто: если поставленный блок встал не той стороной — сломать и поставить заново (до 2 раз)", () -> build.is("Авто"));
    private final BooleanSetting autoFinish = new BooleanSetting("Убрать после постройки", true,
            "Схема построена на 100% — проекция исчезает, модуль выключается");
    private final BooleanSetting giveWand = new BooleanSetting("Топор выделения", true,
            "При включении без схемы — в руку клиентский топор (сервер его не видит): ЛКМ/ПКМ — углы области");

    public final Dragging panelDrag = ShaytanClient.getInstance().createDrag(this, "Schematica", 10, 260);

    // ---- общее состояние (команда .schem работает и при выключенном модуле)
    public static Schematic schematic;
    public static BlockPos origin;
    public static BlockPos pos1, pos2;

    public static Path folder() {
        return mc.runDirectory.toPath().resolve("ShaytanClient").resolve("schematics");
    }

    /** Папка Litematica / WorldEdit — оттуда тоже можно грузить. */
    public static Path litematicaFolder() {
        return mc.runDirectory.toPath().resolve("schematics");
    }

    // ---- результаты обхода схемы (раз в 10 тиков)
    private record Ghost(BlockPos pos, BlockState want, int status) { // 0 — нет блока, 1 — чужой блок, 2 — не тот поворот/настройка
    }

    private final List<Ghost> visible = new ArrayList<>();
    private final Map<Item, Integer> need = new LinkedHashMap<>();
    private int total = 0, done = 0;
    private int scanTicks = 0;
    private int lowestY = Integer.MIN_VALUE;
    private int waitTicks = 0;
    private long lastNoItemMsg = 0L;
    private Ghost nextGhost = null;

    public AutoSchematica() {
        addSettings(build, perTick, delay, fromInventory, fixStates, fixWrong, layers, radius, ghostAlpha, ghostOutline, skipGround, mobHints, materials, autoFinish, giveWand);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        scanTicks = 0;
        incompleteSeen = false;
        if (schematic == null) {
            if (giveWand.get() && mc.player != null && ctr.Shaytan.modules.player.schematica.SelectionWand.give()) {
                ClientManager.message("§7AutoSchematica: в руке §fтопор выделения§7 (виден только тебе) — §fЛКМ§7 точка 1, §fПКМ§7 точка 2, потом §f.schem save <имя>§7. Или загрузи схему: §f.schem load <имя>");
            } else {
                ClientManager.message("§7AutoSchematica: загрузи схему — §f.schem load <имя>§7, или выдели область (§f.schem wand§7) и сохрани: §f.schem save <имя>");
            }
        }
    }

    @Override
    protected void onDisable() {
        ctr.Shaytan.modules.player.schematica.SelectionWand.take();
        stopFixing();
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            ctr.Shaytan.modules.player.schematica.SelectionWand.tick();
            if (--scanTicks <= 0) {
                scanTicks = 10;
                scan();
            }
            if (waitTicks > 0) waitTicks--;
        } else if (event instanceof EventMotion motion) {
            if (build.is("Авто") && schematic != null && origin != null) autoBuild(motion);
        } else if (event instanceof EventRender3D e) {
            render3D(e);
        } else if (event instanceof EventRender2D e) {
            render2D(e);
        }
    }

    // =====================================================================================
    // Обход схемы
    // =====================================================================================

    private void scan() {
        visible.clear();
        need.clear();
        total = done = 0;
        lowestY = Integer.MIN_VALUE;
        if (schematic == null || origin == null) return;
        double r = radius.get().doubleValue();
        double r2 = r * r;
        Vec3d eye = mc.player.getEyePos();
        int lowest = Integer.MAX_VALUE;
        List<Ghost> near = new ArrayList<>();
        indexSchematic();
        for (Schematic.Entry e : schematic.blocks) {
            BlockPos p = e.pos(origin);
            BlockState want = e.state();
            Item item = Schematic.itemFor(want);
            if (item == null) continue; // верх двери, голова кровати и т.п. ставятся сами
            BlockState have = mc.world.getBlockState(p);
            if (skipGround(e, have)) continue; // грунт: не подсвечиваем и не считаем
            total++;
            int status = status(have, want);
            if (status < 0) {
                done++;
                continue;
            }
            if (status == 0) {
                int count = Schematic.itemCount(want);
                if (want.contains(Properties.SLAB_TYPE) && want.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                        && have.getBlock() == want.getBlock()) count = 1;
                need.merge(item, count, Integer::sum);
                lowest = Math.min(lowest, p.getY());
            }
            if (Vec3d.ofCenter(p).squaredDistanceTo(eye) <= r2) near.add(new Ghost(p, want, status));
        }
        lowestY = lowest == Integer.MAX_VALUE ? Integer.MIN_VALUE : lowest;
        // вагонетки: каждая недостающая — в список ресурсов
        for (Schematic.MobHint mh : schematic.mobs) {
            Item cart = Schematic.cartItem(mh.type());
            if (cart == null) continue;
            total++;
            if (mobPresent(mh, schematic.mobPos(mh, origin))) done++;
            else need.merge(cart, 1, Integer::sum);
        }
        // постройка закончена: всё на месте — убираем проекцию и выключаемся
        if (total > 0 && done < total) incompleteSeen = true;
        if (autoFinish.get() && incompleteSeen && total > 0 && done >= total) {
            finish();
            return;
        }
        // ближние — первыми; рисуем не больше 4000 призраков
        near.sort(Comparator.comparingDouble(g -> Vec3d.ofCenter(g.pos).squaredDistanceTo(eye)));
        for (Ghost g : near) {
            if (!layerVisible(g.pos)) continue;
            visible.add(g);
            if (visible.size() >= 4000) break;
        }
    }

    /** Схема достроена: сообщение, проекция и список ресурсов убираются, модуль выключается. */
    private void finish() {
        String name = schematic != null ? schematic.name : "";
        ClientManager.message("§aСхема §f" + name + "§a построена полностью — проекция убрана");
        ctr.Shaytan.manager.Manager.NOTIFICATION_MANAGER.add(ctr.Shaytan.manager.notificationManager.NotificationType.SUCCESS,
                "AutoSchematica", "Схема «" + name + "» построена", 3);
        schematic = null;
        origin = null;
        visible.clear();
        need.clear();
        total = done = 0;
        incompleteSeen = false;
        placedByUs.clear();
        setState(false);
    }

    // ---- грунт: земля/дёрн/камень из схемы не требуем
    private Schematic indexed = null;
    private final Map<Long, BlockState> byRel = new HashMap<>();
    private int minRelY = 0;

    private void indexSchematic() {
        if (indexed == schematic) return;
        indexed = schematic;
        byRel.clear();
        minRelY = Integer.MAX_VALUE;
        for (Schematic.Entry e : schematic.blocks) {
            byRel.put(BlockPos.asLong(e.x(), e.y(), e.z()), e.state());
            minRelY = Math.min(minRelY, e.y());
        }
        if (minRelY == Integer.MAX_VALUE) minRelY = 0;
    }

    /**
     * Блок схемы — природный грунт, и требовать его не надо: на месте уже стоит любой твёрдый блок
     * (дёрн вместо земли, камень вместо земли — сойдёт) или это самый низ схемы (пол, снятый вместе с постройкой).
     * Под кактусом, тростником, посевами, саженцами, адским наростом и пузырьковой колонной грунт нужен именно такой.
     */
    private boolean skipGround(Schematic.Entry e, BlockState have) {
        if (!skipGround.get() || !isGround(e.state())) return false;
        BlockState above = byRel.get(BlockPos.asLong(e.x(), e.y() + 1, e.z()));
        if (above != null && needsSoil(above)) return false;
        if (isGround(have) || have.isOpaqueFullCube()) return true;
        return e.y() <= minRelY + 1;
    }

    private static boolean isGround(BlockState s) {
        Block b = s.getBlock();
        return s.isIn(net.minecraft.registry.tag.BlockTags.DIRT) || s.isIn(net.minecraft.registry.tag.BlockTags.SAND)
                || s.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_OVERWORLD) || s.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_NETHER)
                || s.isIn(net.minecraft.registry.tag.BlockTags.NYLIUM)
                || b == Blocks.GRAVEL || b == Blocks.CLAY || b == Blocks.SOUL_SAND || b == Blocks.SOUL_SOIL || b == Blocks.END_STONE
                || b == Blocks.CALCITE || b == Blocks.SNOW_BLOCK || b == Blocks.DIRT_PATH;
    }

    /** Растения/механизмы, которым нужен конкретный блок под ними. */
    private static boolean needsSoil(BlockState s) {
        Block b = s.getBlock();
        return b instanceof CropBlock || b instanceof SaplingBlock || b instanceof CactusBlock || b instanceof SugarCaneBlock
                || b instanceof NetherWartBlock || b instanceof BambooBlock || b instanceof BambooShootBlock || b instanceof BubbleColumnBlock
                || b instanceof MushroomPlantBlock || b instanceof SweetBerryBushBlock || b instanceof AzaleaBlock
                || b instanceof StemBlock || b instanceof AttachedStemBlock;
    }

    /** -1 — готово, 0 — блока нет, 1 — стоит чужой блок, 2 — блок свой, но повёрнут/настроен не так. */
    private int status(BlockState have, BlockState want) {
        if (have.getBlock() != want.getBlock()) {
            return have.isAir() || have.isReplaceable() ? 0 : 1;
        }
        if (want.contains(Properties.SLAB_TYPE) && have.contains(Properties.SLAB_TYPE)
                && want.get(Properties.SLAB_TYPE) == SlabType.DOUBLE && have.get(Properties.SLAB_TYPE) != SlabType.DOUBLE) {
            return 0; // нужна вторая половинка
        }
        if (!PlacementPlanner.orientationMatches(have, want)) return 2;
        if (fixStates.get() && needsTuning(have, want) > 0) return 2;
        return -1;
    }

    /** Сколько ПКМ нужно, чтобы докрутить механизм (повторитель, компаратор, нотный блок). */
    private static int needsTuning(BlockState have, BlockState want) {
        if (have.contains(Properties.DELAY) && want.contains(Properties.DELAY)) {
            return Math.floorMod(want.get(Properties.DELAY) - have.get(Properties.DELAY), 4);
        }
        if (have.contains(Properties.COMPARATOR_MODE) && want.contains(Properties.COMPARATOR_MODE)) {
            return have.get(Properties.COMPARATOR_MODE) == want.get(Properties.COMPARATOR_MODE) ? 0 : 1;
        }
        if (have.contains(Properties.NOTE) && want.contains(Properties.NOTE) && have.getBlock() == want.getBlock()) {
            return Math.floorMod(want.get(Properties.NOTE) - have.get(Properties.NOTE), 25);
        }
        return 0;
    }

    private boolean layerVisible(BlockPos p) {
        if (layers.is("Нижний слой")) return lowestY == Integer.MIN_VALUE || p.getY() <= lowestY;
        if (layers.is("До уровня глаз")) return p.getY() <= Math.floor(mc.player.getEyeY());
        return true;
    }

    // =====================================================================================
    // Постройка
    // =====================================================================================

    private void autoBuild(EventMotion motion) {
        if (waitTicks > 0 || mc.currentScreen != null || mc.interactionManager == null) return;
        if (mc.player.isSpectator()) return;
        Vec3d eye = mc.player.getEyePos();
        double reach = PlacementPlanner.REACH;
        // кандидаты: в досягаемости, снизу вверх, ближние первыми
        List<Ghost> cand = new ArrayList<>();
        for (Ghost g : visible) {
            if (g.status == 1) continue;
            if (Vec3d.ofCenter(g.pos).squaredDistanceTo(eye) > (reach + 0.5) * (reach + 0.5)) continue;
            cand.add(g);
        }
        cand.sort(Comparator.<Ghost>comparingInt(g -> g.pos.getY()).thenComparingDouble(g -> Vec3d.ofCenter(g.pos).squaredDistanceTo(eye)));
        // ломаем свой блок, вставший не той стороной, — пока он не сломан, другие не ставим (один инструмент в руке)
        if (fixing != null || cand.isEmpty() || cand.stream().noneMatch(g -> g.status == 0)) {
            if (fixWrongTick(motion)) return;
        }
        int placed = 0, limit = perTick.get().intValue();
        for (Ghost g : cand) {
            if (placed >= limit) break;
            if (act(g, motion)) placed++;
        }
        if (placed == 0 && placeCart(motion)) placed++;
        if (placed > 0) {
            waitTicks = delay.get().intValue();
            scanTicks = Math.min(scanTicks, 2); // быстрее обновить список
        }
    }

    // ---- исправление блоков, вставших не той стороной (только тех, что поставили мы сами)
    private final Map<BlockPos, Integer> placedByUs = new HashMap<>();
    private BlockPos fixing = null;
    private int fixTicks = 0;
    private boolean incompleteSeen = false;

    private boolean fixWrongTick(EventMotion motion) {
        if (!fixWrong.get()) return false;
        Vec3d eye = mc.player.getEyePos();
        double reach = PlacementPlanner.REACH;
        if (fixing != null) {
            BlockState st = mc.world.getBlockState(fixing);
            if (st.isAir() || st.isReplaceable()) {
                fixing = null; // сломан — в следующем тике встанет заново, уже правильно
                fixTicks = 0;
                scanTicks = Math.min(scanTicks, 1);
                return false;
            }
            if (++fixTicks > 200 || eye.squaredDistanceTo(Vec3d.ofCenter(fixing)) > reach * reach) {
                placedByUs.put(fixing, 99); // не ломается — оставляем как есть
                stopFixing();
                return false;
            }
            breakSilently(fixing, motion);
            return true;
        }
        for (Ghost g : visible) {
            if (g.status != 2) continue;
            BlockState have = mc.world.getBlockState(g.pos);
            if (PlacementPlanner.orientationMatches(have, g.want)) continue; // это не поворот, а настройка механизма
            Integer tries = placedByUs.get(g.pos);
            if (tries == null || tries >= 2) continue; // чужие блоки не трогаем, и не больше двух попыток
            if (eye.squaredDistanceTo(Vec3d.ofCenter(g.pos)) > reach * reach) continue;
            if (have.getHardness(mc.world, g.pos) < 0) continue;
            fixing = g.pos;
            fixTicks = 0;
            placedByUs.put(g.pos, tries + 1);
            breakSilently(fixing, motion);
            return true;
        }
        return false;
    }

    private void breakSilently(BlockPos pos, EventMotion motion) {
        BlockState st = mc.world.getBlockState(pos);
        ctr.Shaytan.util.bot.BotMover.selectTool(st);
        Vec3d eye = mc.player.getEyePos();
        Vec3d c = Vec3d.ofCenter(pos);
        float[] rot = PlacementPlanner.lookAt(eye, c);
        motion.setYaw(rot[0]);
        motion.setPitch(rot[1]);
        Direction face = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
        mc.interactionManager.updateBlockBreakingProgress(pos, face);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private void stopFixing() {
        if (fixing != null && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
        fixing = null;
        fixTicks = 0;
    }

    /**
     * ПКМ в режиме "ПКМ": если смотришь на недостающий блок схемы (или на грань, к которой он примыкает) —
     * ставим именно его, с правильным поворотом. Возвращает true, если ванильный ПКМ надо отменить.
     */
    public boolean onUseKey() {
        if (!state || !build.is("ПКМ") || schematic == null || origin == null || mc.player == null || mc.world == null) return false;
        Ghost g = aimedGhost();
        if (g == null) return false;
        if (waitTicks > 0) return true;
        if (act(g, null)) {
            waitTicks = Math.max(1, delay.get().intValue());
            scanTicks = Math.min(scanTicks, 2);
        }
        return true;
    }

    /** Призрачный блок под прицелом: сначала клетка рядом с гранью, в которую смотрим, потом — первый призрак на луче. */
    private Ghost aimedGhost() {
        Map<BlockPos, Ghost> byPos = new HashMap<>();
        for (Ghost g : visible) if (g.status != 1) byPos.put(g.pos, g);
        if (byPos.isEmpty()) return null;
        HitResult hr = mc.crosshairTarget;
        double maxDist = PlacementPlanner.REACH;
        if (hr instanceof BlockHitResult bh && hr.getType() == HitResult.Type.BLOCK) {
            Ghost here = byPos.get(bh.getBlockPos());
            if (here != null && here.status == 2) return here; // свой блок не так повёрнут/настроен
            Ghost g = byPos.get(bh.getBlockPos().offset(bh.getSide()));
            if (g != null) return g;
            maxDist = Math.min(maxDist, mc.player.getEyePos().distanceTo(bh.getPos()));
        }
        // идём по лучу взгляда клетками
        Vec3d eye = mc.player.getEyePos();
        Vec3d dir = mc.player.getRotationVec(1f);
        BlockPos last = null;
        for (double t = 0; t <= maxDist; t += 0.05) {
            BlockPos p = BlockPos.ofFloored(eye.add(dir.multiply(t)));
            if (p.equals(last)) continue;
            last = p;
            Ghost g = byPos.get(p);
            if (g != null) return g;
        }
        return null;
    }

    /** Поставить блок (или докрутить механизм). */
    private boolean act(Ghost g, EventMotion motion) {
        BlockState have = mc.world.getBlockState(g.pos);
        if (g.status == 2 || have.getBlock() == g.want.getBlock() && PlacementPlanner.orientationMatches(have, g.want)
                && !(g.want.contains(Properties.SLAB_TYPE) && g.want.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                && have.contains(Properties.SLAB_TYPE) && have.get(Properties.SLAB_TYPE) != SlabType.DOUBLE)) {
            return tune(g, have, motion);
        }
        if (!have.isAir() && !have.isReplaceable() && !(g.want.contains(Properties.SLAB_TYPE) && have.getBlock() == g.want.getBlock())) {
            return false;
        }
        Item item = Schematic.itemFor(g.want);
        if (item == null) return false;
        int slot = ensureInHotbar(item);
        if (slot < 0) {
            long now = System.currentTimeMillis();
            if (motion == null && now - lastNoItemMsg > 1500) {
                lastNoItemMsg = now;
                ClientManager.message("§cAutoSchematica: нет предмета — §f" + item.getName().getString());
            }
            return false;
        }
        // для двойной плиты сначала ставим нижнюю половинку
        BlockState want = g.want;
        if (want.contains(Properties.SLAB_TYPE) && want.get(Properties.SLAB_TYPE) == SlabType.DOUBLE && have.getBlock() != want.getBlock()) {
            want = want.with(Properties.SLAB_TYPE, SlabType.BOTTOM);
        }
        // нельзя ставить в себя/моба
        if (!mc.world.canPlace(want, g.pos, net.minecraft.block.ShapeContext.absent())) return false;

        int prev = mc.player.getInventory().selectedSlot;
        mc.player.getInventory().selectedSlot = slot;
        ItemStack stack = mc.player.getInventory().getStack(slot);
        PlacementPlanner.Plan plan = PlacementPlanner.find(mc.player, mc.world, g.pos, want, stack);
        if (plan == null) {
            mc.player.getInventory().selectedSlot = prev;
            return false;
        }
        boolean ok = click(plan.hit(), plan.yaw(), plan.pitch(), motion);
        if (motion != null) mc.player.getInventory().selectedSlot = prev; // в авто-режиме возвращаем слот
        if (ok) placedByUs.putIfAbsent(g.pos.toImmutable(), 0);
        return ok;
    }

    /** Докрутка повторителя/компаратора/нотного блока одним ПКМ (за раз — один клик). */
    private boolean tune(Ghost g, BlockState have, EventMotion motion) {
        if (!fixStates.get() || needsTuning(have, g.want) <= 0) return false;
        Vec3d eye = mc.player.getEyePos();
        Vec3d hitPos = Vec3d.ofCenter(g.pos).add(0, 0.4, 0);
        if (eye.squaredDistanceTo(hitPos) > PlacementPlanner.REACH * PlacementPlanner.REACH) return false;
        float[] rot = PlacementPlanner.lookAt(eye, hitPos);
        return click(new BlockHitResult(hitPos, Direction.UP, g.pos, false), rot[0], rot[1], motion);
    }

    /**
     * Клик с поворотом: сначала серверу уходит нужный взгляд (от него зависит, куда "посмотрит" блок),
     * потом сам клик; на время клика тот же взгляд у клиентского игрока — чтобы предсказание совпало с сервером.
     */
    private boolean click(BlockHitResult hit, float yaw, float pitch, EventMotion motion) {
        float oy = mc.player.getYaw(), op = mc.player.getPitch();
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(yaw, pitch, mc.player.isOnGround(), mc.player.horizontalCollision));
        if (motion != null) {
            motion.setYaw(yaw);
            motion.setPitch(pitch);
        }
        mc.player.setYaw(yaw);
        mc.player.setPitch(pitch);
        ActionResult r;
        try {
            r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        } finally {
            mc.player.setYaw(oy);
            mc.player.setPitch(op);
        }
        if (motion == null) {
            // ПКМ: следующий пакет движения вернёт настоящий взгляд — сервер не увидит "залипшего" поворота
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(oy, op, mc.player.isOnGround(), mc.player.horizontalCollision));
        }
        if (r.isAccepted()) {
            mc.player.swingHand(Hand.MAIN_HAND);
            return true;
        }
        return false;
    }

    /** Слот хотбара с предметом; если его нет в хотбаре — переносим из инвентаря. -1 — предмета нет. */
    private int ensureInHotbar(Item item) {
        var inv = mc.player.getInventory();
        if (inv.getStack(inv.selectedSlot).isOf(item)) return inv.selectedSlot;
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isOf(item)) return i;
        if (!fromInventory.get()) return -1;
        for (int i = 9; i < 36; i++) {
            if (!inv.getStack(i).isOf(item)) continue;
            // свободный слот хотбара, иначе — текущий
            int target = inv.selectedSlot;
            for (int h = 0; h < 9; h++) {
                if (inv.getStack(h).isEmpty()) {
                    target = h;
                    break;
                }
            }
            mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, target, SlotActionType.SWAP, mc.player);
            return target;
        }
        return -1;
    }

    // =====================================================================================
    // Отрисовка в мире
    // =====================================================================================

    private static BufferAllocator allocator;
    private static VertexConsumerProvider.Immediate immediate;

    private void render3D(EventRender3D e) {
        MatrixStack ms = e.getMatrixStack();
        // событие приходит дважды за кадр; рисуем в "мировой" матрице (с переносом на камеру)
        Matrix4f pm = ms.peek().getPositionMatrix();
        if (Math.abs(pm.m30()) + Math.abs(pm.m31()) + Math.abs(pm.m32()) < 1e-5) return;

        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        // выделение области
        if (pos1 != null || pos2 != null) {
            BlockPos a = pos1 != null ? pos1 : pos2, b = pos2 != null ? pos2 : pos1;
            Box box = new Box(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                    Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
            Render3DUtil.drawBox(box, ColorUtil.applyAlpha(c1, 0.9f), 2f, true, false, false);
            if (pos1 != null) Render3DUtil.drawBox(new Box(pos1), ColorUtil.applyAlpha(0xFF4ADE80, 0.35f), 1.5f, true, true, false);
            if (pos2 != null) Render3DUtil.drawBox(new Box(pos2), ColorUtil.applyAlpha(0xFF60A5FA, 0.35f), 1.5f, true, true, false);
        }
        // топор выделения в руке — подсвечиваем блок, который станет точкой по клику
        if (ctr.Shaytan.modules.player.schematica.SelectionWand.holding()
                && mc.crosshairTarget instanceof BlockHitResult wbh && mc.crosshairTarget.getType() == HitResult.Type.BLOCK) {
            Render3DUtil.drawBox(new Box(wbh.getBlockPos()).expand(0.004), ColorUtil.applyAlpha(0xFFFFFFFF, 0.55f), 1.4f, true, false, false);
        }
        if (schematic == null || origin == null) return;

        // рамка схемы
        Box frame = new Box(origin.getX(), origin.getY(), origin.getZ(),
                origin.getX() + schematic.sizeX, origin.getY() + schematic.sizeY, origin.getZ() + schematic.sizeZ);
        Render3DUtil.drawBox(frame, ColorUtil.applyAlpha(c1, 0.55f), 1.2f, true, false, true);

        // рамки: недостающий — тонкий контур цвета темы, чужой блок — красный, не тот поворот/настройка — жёлтый.
        // Заливки больше нет: вместо неё поверх стоит модель нужного блока с подкраской (renderGhostModels)
        float pulse = 0.55f + 0.45f * MathHelper.sin((System.currentTimeMillis() % 100000L) / 1000f * 4f);
        int outlined = 0;
        for (Ghost g : visible) {
            if (g.status == 1) Render3DUtil.drawBox(new Box(g.pos).expand(0.03), ColorUtil.applyAlpha(0xFFFF4D4D, 0.45f + 0.4f * pulse), 1.6f, true, false, false);
            else if (g.status == 2) Render3DUtil.drawBox(new Box(g.pos).expand(0.03), ColorUtil.applyAlpha(0xFFFFC53D, 0.40f + 0.4f * pulse), 1.4f, true, false, false);
            else if (ghostOutline.get() && outlined++ < 1500) Render3DUtil.drawBox(new Box(g.pos).contract(0.006), ColorUtil.applyAlpha(c1, 0.55f), 1.0f, true, false, false);
        }
        // блок под прицелом (что поставится по ПКМ)
        nextGhost = build.is("ПКМ") && state ? aimedGhost() : null;
        if (nextGhost != null) Render3DUtil.drawBox(new Box(nextGhost.pos), ColorUtil.applyAlpha(c1, 0.6f + 0.4f * pulse), 2.2f, true, false, false);

        // подсказки мобов
        if (mobHints.get()) {
            for (Schematic.MobHint m : schematic.mobs) {
                Vec3d p = schematic.mobPos(m, origin);
                EntityDimensions d = m.type().getDimensions();
                Box b = new Box(p.x - d.width() / 2, p.y, p.z - d.width() / 2, p.x + d.width() / 2, p.y + d.height(), p.z + d.width() / 2);
                boolean cart = Schematic.isCart(m.type());
                int col = mobPresent(m, p) ? 0xFF4ADE80 : cart ? 0xFF60A5FA : 0xFFFFA94D;
                Render3DUtil.drawBox(b, ColorUtil.applyAlpha(col, 0.25f + 0.35f * pulse), 1.6f, true, true, false);
            }
        }

        renderGhostModels(ms);
    }

    /**
     * Полупрозрачные модели блоков схемы (с текстурами, как в Litematica):
     *  - нет блока — модель чуть меньше блока, с лёгкой подкраской темой;
     *  - стоит чужой блок — модель нужного блока чуть больше клетки поверх него, подкрашена красным;
     *  - блок свой, но повёрнут/настроен не так — нужная ориентация поверх, подкрашена жёлтым.
     * Задние грани не рисуем (сами отсекаем по направлению к камере): у полупрозрачного куба без этого
     * грани перекрывали друг друга в разном порядке и модель "мерцала" при повороте камеры.
     */
    private void renderGhostModels(MatrixStack ms) {
        if (visible.isEmpty()) return;
        if (immediate == null) {
            allocator = new BufferAllocator(1 << 20);
            immediate = VertexConsumerProvider.immediate(allocator);
        }
        float alpha = ghostAlpha.get().floatValue();
        VertexConsumer base = immediate.getBuffer(RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE));
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000;
        AlphaConsumer[] vcs = {
                new AlphaConsumer(base, alpha, c1, 0.2f),
                new AlphaConsumer(base, Math.min(0.9f, alpha * 0.85f + 0.1f), 0xFFFF3B3B, 0.5f),
                new AlphaConsumer(base, Math.min(0.9f, alpha * 0.85f + 0.1f), 0xFFFFC53D, 0.45f)};
        var brm = mc.getBlockRenderManager();
        Vec3d cam = mc.gameRenderer.getCamera().getPos();
        net.minecraft.util.math.random.Random rnd = net.minecraft.util.math.random.Random.create();
        int drawn = 0;
        for (Ghost g : visible) {
            BlockState st = g.want;
            BlockState have = mc.world.getBlockState(g.pos);
            if (g.status == 0 && st.contains(Properties.SLAB_TYPE) && st.get(Properties.SLAB_TYPE) == SlabType.DOUBLE && have.getBlock() == st.getBlock()) {
                st = st.with(Properties.SLAB_TYPE, have.get(Properties.SLAB_TYPE) == SlabType.BOTTOM ? SlabType.TOP : SlabType.BOTTOM);
            }
            if (st.getRenderType() != BlockRenderType.MODEL) {
                // жидкости и блоки-сущности (сундуки, кровати, таблички) — рамкой
                if (g.status == 0) Render3DUtil.drawBox(new Box(g.pos).contract(0.08), ColorUtil.applyAlpha(c1, 0.35f), 1.2f, true, true, true);
                continue;
            }
            float scale = g.status == 0 ? 0.985f : 1.03f; // поверх стоящего блока — чуть больше, без мерцания с ним
            ms.push();
            ms.translate(g.pos.getX() + 0.5, g.pos.getY() + 0.5, g.pos.getZ() + 0.5);
            ms.scale(scale, scale, scale);
            ms.translate(-0.5, -0.5, -0.5);
            try {
                BakedModel model = brm.getModel(st);
                int tint = mc.getBlockColors().getColor(st, mc.world, g.pos, 0);
                float r = 1f, gg = 1f, b = 1f;
                if (tint != -1) {
                    r = ((tint >> 16) & 255) / 255f;
                    gg = ((tint >> 8) & 255) / 255f;
                    b = (tint & 255) / 255f;
                }
                double ox = cam.x - (g.pos.getX() + 0.5), oy = cam.y - (g.pos.getY() + 0.5), oz = cam.z - (g.pos.getZ() + 0.5);
                AlphaConsumer vc = vcs[Math.max(0, Math.min(2, g.status))];
                MatrixStack.Entry entry = ms.peek();
                for (Direction d : DIRS_AND_NULL) {
                    rnd.setSeed(42L);
                    for (BakedQuad q : model.getQuads(st, d, rnd)) {
                        Direction f = q.getFace();
                        // грань смотрит от камеры — не рисуем
                        if (f != null && f.getOffsetX() * ox + f.getOffsetY() * oy + f.getOffsetZ() * oz < -0.02) continue;
                        float qr = q.hasTint() ? r : 1f, qg = q.hasTint() ? gg : 1f, qb = q.hasTint() ? b : 1f;
                        vc.quad(entry, q, qr, qg, qb, 1f, LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV);
                    }
                }
            } catch (Throwable ignored) {
            }
            ms.pop();
            if (++drawn >= 3000) break;
        }
        immediate.draw();
    }

    private static final Direction[] DIRS_AND_NULL = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};

    /** Обёртка буфера: делает блоки полупрозрачными и чуть подкрашивает в цвет темы. */
    private static final class AlphaConsumer implements VertexConsumer {
        private final VertexConsumer d;
        private final float alpha;
        private final float tr, tg, tb;

        private final float mix;

        AlphaConsumer(VertexConsumer d, float alpha, int tint, float mix) {
            this.d = d;
            this.alpha = alpha;
            this.mix = mix;
            this.tr = ((tint >> 16) & 255) / 255f;
            this.tg = ((tint >> 8) & 255) / 255f;
            this.tb = (tint & 255) / 255f;
        }

        @Override
        public VertexConsumer vertex(float x, float y, float z) {
            d.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            // свой цвет блока, подмешан цвет подсказки (тема / красный / жёлтый) — видно, что это проекция и что с ней не так
            float k = 1f - mix;
            d.color((int) (r * (k + mix * tr)), (int) (g * (k + mix * tg)), (int) (b * (k + mix * tb)), (int) (a * alpha));
            return this;
        }

        @Override
        public VertexConsumer texture(float u, float v) {
            d.texture(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlay(int u, int v) {
            d.overlay(u, v);
            return this;
        }

        @Override
        public VertexConsumer light(int u, int v) {
            d.light(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            d.normal(x, y, z);
            return this;
        }
    }

    /** Под местом вагонетки стоят рельсы. */
    private boolean railAt(Vec3d p) {
        BlockPos b = BlockPos.ofFloored(p.x, p.y + 0.1, p.z);
        return mc.world.getBlockState(b).getBlock() instanceof AbstractRailBlock || mc.world.getBlockState(b.down()).getBlock() instanceof AbstractRailBlock;
    }

    private long lastCartMs = 0L;

    /** Авто-режим: ставим недостающую вагонетку ПКМ по её рельсам (если рельсы уже лежат и вагонетка есть). */
    private boolean placeCart(EventMotion motion) {
        if (schematic == null || System.currentTimeMillis() - lastCartMs < 600) return false;
        Vec3d eye = mc.player.getEyePos();
        for (Schematic.MobHint mh : schematic.mobs) {
            Item cart = Schematic.cartItem(mh.type());
            if (cart == null) continue;
            Vec3d p = schematic.mobPos(mh, origin);
            if (mobPresent(mh, p)) continue;
            BlockPos rail = BlockPos.ofFloored(p.x, p.y + 0.1, p.z);
            if (!(mc.world.getBlockState(rail).getBlock() instanceof AbstractRailBlock)) {
                rail = rail.down();
                if (!(mc.world.getBlockState(rail).getBlock() instanceof AbstractRailBlock)) continue;
            }
            Vec3d hitPos = new Vec3d(rail.getX() + 0.5, rail.getY() + 0.1, rail.getZ() + 0.5);
            if (eye.squaredDistanceTo(hitPos) > PlacementPlanner.REACH * PlacementPlanner.REACH) continue;
            int slot = ensureInHotbar(cart);
            if (slot < 0) continue;
            int prev = mc.player.getInventory().selectedSlot;
            mc.player.getInventory().selectedSlot = slot;
            float[] look = PlacementPlanner.lookAt(eye, hitPos);
            boolean ok = click(new BlockHitResult(hitPos, Direction.UP, rail, false), look[0], look[1], motion);
            mc.player.getInventory().selectedSlot = prev;
            lastCartMs = System.currentTimeMillis();
            if (ok) return true;
        }
        return false;
    }

    private boolean mobPresent(Schematic.MobHint m, Vec3d p) {
        Box near = new Box(p.x - 1.2, p.y - 1.0, p.z - 1.2, p.x + 1.2, p.y + 2.0, p.z + 1.2);
        for (Entity e : mc.world.getOtherEntities(null, near)) if (e.getType() == m.type()) return true;
        return false;
    }

    // =====================================================================================
    // Интерфейс: список ресурсов и подписи мобов
    // =====================================================================================

    private void render2D(EventRender2D e) {
        if (schematic == null || origin == null) return;
        MatrixStack m = e.getMatrixStack();
        RenderFonts f13 = FontUtils.sf_medium[13], f15 = FontUtils.sf_bold[15], f12 = FontUtils.sf_medium[12];
        if (f13 == null || f15 == null) return;
        int c1 = ColorUtil.getColorStyle(30) | 0xFF000000, c2 = ColorUtil.getColorStyle(150) | 0xFF000000;

        // подписи мобов над их местами
        if (mobHints.get()) {
            for (Schematic.MobHint mh : schematic.mobs) {
                Vec3d p = schematic.mobPos(mh, origin);
                double h = mh.type().getDimensions().height();
                Vector3d s = VectorUtil.toScreen(p.x, p.y + h + 0.35, p.z);
                if (s.z < 0 || s.z > 1) continue;
                boolean ok = mobPresent(mh, p);
                boolean cart = Schematic.isCart(mh.type());
                String label = cart ? (ok ? "✓ " + mh.displayName() : "Поставь сюда: " + mh.displayName() + (railAt(p) ? "" : " (нужны рельсы)"))
                        : (ok ? "✓ " : "Приведи сюда: ") + mh.displayName();
                float tw = f12.getWidth(label) + 12f;
                float x = (float) s.x - tw / 2f, y = (float) s.y - 7f;
                ctr.Shaytan.util.render.HudStyle.pill(m, x, y, tw, 13f, 1f);
                f12.drawLeftAligned(m, label, x + 6f, y + 3f, ok ? 0xFF86EFAC : 0xFFFFC078);
            }
        }

        if (!materials.get()) return;
        boolean editing = mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen;
        if (mc.currentScreen != null && !editing) return;

        // ---- панель: название, прогресс, ресурсы
        List<Map.Entry<Item, Integer>> list = new ArrayList<>(need.entrySet());
        Map<Item, Integer> haveMap = new HashMap<>();
        for (Map.Entry<Item, Integer> en : list) haveMap.put(en.getKey(), countInInventory(en.getKey()));
        // сначала то, чего не хватает
        list.sort((a, b) -> {
            int la = Math.max(0, a.getValue() - haveMap.get(a.getKey())), lb = Math.max(0, b.getValue() - haveMap.get(b.getKey()));
            if ((la > 0) != (lb > 0)) return la > 0 ? -1 : 1;
            return Integer.compare(b.getValue(), a.getValue());
        });
        int rows = Math.min(10, list.size());
        float w = 168f, rowH = 15f, head = 34f;
        float h = head + rows * rowH + (list.size() > rows ? 12f : 0f) + (rows > 0 ? 6f : 4f);
        panelDrag.setWidth(w);
        panelDrag.setHeight(h);
        panelDrag.begin(m);
        float x = panelDrag.getX(), y = panelDrag.getY();
        ctr.Shaytan.util.render.HudStyle.panel(m, x, y, w, h, 1f);
        String title = schematic.name.length() > 18 ? schematic.name.substring(0, 18) + "…" : schematic.name;
        f15.drawLeftAligned(m, title, x + 9f, y + 6f, 0xFFF5F5F7);
        float pct = total == 0 ? 1f : done / (float) total;
        String pctS = Math.round(pct * 100) + "%";
        f13.drawLeftAligned(m, pctS, x + w - 9f - f13.getWidth(pctS), y + 7f, ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.4f));
        // полоса прогресса
        RenderUtil.drawRoundedRect(m, x + 9f, y + 23f, w - 18f, 3f, 1.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
        if (pct > 0.005f) RenderUtil.rectRGB(m, x + 9f, y + 23f, Math.max(3f, (w - 18f) * pct), 3f, 1.5f, c1, c1, c2, c2);

        float ry = y + head;
        var ctx = e.getDrawContext();
        for (int i = 0; i < rows; i++) {
            Item it = list.get(i).getKey();
            int needN = list.get(i).getValue();
            int haveN = haveMap.get(it);
            boolean enough = haveN >= needN;
            ctx.draw();
            m.push();
            m.translate(x + 8f, ry - 1f, 0);
            m.scale(0.75f, 0.75f, 1f);
            ctx.drawItem(new ItemStack(it), 0, 0);
            m.pop();
            ctx.draw();
            String name = it.getName().getString();
            if (f13.getWidth(name) > w - 80f) {
                while (name.length() > 3 && f13.getWidth(name + "…") > w - 80f) name = name.substring(0, name.length() - 1);
                name = name + "…";
            }
            f13.drawLeftAligned(m, name, x + 24f, ry + 1.5f, 0xFFE6E7EB);
            String cnt = haveN + "/" + needN;
            f13.drawLeftAligned(m, cnt, x + w - 9f - f13.getWidth(cnt), ry + 1.5f, enough ? 0xFF86EFAC : 0xFFFF8A8A);
            ry += rowH;
        }
        if (list.size() > rows) {
            f12.drawLeftAligned(m, "и ещё " + (list.size() - rows) + " — .schem materials", x + 9f, ry + 1f, 0xFF9A9AA3);
        }
        if (list.isEmpty()) {
            f12.drawLeftAligned(m, done >= total ? "Готово!" : "Обновляю…", x + 9f, y + head - 4f, 0xFF86EFAC);
        }
        panelDrag.end(m);
    }

    private int countInInventory(Item item) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isOf(item)) n += s.getCount();
        }
        return n;
    }

    /** Полный список материалов в чат (.schem materials). */
    public void printMaterials() {
        if (schematic == null) {
            ClientManager.message("§cСхема не загружена");
            return;
        }
        scan();
        Map<Item, Integer> all = schematic.materials();
        ClientManager.message("§fМатериалы схемы §b" + schematic.name + "§f (не хватает / всего):");
        all.entrySet().stream().sorted((a, b) -> Integer.compare(b.getValue(), a.getValue())).forEach(en -> {
            int left = need.getOrDefault(en.getKey(), 0);
            int have = countInInventory(en.getKey());
            String col = left == 0 ? "§a" : have >= left ? "§e" : "§c";
            ClientManager.message("§7- §f" + en.getKey().getName().getString() + " " + col + left + "§7 / " + en.getValue()
                    + (left > 0 ? " §8(с собой " + have + ")" : ""));
        });
    }

    /** Схема сменилась/сдвинулась — пересчитать на следующем тике. */
    public void invalidate() {
        scanTicks = 0;
        visible.clear();
        incompleteSeen = false;
        placedByUs.clear();
        stopFixing();
    }
}
