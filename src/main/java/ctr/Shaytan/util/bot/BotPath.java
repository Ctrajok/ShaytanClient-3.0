package ctr.Shaytan.util.bot;

import net.minecraft.block.*;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;
import java.util.function.Predicate;

/**
 * Поиск пути для ботов (A* по позициям ног).
 *
 * Клетка проходима, если в ней и над ней пусто, под ней твёрдый безопасный блок.
 * Шаг вверх — на 1 блок (нужен запас высоты для прыжка), вниз — не больше чем на 3
 * (не падаем с обрывов). Лава, огонь, магма, кактусы, ягодные кусты, паутина,
 * порошковый снег и вода считаются опасными и обходятся.
 */
public final class BotPath {
    private BotPath() {
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    public static boolean passable(World w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        if (danger(s)) return false;
        FluidState f = s.getFluidState();
        if (!f.isEmpty()) return false;
        return s.getCollisionShape(w, p).isEmpty();
    }

    public static boolean standable(World w, BlockPos below) {
        BlockState s = w.getBlockState(below);
        if (danger(s) || s.getBlock() instanceof FenceBlock || s.getBlock() instanceof WallBlock || s.getBlock() instanceof FenceGateBlock) return false;
        if (!s.getFluidState().isEmpty()) return false;
        var shape = s.getCollisionShape(w, below);
        return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) >= 0.5;
    }

    public static boolean danger(BlockState s) {
        Block b = s.getBlock();
        if (b instanceof FireBlock || b instanceof SoulFireBlock || b instanceof MagmaBlock || b instanceof CactusBlock
                || b instanceof SweetBerryBushBlock || b instanceof CobwebBlock || b instanceof PowderSnowBlock
                || b instanceof CampfireBlock || b instanceof WitherRoseBlock || b instanceof PointedDripstoneBlock) return true;
        return s.getFluidState().isIn(FluidTags.LAVA);
    }

    /** Можно ли стоять ногами в этой клетке. */
    public static boolean walkable(World w, BlockPos feet) {
        return passable(w, feet) && passable(w, feet.up()) && standable(w, feet.down());
    }

    /**
     * Можно ли пройти по прямой от from до to на одной высоте (ноги на уровне y): хитбокс игрока (0.6)
     * нигде не задевает стен на уровне ног и головы, под центром всё время есть твёрдый безопасный пол.
     * Нужно, чтобы бот шёл "по лучу" наискосок через открытые места, а не от центра к центру клеток.
     */
    public static boolean lineWalkable(World w, Vec3d from, Vec3d to, int y) {
        if (w == null) return false;
        double dx = to.x - from.x, dz = to.z - from.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(len / 0.2));
        final double r = 0.32;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double x = from.x + dx * t, z = from.z + dz * t;
            m.set(MathHelper.floor(x), y - 1, MathHelper.floor(z));
            if (!standable(w, m)) return false;
            for (int cx = -1; cx <= 1; cx += 2) {
                for (int cz = -1; cz <= 1; cz += 2) {
                    int bx = MathHelper.floor(x + cx * r), bz = MathHelper.floor(z + cz * r);
                    m.set(bx, y, bz);
                    if (!passable(w, m)) return false;
                    m.set(bx, y + 1, bz);
                    if (!passable(w, m)) return false;
                }
            }
        }
        return true;
    }

    /**
     * @param goalReach путь закончен, когда до цели не больше этого расстояния (по центрам клеток)
     * @param allowed   ограничение области (например, радиус от точки старта)
     * @return клетки пути без стартовой, или null, если пути нет
     */
    public static List<BlockPos> find(World w, BlockPos start, Vec3d goal, double goalReach, Predicate<BlockPos> allowed, int maxNodes) {
        if (w == null || start == null) return null;
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<BlockPos, Double> best = new HashMap<>();
        Node first = new Node(start, 0, start.toCenterPos().distanceTo(goal), null);
        open.add(first);
        best.put(start, 0.0);
        int expanded = 0;
        Node closest = first;
        while (!open.isEmpty() && expanded < maxNodes) {
            Node cur = open.poll();
            expanded++;
            double d = cur.pos.toCenterPos().distanceTo(goal);
            if (d <= goalReach) return rebuild(cur);
            if (d < closest.pos.toCenterPos().distanceTo(goal)) closest = cur;
            for (int[] dir : DIRS) {
                boolean diag = dir[0] != 0 && dir[1] != 0;
                if (diag) {
                    // по диагонали — только если обе прямые клетки свободны (не режем углы)
                    BlockPos a = cur.pos.add(dir[0], 0, 0), b = cur.pos.add(0, 0, dir[1]);
                    if (!passable(w, a) || !passable(w, a.up()) || !passable(w, b) || !passable(w, b.up())) continue;
                }
                for (int dy = 1; dy >= -3; dy--) {
                    BlockPos n = cur.pos.add(dir[0], dy, dir[1]);
                    if (!allowed.test(n)) continue;
                    if (dy == 1 && (!passable(w, cur.pos.up(2)) || diag)) continue;
                    if (dy < 0) {
                        // спуск: над целевой клеткой до нашей высоты должно быть пусто
                        boolean clear = true;
                        for (int k = dy + 1; k <= 1; k++) if (!passable(w, n.up(k - dy))) clear = false;
                        if (!clear) continue;
                    }
                    if (!walkable(w, n)) continue;
                    // спрыгнуть на 1 — почти бесплатно; на 2-3 — дорого (оттуда может не быть выхода)
                    double cost = (diag ? 1.414 : 1.0) + (dy > 0 ? 0.6 : 0) + (dy == -1 ? 0.4 : 0) + (dy < -1 ? 0.4 + (-dy - 1) * 3.0 : 0);
                    double g = cur.g + cost;
                    Double prev = best.get(n);
                    if (prev != null && prev <= g) break;
                    best.put(n, g);
                    open.add(new Node(n, g, g + n.toCenterPos().distanceTo(goal), cur));
                    break; // по этому направлению берём первую подходящую высоту
                }
            }
        }
        return null;
    }

    private static final class Node {
        final BlockPos pos;
        final double g, f;
        final Node parent;

        Node(BlockPos pos, double g, double f, Node parent) {
            this.pos = pos;
            this.g = g;
            this.f = f;
            this.parent = parent;
        }
    }

    private static List<BlockPos> rebuild(Node end) {
        List<BlockPos> out = new ArrayList<>();
        for (Node n = end; n != null && n.parent != null; n = n.parent) out.add(n.pos);
        Collections.reverse(out);
        return out;
    }
}
