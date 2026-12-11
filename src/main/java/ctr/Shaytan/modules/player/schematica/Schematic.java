package ctr.Shaytan.modules.player.schematica;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Схема постройки: блоки относительно угла (0,0,0) и подсказки, каких мобов куда привести.
 *
 * Хранится в ванильном формате структур (.nbt, как у структурного блока) — такие файлы понимает и сама
 * игра. Загружать можно также .litematic (Litematica) и .schem (WorldEdit / Sponge v2-v3).
 */
public final class Schematic {

    /** Блок схемы. */
    public record Entry(int x, int y, int z, BlockState state) {
        public BlockPos pos(BlockPos origin) {
            return origin.add(x, y, z);
        }
    }

    /** Подсказка: моб этого типа должен стоять здесь (иначе ферма/механизм не заработает). */
    public record MobHint(EntityType<?> type, double x, double y, double z, String customName) {
        public String displayName() {
            return customName != null && !customName.isEmpty() ? customName : type.getName().getString();
        }
    }

    public final String name;
    public int sizeX, sizeY, sizeZ;
    public final List<Entry> blocks = new ArrayList<>();
    public final List<MobHint> mobs = new ArrayList<>();
    /**
     * Где стоял и куда смотрел игрок при сохранении (относительно угла схемы). При загрузке схема
     * поворачивается и ставится так же относительно тебя: встал как тогда — постройка там, где надо.
     * null — в файле этого нет (чужая схема): тогда ставим перед собой.
     */
    public BlockPos anchor = null;
    public net.minecraft.util.math.Direction anchorFacing = null;

    public Schematic(String name, int sizeX, int sizeY, int sizeZ) {
        this.name = name;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
    }

    // ===================================================================== снятие из мира

