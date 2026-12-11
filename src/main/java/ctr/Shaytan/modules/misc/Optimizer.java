package ctr.Shaytan.modules.misc;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.particle.Particle;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

/**
 * Оптимизация: отсечение лишнего рендера и сглаживание кадров.
 *
 * - Сущности дальше N блоков не рисуются (игроки — всегда): толпы мобов и дроп на фермах
 *   больше не съедают кадры.
 * - Блок-сущности (таблички, сундуки, баннеры, головы) дальше N блоков не рисуются —
 *   это одна из самых дорогих вещей на спавнах серверов.
 * - Лимит новых частиц за тик: взрывы, зелья и фермы не дают провалов FPS.
 * - Повышенный приоритет потока игры: ОС реже вытесняет рендер, меньше микрофризов.
 * - Облака выкл., быстрая графика, без VSync — по желанию.
 *
 * Принудительный System.gc() из старой версии убран: он сам вызывал фриз на сотни мс.
 */
@FunctionAnnotation(name = "Optimizer", desc = "Больше FPS: отсечение дальнего рендера, лимит частиц, без фризов", type = Type.Misc)
public class Optimizer extends Function {
    public static Optimizer INSTANCE;

    private final SliderSetting entityDistance = new SliderSetting("Дальность сущностей", 64, 16, 128, 4);
    private final SliderSetting blockEntityDistance = new SliderSetting("Дальность табличек/сундуков", 40, 8, 96, 4);
    private final SliderSetting particleLimit = new SliderSetting("Частиц за тик", 120, 20, 500, 10);
    private final BooleanSetting threadPriority = new BooleanSetting("Приоритет игры", true, "Меньше микрофризов от фоновых программ");
    private final BooleanSetting graphics = new BooleanSetting("Быстрая графика", false);
    private final BooleanSetting clouds = new BooleanSetting("Без облаков", false, "Не действует, если в модуле World облака \"Всегда\"");
    private final BooleanSetting boostFPS = new BooleanSetting("Без VSync и лимита FPS", true);

    private static int particlesThisTick = 0;
    private boolean prioritySet = false;

    public Optimizer() {
        INSTANCE = this;
        addSettings(entityDistance, blockEntityDistance, particleLimit, threadPriority, graphics, clouds, boostFPS);
    }

    @Override
    protected void onDisable() {
        if (prioritySet) Thread.currentThread().setPriority(Thread.NORM_PRIORITY);
        prioritySet = false;
        super.onDisable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate)) return;
        if (threadPriority.get() && !prioritySet) {
            // событие приходит в потоке рендера — его и поднимаем
            Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
            prioritySet = true;
        }
        var world = ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.customWorld;
        if (clouds.get() && (world == null || !world.forcesClouds()) && mc.options.getCloudRenderMode().getValue() != CloudRenderMode.OFF) {
            mc.options.getCloudRenderMode().setValue(CloudRenderMode.OFF);
        }
        if (graphics.get() && mc.options.getGraphicsMode().getValue() != GraphicsMode.FAST) {
            mc.options.getGraphicsMode().setValue(GraphicsMode.FAST);
        }
        if (boostFPS.get()) {
            if (mc.options.getEnableVsync().getValue()) mc.options.getEnableVsync().setValue(false);
            if (mc.options.getMaxFps().getValue() < 260) mc.options.getMaxFps().setValue(260);
        }
    }

    private static boolean active() {
        return INSTANCE != null && INSTANCE.state && !ctr.Shaytan.manager.ClientManager.legitMode;
    }

    /** @param x,y,z позиция камеры */
    public static boolean cullEntity(Entity e, double x, double y, double z) {
        if (!active() || e instanceof PlayerEntity || e == mc.getCameraEntity() || e.isGlowing()) return false;
        double d = INSTANCE.entityDistance.get().doubleValue();
        return e.squaredDistanceTo(x, y, z) > d * d;
    }

    public static boolean cullBlockEntity(BlockEntity be) {
        if (!active() || mc.gameRenderer == null) return false;
        var cam = mc.gameRenderer.getCamera().getPos();
        double d = INSTANCE.blockEntityDistance.get().doubleValue();
        return be.getPos().getSquaredDistance(cam) > d * d;
    }

    public static boolean dropParticle(Particle p) {
        if (!active()) return false;
        return ++particlesThisTick > INSTANCE.particleLimit.get().intValue();
    }

    public static void particleTick() {
        particlesThisTick = 0;
    }
}
