package ctr.Shaytan.modules.misc;

import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.input.EventKeyBoard;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.player.TimerUtil;

import java.util.concurrent.ThreadLocalRandom;

@FunctionAnnotation(name = "AntiAFK", desc = "Рандомные движения и повороты, чтобы не кикало за AFK", type = Type.Misc)
public class AntiAFK extends Function {

    private final SliderSetting minDelay = new SliderSetting("Мин. задержка (сек)", 30f, 5f, 300f, 1f);
    private final SliderSetting maxDelay = new SliderSetting("Макс. задержка (сек)", 60f, 5f, 600f, 1f);
    private final SliderSetting actionDuration = new SliderSetting("Длительность (сек)", 2f, 0.5f, 5f, 0.5f);

    private final BooleanSetting move = new BooleanSetting("Движение", true);
    private final BooleanSetting rotate = new BooleanSetting("Повороты головы", true);
    private final BooleanSetting jump = new BooleanSetting("Прыжки", false);
    private final BooleanSetting onlyWhenIdle = new BooleanSetting("Только когда стою", true);

    private final TimerUtil delayTimer = new TimerUtil();
    private final TimerUtil actionTimer = new TimerUtil();

    private long nextDelayMs = 30_000L;
    private boolean actionActive = false;

    private float afkForward = 0f;
    private float afkStrafe = 0f;
    private boolean afkJump = false;

    private long lastRealInputTime = System.currentTimeMillis();

    public AntiAFK() {
        addSettings(minDelay, maxDelay, actionDuration, move, rotate, jump, onlyWhenIdle);
    }

    @Override
    protected void onEnable() {
        delayTimer.reset();
        actionTimer.reset();
        scheduleNextDelay();
        actionActive = false;
    }

    @Override
    protected void onDisable() {
        actionActive = false;
        afkForward = 0f;
        afkStrafe = 0f;
        afkJump = false;
    }

    @Override
    public void onEvent(Event event) {
        if (!state || mc == null || mc.player == null) return;

        if (event instanceof EventKeyBoard input) {
            handleKeyboard(input);
        }

        if (event instanceof EventUpdate) {
            handleUpdate();
        }
    }

    private void handleKeyboard(EventKeyBoard input) {
        boolean anyRealInput = input.getMovementForward() != 0
                || input.getMovementStrafe() != 0
                || input.isJump()
                || input.isSneak();

        long now = System.currentTimeMillis();
        if (anyRealInput) {
            lastRealInputTime = now;
            if (onlyWhenIdle.get()) {
                if (actionActive) {
                    actionActive = false;
                    delayTimer.reset();
                    scheduleNextDelay();
                }
            }
        }

        if (!actionActive) {
            long idleMs = now - lastRealInputTime;
            if (onlyWhenIdle.get() && idleMs < 1000L) {
                return;
            }

            if (delayTimer.hasTimeElapsed(nextDelayMs)) {
                startRandomAction();
            }
        }

        if (actionActive) {
            // Движение подменяем только если оно включено настройкой
            if (move.get()) {
                input.setMovementForward(afkForward);
                input.setMovementStrafe(afkStrafe);
                // Специально активируем спринт, чтобы AntiAFK работал в паре с AutoSprint
                input.setSprint(true);
            }

            // Прыжки должны работать независимо от движения
            if (jump.get()) {
                input.setJump(afkJump);
            }
        }
    }

    private void handleUpdate() {
        if (!actionActive) return;

        long actionMs = (long) (actionDuration.get().floatValue() * 1000L);
        if (actionTimer.hasTimeElapsed(actionMs)) {
            actionActive = false;
            delayTimer.reset();
            scheduleNextDelay();
            afkForward = 0f;
            afkStrafe = 0f;
            afkJump = false;
            return;
        }

        if (rotate.get()) {
            ThreadLocalRandom rand = ThreadLocalRandom.current();

            float yaw = mc.player.getYaw();
            float pitch = mc.player.getPitch();

            float yawDelta = -2.0f + rand.nextFloat() * 4.0f;   // [-2; 2]
            float pitchDelta = -1.0f + rand.nextFloat() * 2.0f; // [-1; 1]

            yaw += yawDelta;
            pitch = MathHelper.clamp(pitch + pitchDelta, -75.0f, 75.0f);

            mc.player.setYaw(yaw);
            mc.player.setPitch(pitch);
        }
    }

    private void startRandomAction() {
        ThreadLocalRandom rand = ThreadLocalRandom.current();

        actionActive = true;
        actionTimer.reset();

        if (move.get()) {
            int dir = rand.nextInt(4); // 0 - вперёд, 1 - назад, 2 - вправо, 3 - влево
            switch (dir) {
                case 0 -> {
                    afkForward = 1.0f;
                    afkStrafe = 0f;
                }
                case 1 -> {
                    afkForward = -1.0f;
                    afkStrafe = 0f;
                }
                case 2 -> {
                    afkForward = 0f;
                    afkStrafe = 1.0f;
                }
                case 3 -> {
                    afkForward = 0f;
                    afkStrafe = -1.0f;
                }
            }
        } else {
            afkForward = 0f;
            afkStrafe = 0f;
        }

        afkJump = jump.get();
    }

    private void scheduleNextDelay() {
        float minSec = minDelay.get().floatValue();
        float maxSec = maxDelay.get().floatValue();

        if (maxSec < minSec) {
            float tmp = minSec;
            minSec = maxSec;
            maxSec = tmp;
        }

        long minMs = (long) (minSec * 1000L);
        long maxMs = (long) (maxSec * 1000L);
        long diff = maxMs - minMs;

        long extra = diff <= 0 ? 0 : ThreadLocalRandom.current().nextLong(diff + 1);
        nextDelayMs = minMs + extra;
    }
}