    /** Снимает выделенную область из мира (обычно одиночного): все блоки, кроме воздуха, и мобов внутри. */
    public static Schematic capture(World world, String name, BlockPos a, BlockPos b) {
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        Schematic s = new Schematic(name, max.getX() - min.getX() + 1, max.getY() - min.getY() + 1, max.getZ() - min.getZ() + 1);
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int y = 0; y < s.sizeY; y++) {
            for (int z = 0; z < s.sizeZ; z++) {
                for (int x = 0; x < s.sizeX; x++) {
                    p.set(min.getX() + x, min.getY() + y, min.getZ() + z);
                    BlockState st = stableState(world, p, world.getBlockState(p));
                    if (st == null || st.isAir()) continue;
                    s.blocks.add(new Entry(x, y, z, st));
                }
            }
        }
        Box box = new Box(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1);
        for (Entity e : world.getOtherEntities(null, box, Schematic::isHintMob)) {
            String custom = e.hasCustomName() && e.getCustomName() != null ? e.getCustomName().getString() : null;
            s.mobs.add(new MobHint(e.getType(), e.getX() - min.getX(), e.getY() - min.getY(), e.getZ() - min.getZ(), custom));
        }
        return s;
    }

    /**
     * Блок, каким он будет, когда механизм остановится. Работающий поршень в момент сохранения — это
     * MOVING_PISTON (блок "в пути"): раньше такие клетки просто пропускались, и поршень/двигаемый блок
     * терялся из схемы. Теперь берём то, что поршень двигает (сам поршень — задвинутым: голова встанет сама).
     */
    private static BlockState stableState(World world, BlockPos p, BlockState st) {
        if (st.isOf(Blocks.MOVING_PISTON)) {
            if (!(world.getBlockEntity(p) instanceof net.minecraft.block.entity.PistonBlockEntity pe)) return null;
            st = pe.getPushedBlock();
            if (st == null || st.isAir() || st.isOf(Blocks.PISTON_HEAD) || st.isOf(Blocks.MOVING_PISTON)) return null;
        }
        if ((st.isOf(Blocks.PISTON) || st.isOf(Blocks.STICKY_PISTON)) && st.contains(Properties.EXTENDED) && st.get(Properties.EXTENDED)) {
            st = st.with(Properties.EXTENDED, false);
        }
        return st;
    }

    private static boolean isHintMob(Entity e) {
        if (e instanceof net.minecraft.entity.vehicle.AbstractMinecartEntity) return true; // вагонетки — тоже "поставить сюда"
        return e instanceof LivingEntity && !(e instanceof PlayerEntity) && !(e instanceof ArmorStandEntity);
    }

    /** Вагонетка (обычная, с сундуком, воронкой, ТНТ, печью...). */
    public static boolean isCart(EntityType<?> t) {
        return cartItem(t) != null;
    }

    /** Предмет, которым ставится вагонетка этого типа; null — это не вагонетка. */
    public static Item cartItem(EntityType<?> t) {
        if (t == EntityType.MINECART) return Items.MINECART;
        if (t == EntityType.CHEST_MINECART) return Items.CHEST_MINECART;
        if (t == EntityType.HOPPER_MINECART) return Items.HOPPER_MINECART;
        if (t == EntityType.TNT_MINECART) return Items.TNT_MINECART;
        if (t == EntityType.FURNACE_MINECART) return Items.FURNACE_MINECART;
        if (t == EntityType.COMMAND_BLOCK_MINECART) return Items.COMMAND_BLOCK_MINECART;
        return null;
    }

    // ===================================================================== поворот и отражение

    /** Новая схема, повёрнутая вокруг вертикальной оси (угол остаётся в (0,0,0)). */
    public Schematic rotated(BlockRotation rot) {
        boolean swap = rot == BlockRotation.CLOCKWISE_90 || rot == BlockRotation.COUNTERCLOCKWISE_90;
        Schematic s = new Schematic(name, swap ? sizeZ : sizeX, sizeY, swap ? sizeX : sizeZ);
        for (Entry e : blocks) {
            int[] xz = rotXZ(e.x, e.z, rot);
            s.blocks.add(new Entry(xz[0], e.y, xz[1], e.state.rotate(rot)));
        }
        for (MobHint m : mobs) {
            double[] xz = rotXZ(m.x, m.z, rot);
            s.mobs.add(new MobHint(m.type, xz[0], m.y, xz[1], m.customName));
        }
        if (anchor != null) {
            int[] xz = rotXZ(anchor.getX(), anchor.getZ(), rot);
            s.anchor = new BlockPos(xz[0], anchor.getY(), xz[1]);
            s.anchorFacing = anchorFacing == null ? null : rot.rotate(anchorFacing);
        }
        return s;
    }

    /** Поворот, который переводит направление from в to (по часовой, вокруг вертикали). */
    public static BlockRotation rotationBetween(net.minecraft.util.math.Direction from, net.minecraft.util.math.Direction to) {
        for (BlockRotation r : BlockRotation.values()) if (r.rotate(from) == to) return r;
        return BlockRotation.NONE;
    }

    /**
     * Угол схемы (origin), если игрок стоит в клетке feet и смотрит в facing: по сохранённой точке игрока,
     * а для чужих схем — перед игроком (ближняя грань в шаге впереди, по центру).
     */
    public BlockPos originFor(BlockPos feet, net.minecraft.util.math.Direction facing) {
        if (anchor != null) return feet.subtract(anchor);
        int hx = sizeX / 2, hz = sizeZ / 2;
        return switch (facing) {
            case SOUTH -> new BlockPos(feet.getX() - hx, feet.getY(), feet.getZ() + 1);
            case NORTH -> new BlockPos(feet.getX() - hx, feet.getY(), feet.getZ() - sizeZ);
            case EAST -> new BlockPos(feet.getX() + 1, feet.getY(), feet.getZ() - hz);
            case WEST -> new BlockPos(feet.getX() - sizeX, feet.getY(), feet.getZ() - hz);
            default -> feet;
        };
    }

    private int[] rotXZ(int x, int z, BlockRotation rot) {
        return switch (rot) {
            case CLOCKWISE_90 -> new int[]{sizeZ - 1 - z, x};
            case CLOCKWISE_180 -> new int[]{sizeX - 1 - x, sizeZ - 1 - z};
            case COUNTERCLOCKWISE_90 -> new int[]{z, sizeX - 1 - x};
            default -> new int[]{x, z};
        };
    }

    private double[] rotXZ(double x, double z, BlockRotation rot) {
        return switch (rot) {
            case CLOCKWISE_90 -> new double[]{sizeZ - z, x};
            case CLOCKWISE_180 -> new double[]{sizeX - x, sizeZ - z};
            case COUNTERCLOCKWISE_90 -> new double[]{z, sizeX - x};
            default -> new double[]{x, z};
        };
    }

    /** Новая схема, отражённая слева-направо (FRONT_BACK — по оси X). */
    public Schematic mirrored(BlockMirror mirror) {
        Schematic s = new Schematic(name, sizeX, sizeY, sizeZ);
        for (Entry e : blocks) {
            int x = mirror == BlockMirror.FRONT_BACK ? sizeX - 1 - e.x : e.x;
            int z = mirror == BlockMirror.LEFT_RIGHT ? sizeZ - 1 - e.z : e.z;
            s.blocks.add(new Entry(x, e.y, z, e.state.mirror(mirror)));
        }
        for (MobHint m : mobs) {
            double x = mirror == BlockMirror.FRONT_BACK ? sizeX - m.x : m.x;
            double z = mirror == BlockMirror.LEFT_RIGHT ? sizeZ - m.z : m.z;
            s.mobs.add(new MobHint(m.type, x, m.y, z, m.customName));
        }
        if (anchor != null) {
            int ax = mirror == BlockMirror.FRONT_BACK ? sizeX - 1 - anchor.getX() : anchor.getX();
            int az = mirror == BlockMirror.LEFT_RIGHT ? sizeZ - 1 - anchor.getZ() : anchor.getZ();
            s.anchor = new BlockPos(ax, anchor.getY(), az);
            s.anchorFacing = anchorFacing == null ? null : mirror.apply(anchorFacing);
        }
        return s;
    }

    // ===================================================================== материалы

    /** Предмет, которым ставится этот блок (null — ставить не нужно: верх двери, голова кровати, поршень-голова...). */
    public static Item itemFor(BlockState st) {
        Block b = st.getBlock();
        if (st.isAir()) return null;
        if (b instanceof FluidBlock) {
            if (st.getFluidState().isStill()) {
                if (st.getFluidState().getFluid() == Fluids.WATER) return Items.WATER_BUCKET;
                if (st.getFluidState().getFluid() == Fluids.LAVA) return Items.LAVA_BUCKET;
            }
            return null;
        }
        if (st.contains(Properties.DOUBLE_BLOCK_HALF) && st.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return null;
        if (st.contains(Properties.BED_PART) && st.get(Properties.BED_PART) == BedPart.HEAD) return null;
        if (b == Blocks.PISTON_HEAD || b == Blocks.MOVING_PISTON || b == Blocks.FIRE || b == Blocks.SOUL_FIRE
                || b == Blocks.NETHER_PORTAL || b == Blocks.END_PORTAL || b == Blocks.BUBBLE_COLUMN) return null;
        Item item = b.asItem();
        return item == Items.AIR ? null : item;
    }

    /** Сколько предметов уходит на блок (двойная плита — две). */
    public static int itemCount(BlockState st) {
        if (st.contains(Properties.SLAB_TYPE) && st.get(Properties.SLAB_TYPE) == SlabType.DOUBLE) return 2;
        if (st.contains(Properties.CANDLES)) return st.get(Properties.CANDLES);
        if (st.contains(Properties.PICKLES)) return st.get(Properties.PICKLES);
        if (st.contains(Properties.EGGS)) return st.get(Properties.EGGS);
        return 1;
    }

    /** Полный список материалов схемы. */
    public Map<Item, Integer> materials() {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (Entry e : blocks) {
            Item it = itemFor(e.state);
            if (it != null) m.merge(it, itemCount(e.state), Integer::sum);
        }
        for (MobHint h : mobs) {
            Item it = cartItem(h.type());
            if (it != null) m.merge(it, 1, Integer::sum);
        }
        return m;
    }

    // ===================================================================== файлы

    /** Сохраняет в ванильном формате структур (.nbt, gzip). */
    public void save(Path file) throws IOException {
        NbtCompound root = new NbtCompound();
        root.putInt("DataVersion", net.minecraft.SharedConstants.getGameVersion().getSaveVersion().getId());
        root.put("size", intList(sizeX, sizeY, sizeZ));
        Map<BlockState, Integer> index = new LinkedHashMap<>();
        NbtList palette = new NbtList();
        NbtList list = new NbtList();
        for (Entry e : blocks) {
            int id = index.computeIfAbsent(e.state, st -> {
                palette.add(net.minecraft.nbt.NbtHelper.fromBlockState(st));
                return palette.size() - 1;
            });
            NbtCompound b = new NbtCompound();
            b.put("pos", intList(e.x, e.y, e.z));
            b.putInt("state", id);
            list.add(b);
        }
        root.put("palette", palette);
        root.put("blocks", list);
        NbtList ents = new NbtList();
        for (MobHint m : mobs) {
            NbtCompound en = new NbtCompound();
            NbtList pos = new NbtList();
            pos.add(NbtDouble.of(m.x));
            pos.add(NbtDouble.of(m.y));
            pos.add(NbtDouble.of(m.z));
            en.put("pos", pos);
            en.put("blockPos", intList((int) Math.floor(m.x), (int) Math.floor(m.y), (int) Math.floor(m.z)));
            NbtCompound data = new NbtCompound();
            data.putString("id", EntityType.getId(m.type).toString());
            if (m.customName != null) data.putString("ShaytanName", m.customName);
            en.put("nbt", data);
            ents.add(en);
        }
        root.put("entities", ents);
        if (anchor != null && anchorFacing != null) {
            NbtCompound an = new NbtCompound();
            an.putInt("x", anchor.getX());
            an.putInt("y", anchor.getY());
            an.putInt("z", anchor.getZ());
            an.putString("facing", anchorFacing.asString());
            root.put("ShaytanAnchor", an);
        }
        Files.createDirectories(file.getParent());
        NbtIo.writeCompressed(root, file);
    }

    public static Schematic load(Path file) throws IOException {
        String fn = file.getFileName().toString();
        String name = fn.contains(".") ? fn.substring(0, fn.lastIndexOf('.')) : fn;
        NbtCompound root = NbtIo.readCompressed(file, NbtSizeTracker.ofUnlimitedBytes());
        if (fn.endsWith(".litematic")) return fromLitematic(name, root);
        if (fn.endsWith(".schem") || fn.endsWith(".schematic")) return fromSponge(name, root);
        return fromStructure(name, root);
    }

    private static NbtList intList(int... v) {
        NbtList l = new NbtList();
        for (int i : v) l.add(NbtInt.of(i));
        return l;
    }

    private static BlockState readState(NbtCompound nbt) {
        return net.minecraft.nbt.NbtHelper.toBlockState(Registries.BLOCK, nbt);
    }

    /** Ванильная структура (.nbt) и наш формат (он же). */
    private static Schematic fromStructure(String name, NbtCompound root) {
        NbtList size = root.getList("size", NbtElement.INT_TYPE);
        Schematic s = new Schematic(name, size.getInt(0), size.getInt(1), size.getInt(2));
        NbtList palette = root.contains("palette", NbtElement.LIST_TYPE) ? root.getList("palette", NbtElement.COMPOUND_TYPE)
                : root.getList("palettes", NbtElement.LIST_TYPE).getList(0);
        List<BlockState> states = new ArrayList<>();
        for (int i = 0; i < palette.size(); i++) states.add(readState(palette.getCompound(i)));
        NbtList list = root.getList("blocks", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound b = list.getCompound(i);
            NbtList pos = b.getList("pos", NbtElement.INT_TYPE);
            int id = b.getInt("state");
            if (id < 0 || id >= states.size()) continue;
            BlockState st = states.get(id);
            if (st.isAir() || st.isOf(Blocks.STRUCTURE_VOID)) continue;
            s.blocks.add(new Entry(pos.getInt(0), pos.getInt(1), pos.getInt(2), st));
        }
        NbtList ents = root.getList("entities", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < ents.size(); i++) {
            NbtCompound en = ents.getCompound(i);
            NbtCompound data = en.getCompound("nbt");
            EntityType<?> type = EntityType.get(data.getString("id")).orElse(null);
            if (type == null || !isMobType(type)) continue; // рамки, картины, стойки и предметы — не мобы
            NbtList pos = en.getList("pos", NbtElement.DOUBLE_TYPE);
            String custom = data.contains("ShaytanName") ? data.getString("ShaytanName") : null;
            s.mobs.add(new MobHint(type, pos.getDouble(0), pos.getDouble(1), pos.getDouble(2), custom));
        }
        if (root.contains("ShaytanAnchor", NbtElement.COMPOUND_TYPE)) {
            NbtCompound an = root.getCompound("ShaytanAnchor");
            net.minecraft.util.math.Direction f = net.minecraft.util.math.Direction.byName(an.getString("facing"));
            if (f != null && f.getAxis().isHorizontal()) {
                s.anchor = new BlockPos(an.getInt("x"), an.getInt("y"), an.getInt("z"));
                s.anchorFacing = f;
            }
        }
        return s;
    }

    private static boolean isMobType(EntityType<?> type) {
        return type.getSpawnGroup() != net.minecraft.entity.SpawnGroup.MISC || type == EntityType.VILLAGER
                || type == EntityType.IRON_GOLEM || type == EntityType.SNOW_GOLEM || isCart(type);
    }

    /**
     * Litematica (.litematic): несколько регионов, у каждого своя палитра и упакованный массив состояний
     * (биты идут подряд через границы long — LitematicaBitArray). Регионы складываются в одну схему.
     */
    private static Schematic fromLitematic(String name, NbtCompound root) {
        NbtCompound regions = root.getCompound("Regions");
        // общая рамка всех регионов
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        Map<String, int[]> frames = new HashMap<>();
        for (String key : regions.getKeys()) {
            NbtCompound r = regions.getCompound(key);
            NbtCompound pos = r.getCompound("Position");
            NbtCompound size = r.getCompound("Size");
            int px = pos.getInt("x"), py = pos.getInt("y"), pz = pos.getInt("z");
            int sx = size.getInt("x"), sy = size.getInt("y"), sz = size.getInt("z");
            int x0 = sx < 0 ? px + sx + 1 : px, y0 = sy < 0 ? py + sy + 1 : py, z0 = sz < 0 ? pz + sz + 1 : pz;
            int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
            frames.put(key, new int[]{x0, y0, z0, ax, ay, az});
            minX = Math.min(minX, x0);
            minY = Math.min(minY, y0);
            minZ = Math.min(minZ, z0);
            maxX = Math.max(maxX, x0 + ax - 1);
            maxY = Math.max(maxY, y0 + ay - 1);
            maxZ = Math.max(maxZ, z0 + az - 1);
        }
        if (frames.isEmpty()) return new Schematic(name, 1, 1, 1);
        Schematic s = new Schematic(name, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        for (String key : regions.getKeys()) {
            NbtCompound r = regions.getCompound(key);
            int[] f = frames.get(key);
            NbtList pal = r.getList("BlockStatePalette", NbtElement.COMPOUND_TYPE);
            List<BlockState> states = new ArrayList<>();
            for (int i = 0; i < pal.size(); i++) states.add(readState(pal.getCompound(i)));
            long[] data = r.getLongArray("BlockStates");
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, states.size() - 1)));
            long mask = (1L << bits) - 1L;
            int sx = f[3], sy = f[4], sz = f[5];
            long total = (long) sx * sy * sz;
            for (long i = 0; i < total; i++) {
                long startOffset = i * bits;
                int startIdx = (int) (startOffset >> 6);
                int endIdx = (int) (((i + 1) * bits - 1) >> 6);
                int startBit = (int) (startOffset & 63);
                if (endIdx >= data.length) break;
                long v;
                if (startIdx == endIdx) v = (data[startIdx] >>> startBit) & mask;
                else v = ((data[startIdx] >>> startBit) | (data[endIdx] << (64 - startBit))) & mask;
                if (v <= 0 || v >= states.size()) continue;
                BlockState st = states.get((int) v);
                if (st.isAir()) continue;
                int x = (int) (i % sx);
                int z = (int) ((i / sx) % sz);
                int y = (int) (i / ((long) sx * sz));
                s.blocks.add(new Entry(f[0] - minX + x, f[1] - minY + y, f[2] - minZ + z, st));
            }
            NbtList ents = r.getList("Entities", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < ents.size(); i++) {
                NbtCompound en = ents.getCompound(i);
                EntityType<?> type = EntityType.get(en.getString("id")).orElse(null);
                if (type == null || !isMobType(type)) continue;
                NbtList pos = en.getList("Pos", NbtElement.DOUBLE_TYPE);
                s.mobs.add(new MobHint(type, f[0] - minX + pos.getDouble(0), f[1] - minY + pos.getDouble(1), f[2] - minZ + pos.getDouble(2), null));
            }
        }
        return s;
    }

    /** WorldEdit / Sponge .schem (версии 2 и 3): палитра "minecraft:block[props]" и varint-массив индексов. */
    private static Schematic fromSponge(String name, NbtCompound root) {
        NbtCompound sch = root.contains("Schematic", NbtElement.COMPOUND_TYPE) ? root.getCompound("Schematic") : root;
        int w = sch.getShort("Width") & 0xFFFF, h = sch.getShort("Height") & 0xFFFF, l = sch.getShort("Length") & 0xFFFF;
        NbtCompound paletteNbt;
        byte[] data;
        if (sch.contains("Blocks", NbtElement.COMPOUND_TYPE)) { // v3
            NbtCompound blocks = sch.getCompound("Blocks");
            paletteNbt = blocks.getCompound("Palette");
            data = blocks.getByteArray("Data");
        } else { // v2
            paletteNbt = sch.getCompound("Palette");
            data = sch.getByteArray("BlockData");
        }
        Map<Integer, BlockState> palette = new HashMap<>();
        for (String key : paletteNbt.getKeys()) {
            try {
                palette.put(paletteNbt.getInt(key), BlockArgumentParser.block(Registries.BLOCK, key, false).blockState());
            } catch (Exception ignored) {
                palette.put(paletteNbt.getInt(key), Blocks.AIR.getDefaultState());
            }
        }
        Schematic s = new Schematic(name, w, h, l);
        int i = 0, index = 0;
        while (i < data.length) {
            int value = 0, shift = 0;
            byte b;
            do {
                b = data[i++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && i < data.length);
            BlockState st = palette.get(value);
            if (st != null && !st.isAir()) {
                int x = index % w;
                int z = (index / w) % l;
                int y = index / (w * l);
                s.blocks.add(new Entry(x, y, z, st));
            }
            index++;
        }
        return s;
    }

    /** Центр подсказки моба в мире. */
    public Vec3d mobPos(MobHint m, BlockPos origin) {
        return new Vec3d(origin.getX() + m.x, origin.getY() + m.y, origin.getZ() + m.z);
    }

    public static String blockName(BlockState st) {
        return st.getBlock().getName().getString();
    }

    public static Identifier id(Item item) {
        return Registries.ITEM.getId(item);
    }
}
