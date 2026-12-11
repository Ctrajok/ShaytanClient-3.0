package ctr.Shaytan.modules.render;

import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BindSetting;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

@FunctionAnnotation(name = "Zoom", desc = "Оптический зум с плавным FOV", type = Type.Render)
public class Zoom extends Function {

    private final BindSetting zoomKey = new BindSetting("Кнопка зума", GLFW.GLFW_KEY_C);
    private final SliderSetting zoomFov = new SliderSetting("Зум FOV", 30f, 10f, 90f, 1f);
    private final SliderSetting smoothSpeed = new SliderSetting("Скорость плавности", 8f, 1f, 20f, 1f);
    private final SliderSetting returnSmoothSpeed = new SliderSetting("Скорость возврата", 8f, 1f, 20f, 1f);
    private final SliderSetting zoomSensitivity = new SliderSetting("Чувствительность зума", 0.3f, 0.1f, 1.0f, 0.05f);
    private final BooleanSetting cinematic = new BooleanSetting("Плавная камера", false);

    /** 0 — обычный вид, 1 — полный зум. Меняется по реальному времени, а не по кадрам. */
    private float zoomProgress = 0f;
    private long lastUpdateNanos = -1L;
    private double originalSens = -1.0;
    private boolean cinematicApplied = false;
    private boolean cinematicPrevious = false;

    public Zoom() {
        addSettings(zoomKey, zoomFov, smoothSpeed, returnSmoothSpeed, zoomSensitivity, cinematic);
    }

    @Override
    public void onEvent(Event event) {
        // Вся логика сглаживания зума считается в getSmoothedFov из миксина GameRenderer
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        zoomProgress = 0f;
        lastUpdateNanos = -1L;
        if (mc != null && mc.options != null) {
            if (originalSens >= 0.0) {
                mc.options.getMouseSensitivity().setValue(originalSens);
            }
            if (cinematicApplied) {
                mc.options.smoothCameraEnabled = cinematicPrevious;
            }
        }
        originalSens = -1.0;
        cinematicApplied = false;
    }

    private boolean isZoomKeyDown() {
        if (mc.currentScreen != null) return false;
        long handle = mc.getWindow().getHandle();
        int keyCode = zoomKey.getKey();
        if (keyCode > 0) {
            return InputUtil.isKeyPressed(handle, keyCode);
        }
        // кнопки мыши хранятся как -(button + 2)
        if (keyCode <= -2) {
            return GLFW.glfwGetMouseButton(handle, -keyCode - 2) == GLFW.GLFW_PRESS;
        }
        return false;
    }

    public float getSmoothedFov(float vanillaFov, float tickDelta) {
        if (!state || mc == null || mc.world == null || mc.getWindow() == null || mc.options == null) {
            if (zoomProgress != 0f || originalSens >= 0.0 || cinematicApplied) reset();
            return vanillaFov;
        }

        boolean keyDown = isZoomKeyDown();

        // Шаг по реальному времени: одинаковая плавность на любом FPS,
        // повторные вызовы в одном кадре дают почти нулевой шаг и ничего не ломают.
        long now = System.nanoTime();
        float dt = lastUpdateNanos < 0L ? 0f : Math.min(0.05f, (now - lastUpdateNanos) / 1_000_000_000f);
        lastUpdateNanos = now;

        float target = keyDown ? 1f : 0f;
        float speed = (keyDown ? smoothSpeed.get().floatValue() : returnSmoothSpeed.get().floatValue()) * 1.5f;
        zoomProgress += (target - zoomProgress) * (1f - (float) Math.exp(-speed * dt));
        if (Math.abs(target - zoomProgress) < 0.0015f) zoomProgress = target;

        // Чувствительность мыши привязана к прогрессу зума
        if (zoomProgress > 0f) {
            if (originalSens < 0.0) {
                originalSens = mc.options.getMouseSensitivity().getValue();
            }
            double mul = 1.0 + (zoomSensitivity.get().doubleValue() - 1.0) * zoomProgress;
            mc.options.getMouseSensitivity().setValue(originalSens * mul);
        } else if (originalSens >= 0.0) {
            mc.options.getMouseSensitivity().setValue(originalSens);
            originalSens = -1.0;
        }

        // Кинематографичная камера на время зума
        if (cinematic.get() && keyDown) {
            if (!cinematicApplied) {
                cinematicPrevious = mc.options.smoothCameraEnabled;
                cinematicApplied = true;
            }
            mc.options.smoothCameraEnabled = true;
        } else if (cinematicApplied) {
            mc.options.smoothCameraEnabled = cinematicPrevious;
            cinematicApplied = false;
        }

        if (zoomProgress <= 0f) return vanillaFov;

        float targetFov = Math.min(vanillaFov, zoomFov.get().floatValue());
        // ease-in-out поверх экспоненты — мягкий старт и мягкая остановка
        float eased = zoomProgress * zoomProgress * (3f - 2f * zoomProgress);
        return vanillaFov + (targetFov - vanillaFov) * eased;
    }
}
