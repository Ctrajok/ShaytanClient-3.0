package ctr.Shaytan.modules.player.schematica;

import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.player.AutoSchematica;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * Топор выделения для схем (как у WorldEdit), но только на клиенте: предмет кладётся в пустой слот
 * лишь у тебя в инвентаре, сервер про него не знает (для него слот пустой) — никаких пакетов он не шлёт:
 * ЛКМ по блоку — точка 1, ПКМ — точка 2, оба клика отменяются до отправки на сервер.
 * Q — убрать топор. Сервер затёр слот (подобрал предмет, смерть, смена мира) — топор возвращается сам
 * в другой пустой слот, пока выделение не закончено (.schem save его убирает).
 */
public final class SelectionWand {
    private SelectionWand() {
    }

    private static final String TAG = "shaytan_wand";
    /** Топор "выдан": если сервер затрёт слот — вернём. */
    public static boolean active = false;

    public static ItemStack create() {
        ItemStack s = new ItemStack(Items.WOODEN_AXE);
        // не инструмент: AutoTool/боты не возьмут его копать, урона тоже нет
        s.remove(DataComponentTypes.TOOL);
        s.set(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        s.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Топор выделения").styled(st -> st.withColor(0x7AD8FF).withItalic(false)));
        s.set(DataComponentTypes.LORE, new LoreComponent(List.of(
                Text.literal("ЛКМ по блоку — точка 1").formatted(Formatting.GRAY),
                Text.literal("ПКМ по блоку — точка 2").formatted(Formatting.GRAY),
                Text.literal(".schem save <имя> — сохранить").formatted(Formatting.GRAY),
                Text.literal("Q — убрать · сервер его не видит").formatted(Formatting.DARK_GRAY))));
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        NbtCompound tag = new NbtCompound();
        tag.putBoolean(TAG, true);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
        return s;
    }

    public static boolean isWand(ItemStack s) {
        if (s == null || s.isEmpty() || !s.isOf(Items.WOODEN_AXE)) return false;
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        return c != null && c.contains(TAG);
    }

    public static boolean holding() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p != null && isWand(p.getMainHandStack());
    }

    /** Выдать топор (в пустой слот хотбара, иначе инвентаря) и взять в руку. */
    public static boolean give() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return false;
        active = true;
        int slot = find();
        if (slot < 0) slot = emptySlot();
        if (slot < 0) {
            ClientManager.message("§cНет свободного слота для топора выделения");
            active = false;
            return false;
        }
        if (!isWand(p.getInventory().getStack(slot))) p.getInventory().setStack(slot, create());
        if (slot < 9) p.getInventory().selectedSlot = slot;
        return true;
    }

    /** Убрать топор из инвентаря (только у нас — на сервере его и не было). */
    public static void take() {
        active = false;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        for (int i = 0; i < p.getInventory().size(); i++) {
            if (isWand(p.getInventory().getStack(i))) p.getInventory().setStack(i, ItemStack.EMPTY);
        }
    }

    /** Каждый тик: сервер затёр слот с топором — кладём его заново в свободный слот. */
    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!active || mc.player == null || mc.currentScreen != null) return;
        if (find() >= 0) return;
        int slot = emptySlot();
        if (slot >= 0) mc.player.getInventory().setStack(slot, create());
    }

    private static int find() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return -1;
        for (int i = 0; i < 36; i++) if (isWand(p.getInventory().getStack(i))) return i;
        return -1;
    }

    private static int emptySlot() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return -1;
        if (p.getInventory().getStack(p.getInventory().selectedSlot).isEmpty()) return p.getInventory().selectedSlot;
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isEmpty()) return i;
        for (int i = 9; i < 36; i++) if (p.getInventory().getStack(i).isEmpty()) return i;
        return -1;
    }

    /** Блок под прицелом (или null). */
    private static BlockPos aimed() {
        HitResult hr = MinecraftClient.getInstance().crosshairTarget;
        if (hr instanceof BlockHitResult bh && hr.getType() == HitResult.Type.BLOCK) return bh.getBlockPos();
        return null;
    }

    /** ЛКМ с топором: точка 1. @return true — клик наш, ванильную атаку отменить. */
    public static boolean onAttack() {
        if (!holding()) return false;
        BlockPos p = aimed();
        if (p != null) {
            AutoSchematica.pos1 = p.toImmutable();
            ClientManager.message("§aТочка 1: §f" + fmt(p) + size());
        }
        return true;
    }

    /** ПКМ с топором: точка 2. @return true — клик наш, ванильное использование отменить. */
    public static boolean onUse() {
        if (!holding()) return false;
        BlockPos p = aimed();
        if (p != null) {
            AutoSchematica.pos2 = p.toImmutable();
            ClientManager.message("§aТочка 2: §f" + fmt(p) + size());
        }
        return true;
    }

    /** Q с топором в руке: убираем его, на сервер ничего не уходит. */
    public static boolean onDrop() {
        if (!holding()) return false;
        take();
        ClientManager.message("§7Топор выделения убран. Вернуть: §f.schem wand");
        return true;
    }

    private static String fmt(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static String size() {
        BlockPos a = AutoSchematica.pos1, b = AutoSchematica.pos2;
        if (a == null || b == null) return "";
        int x = Math.abs(a.getX() - b.getX()) + 1, y = Math.abs(a.getY() - b.getY()) + 1, z = Math.abs(a.getZ() - b.getZ()) + 1;
        return " §7(область " + x + "×" + y + "×" + z + ")";
    }
}
