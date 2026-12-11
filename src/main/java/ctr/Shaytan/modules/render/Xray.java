package ctr.Shaytan.modules.render;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.Camera;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.modules.setting.TextSetting;
import ctr.Shaytan.screens.xray.XrayScreen;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.ProcFx;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Xray: подсветка выбранных блоков сквозь стены.
 *
 * Как устроен поиск (без фризов):
 *  - мир сканируется по секциям 16×16×16; секция, в палитре которой нет ни одного нужного блока,
 *    пропускается целиком за наносекунды;
 *  - сканирование размазано по тикам с бюджетом времени, ближние чанки — первыми;
 *  - новые чанки (идёшь дальше) подхватываются сами, выгруженные — забываются;
 *  - поставил/сломал блок (или сервер прислал изменение) — подсветка обновляется в тот же тик,
 *    без пересканирования (хук в World#setBlockState).
 * Рисуются только наружные грани "жилы" — соседние блоки сливаются в одну фигуру.
 */
@FunctionAnnotation(name = "Xray", desc = "Подсветка блоков сквозь стены. Все настройки — в меню на клавишу K", type = Type.Render,
        keywords = {"xray", "иксрей", "рентген", "руды", "ores", "алмазы", "лава", "подсветка блоков"})
public class Xray extends Function {
    public static Xray INSTANCE;

    // все настройки живут в своём меню (клавиша K по умолчанию), в списке функций их не показываем
    // в списке функций — только включение (сам модуль) и вход в меню; всё остальное живёт в меню
    public final BindSetting menuKey = new BindSetting("Клавиша меню", GLFW.GLFW_KEY_K, () -> false);
    private final BooleanSetting openMenu = new BooleanSetting("Открыть меню", false, "Нажми — откроется меню Xray");
    public final SliderSetting distance = new SliderSetting("Дистанция", 48, 8, 128, 4, () -> false);
    public final BooleanSetting showLava = new BooleanSetting("Показывать лаву", false, "Подсвечивать лаву в пределах дистанции", () -> false);
    public final SliderSetting opacity = new SliderSetting("Яркость", 0.8, 0.2, 1.0, 0.05, () -> false);
    private final TextSetting blocksData = new TextSetting("Блоки", String.join(",",
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore"), () -> false);
    /** Блоки в списке, но временно выключенные (не подсвечиваются): "id,id". */
    private final TextSetting disabledData = new TextSetting("Выключенные", "", () -> false);
    private final Set<Block> disabled = new java.util.HashSet<>();
    private String parsedDisabled = null;
    /** Свои цвета подсветки: "id=AARRGGBB;id=AARRGGBB". */
    private final TextSetting colorsData = new TextSetting("Цвета", "", () -> false);
    private final java.util.Map<Block, Integer> customColors = new java.util.HashMap<>();
    private String parsedColors = null;

    private static final int MAX_BLOCKS = 4000, MAX_LAVA = 2000;
    private static final long SCAN_BUDGET_NS = 1_500_000L; // ~1.5 мс на тик

    // ------------------------------------------------------------- данные
    private final Set<Block> blocks = new LinkedHashSet<>();
    private String parsedFrom = null;
    private boolean lavaWas;
    private World world;
    /** Найденные позиции по секциям (ключ ChunkSectionPos). */
    private final Long2ObjectOpenHashMap<LongArrayList> found = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final LongOpenHashSet queued = new LongOpenHashSet();
    private final LongOpenHashSet knownChunks = new LongOpenHashSet();
    private int sweepTimer = 0, rebuildTimer = 0;
    private boolean dirty = true;
    private BlockPos lastRebuildPos = BlockPos.ORIGIN;

    // готовый к отрисовке список (пересобирается в тике, не в кадре)
    private int count = 0;
    private int[] rx = new int[0], ry = new int[0], rz = new int[0], rColor = new int[0];
    private byte[] rMask = new byte[0];

    public Xray() {
        INSTANCE = this;
        addSettings(openMenu, menuKey, distance, showLava, opacity, blocksData, colorsData, disabledData);
    }

    // ================================================================== блоки

    public List<Block> getBlocks() {
        syncBlocks();
        return new ArrayList<>(blocks);
    }

    public boolean hasBlock(Block b) {
        syncBlocks();
        return blocks.contains(b);
    }

    public void addBlock(Block b) {
        syncBlocks();
        if (b == null || b == Blocks.AIR || !blocks.add(b)) return;
        saveBlocks();
    }

    public void removeBlock(Block b) {
        syncBlocks();
        syncDisabled();
        if (disabled.remove(b)) saveDisabled();
        if (blocks.remove(b)) saveBlocks();
    }

    /** Блок в списке включён (подсвечивается). */
    public boolean isEnabled(Block b) {
        syncDisabled();
        return !disabled.contains(b);
    }

    /** Вкл/выкл блок без удаления из списка. */
    public void toggleEnabled(Block b) {
        syncDisabled();
        if (!disabled.remove(b)) disabled.add(b);
        saveDisabled();
        fullRescan();
    }

    private void syncDisabled() {
        String v = disabledData.getValue() == null ? "" : disabledData.getValue();
        if (v.equals(parsedDisabled)) return;
        parsedDisabled = v;
        disabled.clear();
        for (String s : v.split(",")) {
            Identifier id = Identifier.tryParse(s.trim());
            if (id != null && !s.isBlank() && Registries.BLOCK.containsId(id)) disabled.add(Registries.BLOCK.get(id));
        }
        fullRescan();
    }

    private void saveDisabled() {
        List<String> ids = new ArrayList<>();
        for (Block b : disabled) ids.add(Registries.BLOCK.getId(b).toString());
        disabledData.setValue(String.join(",", ids));
        parsedDisabled = disabledData.getValue();
    }

    private String keyLabel() {
        int k = menuKey.getKey();
        if (k == 0 || k == -1) return "нет";
        try {
            return net.minecraft.client.util.InputUtil.fromKeyCode(k, 0).getLocalizedText().getString().toUpperCase(java.util.Locale.ROOT);
        } catch (Throwable t) {
            return String.valueOf(k);
        }
    }

    // ------------------------------------------------------------------ цвета

    private void syncColors() {
        String v = colorsData.getValue() == null ? "" : colorsData.getValue();
        if (v.equals(parsedColors)) return;
        parsedColors = v;
        customColors.clear();
        for (String part : v.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            Identifier id = Identifier.tryParse(part.substring(0, eq).trim());
            if (id == null || !Registries.BLOCK.containsId(id)) continue;
            try {
                customColors.put(Registries.BLOCK.get(id), (int) Long.parseLong(part.substring(eq + 1).trim(), 16));
            } catch (NumberFormatException ignored) {
            }
        }
        dirty = true;
    }

    private void saveColors() {
        StringBuilder sb = new StringBuilder();
        for (var e : customColors.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(Registries.BLOCK.getId(e.getKey())).append('=').append(String.format("%08X", e.getValue()));
        }
        colorsData.setValue(sb.toString());
        parsedColors = colorsData.getValue();
        dirty = true;
    }

    /** Цвет подсветки блока: свой (если задан в меню) или автоматический. */
    public int getColor(Block b) {
        syncColors();
        Integer c = customColors.get(b);
        return c != null ? c : colorFor(b.getDefaultState(), BlockPos.ORIGIN);
    }

    public boolean hasCustomColor(Block b) {
        syncColors();
        return customColors.containsKey(b);
    }

    public void setColor(Block b, int argb) {
        syncColors();
        customColors.put(b, argb);
        saveColors();
    }

    public void resetColor(Block b) {
        syncColors();
        if (customColors.remove(b) != null) saveColors();
    }

    private void saveBlocks() {
        List<String> ids = new ArrayList<>();
        for (Block b : blocks) ids.add(Registries.BLOCK.getId(b).toString());
        blocksData.setValue(String.join(",", ids));
        parsedFrom = blocksData.getValue();
        fullRescan();
    }

    private void syncBlocks() {
        String v = blocksData.getValue() == null ? "" : blocksData.getValue();
        if (v.equals(parsedFrom)) return;
        parsedFrom = v;
        blocks.clear();
        for (String s : v.split(",")) {
            s = s.trim();
            if (s.isEmpty()) continue;
            Identifier id = Identifier.tryParse(s);
            if (id == null || !Registries.BLOCK.containsId(id)) continue;
            Block b = Registries.BLOCK.get(id);
            if (b != Blocks.AIR) blocks.add(b);
        }
        fullRescan();
    }

    private boolean matches(BlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.LAVA) return showLava.get();
        return blocks.contains(b) && !disabled.contains(b);
    }

    // ================================================================= события

    /** Клавиша меню работает, даже когда сам Xray выключен. Вызывается из ShaytanClient#keyPress. */
    public static void onGlobalKey(int key) {
        Xray x = INSTANCE;
        if (x == null || mc.player == null || mc.currentScreen != null) return;
        int k = x.menuKey.getKey();
        if (k == 0 || k == -1 || k != key) return;
        // открываем в следующем кадре: иначе эта же клавиша долетает уже до открытого меню и сразу его закрывает
        mc.send(() -> {
            if (mc.player != null && mc.currentScreen == null) mc.setScreen(new XrayScreen(x));
        });
    }

    /** Каждый тик, даже когда Xray выключен: кнопка "Открыть меню" из списка функций. */
    public static void globalTick() {
        Xray x = INSTANCE;
        if (x == null || !x.openMenu.get()) return;
        x.openMenu.set(false);
        mc.send(() -> {
            if (mc.player != null) mc.setScreen(new XrayScreen(x));
        });
    }

    /** Блок в мире поменялся (сломали, поставили, пришёл пакет) — поправить подсветку точечно. */
    public static void onBlockChanged(World w, BlockPos pos, BlockState state) {
        Xray x = INSTANCE;
        if (x == null || !x.state || w != x.world || w == null) return;
        long sk = ChunkSectionPos.toLong(pos);
        long p = pos.asLong();
        LongArrayList list = x.found.get(sk);
        if (x.matches(state)) {
            if (list == null) {
                list = new LongArrayList(4);
                x.found.put(sk, list);
            }
            if (!list.contains(p)) {
                list.add(p);
                x.dirty = true;
            }
        } else if (list != null && list.rem(p)) {
            if (list.isEmpty()) x.found.remove(sk);
            x.dirty = true;
        }
    }

    @Override
    protected void onEnable() {
        fullRescan();
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        found.clear();
        queue.clear();
        queued.clear();
        knownChunks.clear();
        count = 0;
        super.onDisable();
    }

    private void fullRescan() {
        found.clear();
        queue.clear();
        queued.clear();
        knownChunks.clear();
        sweepTimer = 0;
        dirty = true;
    }

    @Override
    public void onEvent(Event event) {
        if (mc.player == null || mc.world == null) return;
        if (event instanceof EventUpdate) {
            tick();
        } else if (event instanceof EventRender3D) {
            render();
        }
    }

    private void tick() {
        syncBlocks();
        syncColors();
        if (mc.world != world) {
            world = mc.world;
            fullRescan();
        }
        if (lavaWas != showLava.get()) {
            lavaWas = showLava.get();
            fullRescan();
        }
        if (--sweepTimer <= 0) {
            sweepTimer = 10;
            sweepChunks();
        }
        scanBudgeted();
        BlockPos me = mc.player.getBlockPos();
        if (dirty || --rebuildTimer <= 0 || me.getSquaredDistance(lastRebuildPos) > 16) {
            rebuildTimer = 20;
            rebuild();
        }
    }

    /** Подхватить новые чанки в радиусе (ближние — первыми) и забыть выгруженные/дальние. */
    private void sweepChunks() {
        int r = distance.get().intValue();
        int cr = (r >> 4) + 1;
        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        // забываем чанки за радиусом или выгруженные
        LongArrayList drop = new LongArrayList();
        for (long ck : knownChunks) {
            int cx = ChunkPos.getPackedX(ck), cz = ChunkPos.getPackedZ(ck);
            boolean loaded = mc.world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false) != null;
            if (!loaded || Math.abs(cx - pcx) > cr + 1 || Math.abs(cz - pcz) > cr + 1) drop.add(ck);
        }
        if (!drop.isEmpty()) {
            for (long ck : drop) {
                knownChunks.remove(ck);
                int cx = ChunkPos.getPackedX(ck), cz = ChunkPos.getPackedZ(ck);
                found.keySet().removeIf((long sk) -> ChunkSectionPos.unpackX(sk) == cx && ChunkSectionPos.unpackZ(sk) == cz);
            }
            dirty = true;
        }
        // новые чанки — по кольцам от игрока
        for (int ring = 0; ring <= cr; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    int cx = pcx + dx, cz = pcz + dz;
                    long ck = ChunkPos.toLong(cx, cz);
                    if (knownChunks.contains(ck)) continue;
                    if (!(mc.world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof WorldChunk chunk)) continue;
                    knownChunks.add(ck);
                    ChunkSection[] secs = chunk.getSectionArray();
                    for (int si = 0; si < secs.length; si++) {
                        long sk = ChunkSectionPos.asLong(cx, chunk.sectionIndexToCoord(si), cz);
                        if (queued.add(sk)) queue.enqueue(sk);
                    }
                }
            }
        }
    }

    private void scanBudgeted() {
        long deadline = System.nanoTime() + SCAN_BUDGET_NS;
        int n = 0;
        while (!queue.isEmpty()) {
            if ((++n & 3) == 0 && System.nanoTime() > deadline) break;
            long sk = queue.dequeueLong();
            queued.remove(sk);
            scanSection(sk);
        }
    }

    private void scanSection(long sk) {
        int cx = ChunkSectionPos.unpackX(sk), sy = ChunkSectionPos.unpackY(sk), cz = ChunkSectionPos.unpackZ(sk);
        if (!(mc.world.getChunkManager().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof WorldChunk chunk)) {
            if (found.remove(sk) != null) dirty = true;
            return;
        }
        int si = chunk.sectionCoordToIndex(sy);
        ChunkSection[] secs = chunk.getSectionArray();
        if (si < 0 || si >= secs.length) return;
        ChunkSection sec = secs[si];
        // палитра без нужных блоков — 4096 блоков пропускаем разом
        if (sec == null || sec.isEmpty() || !sec.hasAny(this::matches)) {
            if (found.remove(sk) != null) dirty = true;
            return;
        }
        LongArrayList list = new LongArrayList();
        int bx = cx << 4, by = sy << 4, bz = cz << 4;
        for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++)
                    if (matches(sec.getBlockState(x, y, z))) list.add(BlockPos.asLong(bx + x, by + y, bz + z));
        if (list.isEmpty()) found.remove(sk);
        else found.put(sk, list);
        dirty = true;
    }

    // ============================================================ список отрисовки

    private void rebuild() {
        dirty = false;
        lastRebuildPos = mc.player.getBlockPos();
        double r = distance.get().doubleValue();
        double r2 = r * r;
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();

        LongArrayList ores = new LongArrayList(), lava = new LongArrayList();
        for (LongArrayList list : found.values()) {
            for (int i = 0; i < list.size(); i++) {
                long p = list.getLong(i);
                double dx = BlockPos.unpackLongX(p) + 0.5 - px, dy = BlockPos.unpackLongY(p) + 0.5 - py, dz = BlockPos.unpackLongZ(p) + 0.5 - pz;
                if (dx * dx + dy * dy + dz * dz > r2) continue;
                if (mc.world.getBlockState(BlockPos.fromLong(p)).isOf(Blocks.LAVA)) lava.add(p);
                else ores.add(p);
            }
        }
        sortByDistance(ores, px, py, pz);
        sortByDistance(lava, px, py, pz);
        if (ores.size() > MAX_BLOCKS) ores.size(MAX_BLOCKS);
        if (lava.size() > MAX_LAVA) lava.size(MAX_LAVA);

        LongOpenHashSet oreSet = new LongOpenHashSet(ores), lavaSet = new LongOpenHashSet(lava);
        int n = ores.size() + lava.size();
        if (rx.length < n) {
            int cap = Math.max(n, 64);
            rx = new int[cap];
            ry = new int[cap];
            rz = new int[cap];
            rColor = new int[cap];
            rMask = new byte[cap];
        }
        int k = 0;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int pass = 0; pass < 2; pass++) {
            LongArrayList src = pass == 0 ? ores : lava;
            LongOpenHashSet set = pass == 0 ? oreSet : lavaSet;
            for (int i = 0; i < src.size(); i++) {
                long p = src.getLong(i);
                int x = BlockPos.unpackLongX(p), y = BlockPos.unpackLongY(p), z = BlockPos.unpackLongZ(p);
                m.set(x, y, z);
                BlockState st = mc.world.getBlockState(m);
                // грань видна, если сосед — не такой же блок из подсветки (жила сливается в одну фигуру)
                int mask = 0;
                if (!sameNeighbor(set, st, x, y - 1, z)) mask |= 1;   // низ
                if (!sameNeighbor(set, st, x, y + 1, z)) mask |= 2;   // верх
                if (!sameNeighbor(set, st, x, y, z - 1)) mask |= 4;   // север
                if (!sameNeighbor(set, st, x, y, z + 1)) mask |= 8;   // юг
                if (!sameNeighbor(set, st, x - 1, y, z)) mask |= 16;  // запад
                if (!sameNeighbor(set, st, x + 1, y, z)) mask |= 32;  // восток
                if (mask == 0) continue; // полностью внутри жилы/озера лавы
                rx[k] = x;
                ry[k] = y;
                rz[k] = z;
                Integer own = customColors.get(st.getBlock());
                rColor[k] = own != null ? own : colorFor(st, m);
                rMask[k] = (byte) mask;
                k++;
            }
        }
        count = k;
    }

    private boolean sameNeighbor(LongOpenHashSet set, BlockState st, int x, int y, int z) {
        long p = BlockPos.asLong(x, y, z);
        if (!set.contains(p)) return false;
        return mc.world.getBlockState(BlockPos.fromLong(p)).getBlock() == st.getBlock();
    }

    private static void sortByDistance(LongArrayList list, double px, double py, double pz) {
        list.unstableSort((a, b) -> Double.compare(dist2(a, px, py, pz), dist2(b, px, py, pz)));
    }

    private static double dist2(long p, double px, double py, double pz) {
        double dx = BlockPos.unpackLongX(p) - px, dy = BlockPos.unpackLongY(p) - py, dz = BlockPos.unpackLongZ(p) - pz;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Цвет подсветки: для руд — "родной" цвет руды, иначе цвет блока на карте, иначе цвет темы. */
    public static int colorFor(BlockState st, BlockPos pos) {
        Block b = st.getBlock();
        if (b == Blocks.LAVA) return 0xFFFF6A00;
        if (st.isIn(BlockTags.DIAMOND_ORES)) return 0xFF4DE8F0;
        if (st.isIn(BlockTags.EMERALD_ORES)) return 0xFF2EE57A;
        if (b == Blocks.ANCIENT_DEBRIS) return 0xFFFF8A3C;
        if (st.isIn(BlockTags.GOLD_ORES) || b == Blocks.NETHER_GOLD_ORE || b == Blocks.GILDED_BLACKSTONE) return 0xFFFFD84A;
        if (st.isIn(BlockTags.IRON_ORES)) return 0xFFE8C4A8;
        if (st.isIn(BlockTags.COPPER_ORES)) return 0xFFE07C4C;
        if (st.isIn(BlockTags.COAL_ORES)) return 0xFFA0A0AE;
        if (st.isIn(BlockTags.REDSTONE_ORES)) return 0xFFFF3B3B;
        if (st.isIn(BlockTags.LAPIS_ORES)) return 0xFF3F6FFF;
        if (b == Blocks.NETHER_QUARTZ_ORE) return 0xFFF2EDE6;
        if (b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER) return 0xFFFF55FF;
        if (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.BARREL) return 0xFFFFB347;
        if (b == Blocks.ENDER_CHEST) return 0xFFB04DFF;
        if (st.isIn(BlockTags.SHULKER_BOXES)) return 0xFFE07CFF;
        try {
            int mc = st.getMapColor(IMinecraft.mc.world, pos).color;
            if (mc != 0) return 0xFF000000 | mc;
        } catch (Throwable ignored) {
        }
        return ColorUtil.getColorStyle(30) | 0xFF000000;
    }

    // ================================================================== рендер

    private void render() {
        if (count == 0 || mc.gameRenderer == null) return;
        Camera cam = mc.gameRenderer.getCamera();
        Vec3d c = cam.getPos();
        Vec3d look = Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
        double maxD = distance.get().doubleValue();
        float op = opacity.get().floatValue();
        ProcFx.begin(cam, false);
        for (int i = 0; i < count; i++) {
            double x0 = rx[i] - c.x, y0 = ry[i] - c.y, z0 = rz[i] - c.z;
            double cxr = x0 + 0.5, cyr = y0 + 0.5, czr = z0 + 0.5;
            double d2 = cxr * cxr + cyr * cyr + czr * czr;
            // за спиной камеры не рисуем
            if (d2 > 4 && cxr * look.x + cyr * look.y + czr * look.z < -0.9) continue;
            float fade = (float) MathHelper.clamp(1.0 - Math.sqrt(d2) / (maxD + 8), 0.25, 1.0) * op;
            int col = rColor[i];
            int fill = ColorUtil.applyAlpha(col, 0.16f * fade), line = ColorUtil.applyAlpha(col, 0.85f * fade);
            int mask = rMask[i];
            double x1 = x0 + 1, y1 = y0 + 1, z1 = z0 + 1;
            if ((mask & 1) != 0) ProcFx.quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, fill);
            if ((mask & 2) != 0) ProcFx.quad(x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, fill);
            if ((mask & 4) != 0) ProcFx.quad(x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, fill);
            if ((mask & 8) != 0) ProcFx.quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, fill);
            if ((mask & 16) != 0) ProcFx.quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, fill);
            if ((mask & 32) != 0) ProcFx.quad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, fill);
            // рёбра — только выпуклые (обе прилегающие грани наружу): жила обводится одним контуром
            float w = 0.012f + (float) Math.sqrt(d2) * 0.0009f;
            edge(mask, 1, 4, x0, y0, z0, x1, y0, z0, w, line);
            edge(mask, 1, 8, x0, y0, z1, x1, y0, z1, w, line);
            edge(mask, 1, 16, x0, y0, z0, x0, y0, z1, w, line);
            edge(mask, 1, 32, x1, y0, z0, x1, y0, z1, w, line);
            edge(mask, 2, 4, x0, y1, z0, x1, y1, z0, w, line);
            edge(mask, 2, 8, x0, y1, z1, x1, y1, z1, w, line);
            edge(mask, 2, 16, x0, y1, z0, x0, y1, z1, w, line);
            edge(mask, 2, 32, x1, y1, z0, x1, y1, z1, w, line);
            edge(mask, 4, 16, x0, y0, z0, x0, y1, z0, w, line);
            edge(mask, 4, 32, x1, y0, z0, x1, y1, z0, w, line);
            edge(mask, 8, 16, x0, y0, z1, x0, y1, z1, w, line);
            edge(mask, 8, 32, x1, y0, z1, x1, y1, z1, w, line);
        }
        ProcFx.end();
    }

    private static void edge(int mask, int a, int b, double x1, double y1, double z1, double x2, double y2, double z2, float w, int color) {
        if ((mask & a) != 0 && (mask & b) != 0) ProcFx.edge(x1, y1, z1, x2, y2, z2, w, color);
    }

    /** Сколько блоков сейчас подсвечено (для меню). */
    public int highlighted() {
        return count;
    }
}
