package ctr.Shaytan.modules.player;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.manager.notificationManager.NotificationType;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.bot.BotMover;
import ctr.Shaytan.util.bot.BotPath;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.util.*;

/**
 * AutoFarm: фармит мобов вокруг точки, где его включили.
 *
 * - Не отходит от точки старта дальше радиуса (по умолчанию 30 блоков), путь ищется
 *   по высотам с обходом обрывов и опасных блоков (см. BotPath).
 * - Выбирает в хотбаре оружие с наибольшим реальным уроном (атрибуты + Острота/Небесная кара/Бич).
 * - Заранее считает, за сколько критов умрёт моб (с учётом его брони), и бьёт критами в прыжке:
 *   прыжок рассчитан по кулдауну, удар — только в падении и только когда луч взгляда в хитбоксе.
 * - Камера поворачивается плавно каждый кадр, как у человека (скорость настраивается).
 * - У обрыва приседает, за мобами в каньон не прыгает; упал в яму — выкапывает ступеньку или строит столб.
 * - Криперы: ударил → сразу отбежал на безопасное расстояние → вернулся и добил.
 * - Останавливается по таймеру, при низком здоровье или при выключении.
 */
@FunctionAnnotation(name = "AutoFarm", desc = "Фармит мобов вокруг точки старта критами", type = Type.Player,
        keywords = {"фарм", "мобы", "автофарм", "farm"})
public class AutoFarm extends Function {
    private final SliderSetting radius = new SliderSetting("Радиус от старта", 30, 5, 30, 1);
    private final MultiSetting targets = new MultiSetting("Цели", List.of("Враждебные"), new String[]{"Враждебные", "Мирные"});
    private final BooleanSetting onlyCrits = new BooleanSetting("Только криты", true, "Бить только в падении после прыжка");
    private final SliderSetting turnSpeed = new SliderSetting("Скорость поворота", 12, 4, 25, 1);
    private final BooleanSetting creeperKite = new BooleanSetting("Отскок от криперов", true, "Ударил — отбежал — вернулся");
    private final BooleanSetting autoWeapon = new BooleanSetting("Лучшее оружие", true);
    private final BooleanSetting edgeSafe = new BooleanSetting("Не падать с обрывов", true, "Приседать у края, не гнаться за мобами вниз");
    private final SliderSetting timer = new SliderSetting("Таймер (мин, 0 — без)", 0, 0, 180, 1);
    private final SliderSetting stopHp = new SliderSetting("Стоп при HP ниже", 6, 0, 19, 1);
    private final BooleanSetting showCalc = new BooleanSetting("Показывать расчёт", true);
    private final BooleanSetting pickup = new BooleanSetting("Подбирать дроп", true, "Собирать предметы, выпавшие с мобов");
    private final SliderSetting creeperRadius = new SliderSetting("Дистанция от крипера", 5, 3, 9, 0.5);
    private final BooleanSetting crowdFlee = new BooleanSetting("Уходить от толпы", true, "При низком HP не лезть в 3+ мобов");

    private enum State {SEEK, FIGHT, RETREAT, HOME, ESCAPE, LOOT}

    private final BotMover mover = new BotMover();
    private Vec3d anchor;
    private long startedAt;
    private State state = State.SEEK;
    private LivingEntity target;
    private int repathCooldown = 0;
    private long retreatUntil = 0L;
    private final Map<Integer, Long> blacklist = new HashMap<>();
    private int hitsNeeded = 0;
    private int groundTicks = 0;
    private long escapeFailUntil = 0L;
    /** От кого убегаем (крипер или центр толпы). */
    private Entity threat = null;
    private Vec3d threatPos = null;
    private ItemEntity loot = null;
    private final Map<Integer, Long> lootBlacklist = new HashMap<>();
    private long lootSince = 0L;

    public AutoFarm() {
        addSettings(radius, targets, onlyCrits, turnSpeed, creeperKite, creeperRadius, crowdFlee, pickup, autoWeapon, edgeSafe, timer, stopHp, showCalc);
    }

    @Override
    protected void onEnable() {
        if (mc.player == null) {
            setState(false);
            return;
        }
        anchor = mc.player.getPos();
        startedAt = System.currentTimeMillis();
        state = State.SEEK;
        target = null;
        blacklist.clear();
        lootBlacklist.clear();
        loot = null;
        threat = null;
        mover.resetEscape();
        Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoFarm", "Точка старта запомнена, радиус " + radius.get().intValue() + " блоков", 3);
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        mover.stop();
        target = null;
        BotMover.turnSpeed = 11f;
        super.onDisable();
    }

    private boolean inZone(BlockPos p) {
        if (anchor == null) return false;
        double dx = p.getX() + 0.5 - anchor.x, dz = p.getZ() + 0.5 - anchor.z;
        return dx * dx + dz * dz <= radius.get().doubleValue() * radius.get().doubleValue() && Math.abs(p.getY() - anchor.y) <= 12;
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventRender3D) {
            BotMover.frame();
            return;
        }
        if (event instanceof EventRender2D r && showCalc.get()) renderInfo(r);
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || anchor == null) return;
        BotMover.turnSpeed = turnSpeed.get().floatValue();

        if (timer.get().intValue() > 0 && System.currentTimeMillis() - startedAt > timer.get().longValue() * 60_000L) {
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoFarm", "Время вышло — остановлен", 4);
            setState(false);
            return;
        }
        if (mc.player.getHealth() < stopHp.get().floatValue()) {
            Manager.NOTIFICATION_MANAGER.add(NotificationType.INFO, "AutoFarm", "Мало здоровья — остановлен", 4);
            setState(false);
            return;
        }
        if (mc.currentScreen != null || mc.player.isDead()) {
            mover.release();
            return;
        }
        if (AutoEat.eating) {
            // едим — стоим на месте, но у края всё равно приседаем
            mover.stop();
            if (edgeSafe.get()) mover.edgeGuard();
            return;
        }
        if (repathCooldown > 0) repathCooldown--;
        groundTicks = mc.player.isOnGround() ? groundTicks + 1 : 0;
        long now = System.currentTimeMillis();
        blacklist.values().removeIf(t -> t < now);

        if (target != null && (!target.isAlive() || target.isRemoved() || !inZone(target.getBlockPos()) || !safeTarget(target))) target = null;

        // застряли в яме — сначала выбираемся (ступенька в стене или столб из блоков)
        if (state == State.ESCAPE) {
            boolean pit = mover.inPit();
            if (!pit || !mover.escape()) {
                if (pit) escapeFailUntil = now + 10_000L; // выбраться не вышло — не долбимся каждый тик
                state = State.SEEK;
                mover.stop();
                mover.resetEscape();
                repathCooldown = 0;
            }
            return;
        }
        if (now > escapeFailUntil && mover.inPit() && groundTicks > 10) {
            state = State.ESCAPE;
            mover.stop();
            mover.resetEscape();
            return;
        }

        lootBlacklist.values().removeIf(t -> t < now);

        // 1. угрозы важнее всего: шипящий/подкравшийся крипер, толпа при низком HP
        if (state != State.RETREAT && assessThreats(now)) return;
        if (state == State.RETREAT) {
            retreat(now);
            return;
        }

        // 2. выбор действия: цель рядом — бьём; иначе собираем дроп; иначе идём к цели; иначе домой
        LivingEntity best = findTarget();
        if (target == null || (best != null && best != target && score(best) + 3 < score(target))) target = best;
        double targetDist = target == null ? Double.MAX_VALUE : mc.player.distanceTo(target);

        if (pickup.get() && (target == null || targetDist > 6) && collectLoot(now)) return;
        if (state == State.LOOT) {
            loot = null;
            mover.stop();
            state = State.SEEK;
        }
        if (target == null) {
            goHome();
        } else {
            fight();
        }
    }

    // ---------------------------------------------------------------- ИИ: угрозы

    /**
     * Ищем опасность. Крипер, который шипит (или подошёл вплотную, пока мы бьём другого моба), —
     * немедленный отход. Если крипер подошёл, но не шипит и умрёт с одного крита — переключаемся на него.
     * @return true — начали убегать (тик потрачен).
     */
    private boolean assessThreats(long now) {
        CreeperEntity danger = null;
        double dangerD = Double.MAX_VALUE;
        double flee = creeperRadius.get().doubleValue();
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof CreeperEntity c) || !c.isAlive()) continue;
            double d = mc.player.distanceTo(c);
            if (d > flee + 3) continue;
            boolean fusing = c.getFuseSpeed() > 0 || c.getClientFuseTime(1f) > 0.02f;
            boolean close = d < Math.min(3.2, flee);
            if (fusing && d < flee + 1.5 || close && target != c) {
                if (d < dangerD) {
                    dangerD = d;
                    danger = c;
                }
            }
        }
        if (danger != null) {
            // не шипит и падает с одного удара, удар готов — проще убить, чем бегать
            boolean fusing = danger.getFuseSpeed() > 0 || danger.getClientFuseTime(1f) > 0.02f;
            if (!fusing && critsToKill(danger) <= 1 && mc.player.getAttackCooldownProgress(0.5f) > 0.8f && dangerD < 3.6) {
                target = danger;
                return false;
            }
            startRetreat(danger, now, 2600L);
            return true;
        }

        // толпа: при низком HP не стоим среди 3+ враждебных мобов
        if (crowdFlee.get() && mc.player.getHealth() <= mc.player.getMaxHealth() * 0.5f) {
            int n = 0;
            double cx = 0, cz = 0;
            for (Entity e : mc.world.getEntities()) {
                if (e instanceof Monster && e.isAlive() && mc.player.squaredDistanceTo(e) < 16) {
                    n++;
                    cx += e.getX();
                    cz += e.getZ();
                }
            }
            if (n >= 3) {
                threat = null;
                threatPos = new Vec3d(cx / n, mc.player.getY(), cz / n);
                state = State.RETREAT;
                retreatUntil = now + 2000L;
                mover.stop();
                return true;
            }
        }
        return false;
    }

    private void startRetreat(Entity from, long now, long ms) {
        threat = from;
        threatPos = from.getPos();
        state = State.RETREAT;
        retreatUntil = now + ms;
        mover.stop();
    }

    /** Чем меньше — тем приоритетнее: близко, мало HP, крипер рядом — убить первым. */
    private double score(LivingEntity e) {
        double s = mc.player.distanceTo(e);
        s += Math.abs(e.getY() - mc.player.getY()) * 1.5;
        s -= (1f - e.getHealth() / Math.max(1f, e.getMaxHealth())) * 3;
        if (e.hurtTime > 0) s -= 1.5; // уже начали бить — добиваем
        if (e instanceof CreeperEntity && s < 6) s -= 2;
        return s;
    }

    // ---------------------------------------------------------------- ИИ: дроп

    private boolean canFit(ItemStack stack) {
        var inv = mc.player.getInventory();
        return inv.getEmptySlot() != -1 || inv.getOccupiedSlotWithRoomForStack(stack) != -1;
    }

    /** Подбираем выпавшие предметы в зоне (ближайшие, на безопасной земле, если влезут в инвентарь). */
    private boolean collectLoot(long now) {
        if (loot != null && (!loot.isAlive() || loot.isRemoved() || lootBlacklist.containsKey(loot.getId()))) loot = null;
        if (loot == null) {
            double bestD = 24 * 24;
            for (Entity e : mc.world.getEntities()) {
                if (!(e instanceof ItemEntity it) || !it.isAlive() || lootBlacklist.containsKey(it.getId())) continue;
                if (!inZone(it.getBlockPos()) || !canFit(it.getStack())) continue;
                if (it.isInLava() || it.isTouchingWater() && edgeSafe.get()) continue;
                if (edgeSafe.get() && (it.getY() < mc.player.getY() - 3.2 || !BotMover.safeGround(mc.world, it.getX(), it.getY(), it.getZ()))) continue;
                double d = mc.player.squaredDistanceTo(it);
                if (d < bestD) {
                    bestD = d;
                    loot = it;
                }
            }
            if (loot == null) return false;
            lootSince = now;
            mover.stop();
        }
        state = State.LOOT;
        if (now - lootSince > 12_000L) {
            // не получается подобрать — забываем про этот предмет
            lootBlacklist.put(loot.getId(), now + 30_000L);
            loot = null;
            mover.stop();
            return false;
        }
        double d = mc.player.getPos().distanceTo(loot.getPos());
        if (d < 0.9) {
            // стоим на предмете — он сейчас подберётся (у свежего дропа задержка подбора)
            mover.stop();
            if (edgeSafe.get()) mover.edgeGuard();
            return true;
        }
        if (d < 2.2 && Math.abs(loot.getY() - mc.player.getY()) < 1.0) {
            // совсем рядом — без пути, просто подшагнуть
            mover.stop();
            BotMover.aimAngles(BotMover.anglesTo(loot.getPos())[0], 25f);
            boolean safe = !edgeSafe.get() || BotMover.safeGround(mc.world, loot.getX(), mc.player.getY(), loot.getZ());
            // WASD к предмету сразу, не дожидаясь, пока камера довернётся (раньше бот замирал на развороте)
            if (safe) mover.steerKeys(loot.getPos(), 0.2);
            else mover.stopWalking();
            if (edgeSafe.get()) mover.edgeGuard();
            return true;
        }
        if (!mover.hasPath() || mover.wasStuck()) {
            if (repathCooldown > 0) {
                mover.tick();
                return true;
            }
            mover.sprint = d > 5;
            if (!mover.pathTo(loot.getPos(), 0.8, this::inZone)) {
                lootBlacklist.put(loot.getId(), now + 20_000L);
                loot = null;
                return false;
            }
            repathCooldown = 10;
        }
        mover.tick();
        return true;
    }

    /** Цель, за которой не надо прыгать в каньон: стоит на безопасной земле и не сильно ниже нас. */
    private boolean safeTarget(LivingEntity e) {
        if (!edgeSafe.get()) return true;
        if (e.isTouchingWater() || e.isInLava()) return false;
        if (e.getY() < mc.player.getY() - 3.2) return false;
        return !e.isOnGround() || BotMover.safeGround(mc.world, e.getX(), e.getY(), e.getZ());
    }

    private LivingEntity findTarget() {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || e == mc.player || !le.isAlive() || blacklist.containsKey(e.getId())) continue;
            boolean hostile = e instanceof Monster;
            boolean passive = e instanceof AnimalEntity && !(e instanceof TameableEntity t && t.isTamed()) && !e.hasCustomName();
            if (!(hostile && targets.get("Враждебные")) && !(passive && targets.get("Мирные"))) continue;
            if (!inZone(e.getBlockPos()) || !safeTarget(le)) continue;
            double d = mc.player.squaredDistanceTo(e);
            if (d < bestD) {
                bestD = d;
                best = le;
            }
        }
        return best;
    }

    private void goHome() {
        state = State.HOME;
        if (mc.player.getPos().squaredDistanceTo(anchor) < 4) {
            mover.stop();
            if (edgeSafe.get()) mover.edgeGuard();
            return;
        }
        if (!mover.hasPath() && repathCooldown == 0) {
            mover.sprint = true;
            boolean stuckBefore = mover.wasStuck();
            if (!mover.pathTo(anchor, 1.5, this::inZone)) {
                repathCooldown = 20;
                if (stuckBefore) {
                    state = State.ESCAPE;
                    mover.resetEscape();
                }
            }
        }
        mover.tick();
    }

    private void fight() {
        state = State.FIGHT;
        if (autoWeapon.get()) selectBestWeapon(target);
        hitsNeeded = critsToKill(target);
        Vec3d aimPoint = aimPoint(target);
        double dist = mc.player.getEyePos().distanceTo(closestPoint(target));

        if (dist > 3.6) {
            // подходим по пути
            if ((!mover.hasPath() || mover.pathEnd() == null || mover.pathEnd().getSquaredDistance(target.getBlockPos()) > 4) && repathCooldown == 0) {
                mover.sprint = true;
                boolean stuckBefore = mover.wasStuck();
                if (!mover.pathTo(target.getPos(), 2.2, this::inZone)) {
                    // недостижим (за обрывом/в воде) — пропускаем на время
                    blacklist.put(target.getId(), System.currentTimeMillis() + 8000L);
                    target = null;
                    mover.stop();
                    if (stuckBefore) {
                        state = State.ESCAPE;
                        mover.resetEscape();
                    }
                    return;
                }
                repathCooldown = 10;
            }
            mover.tick();
            return;
        }

        // ближний бой: путь не нужен, плавно ведём прицел (как киллаура) и подшагиваем
        mover.stop();
        BotMover.aim(aimPoint);
        boolean closeEnough = dist <= 2.85;
        boolean safeStep = !edgeSafe.get() || BotMover.safeGround(mc.world,
                mc.player.getX() + (target.getX() - mc.player.getX()) * 0.35, mc.player.getY(),
                mc.player.getZ() + (target.getZ() - mc.player.getZ()) * 0.35);
        boolean facingTarget = BotMover.facing(target.getBoundingBox().getCenter(), 35f);
        mover.set(mc.options.forwardKey, !closeEnough && safeStep && facingTarget && mc.player.isOnGround());
        mover.set(mc.options.sprintKey, false);
        mc.player.setSprinting(false);
        if (edgeSafe.get()) mover.edgeGuard();

        float cd = mc.player.getAttackCooldownProgress(0.5f);
        float perTick = Math.max(1f, mc.player.getAttackCooldownProgressPerTick());
        float ticksLeft = (1f - cd) * perTick;

        if (onlyCrits.get() && canCrit()) {
            if (mc.player.isOnGround()) {
                // прыгаем заранее, чтобы падение совпало с готовым ударом; не прыгаем с разгона у края
                double hv = mc.player.getVelocity().horizontalLengthSquared();
                boolean nearEdge = edgeSafe.get() && mc.options.sneakKey.isPressed();
                boolean jumpOk = ticksLeft <= 7.5f && dist <= 3.4 && groundTicks >= 2 && hv < (nearEdge ? 0.0004 : 0.02);
                mover.set(mc.options.jumpKey, jumpOk);
                return;
            }
            mover.set(mc.options.jumpKey, false);
            boolean falling = mc.player.getVelocity().y < -0.04 && mc.player.fallDistance > 0f;
            if (!falling || cd < 0.93f) return;
        } else {
            // в воде/паутине/на лестнице крит невозможен — бьём обычным ударом
            mover.set(mc.options.jumpKey, false);
            if (cd < 0.93f) return;
        }
        if (dist > 3.0 || !rayHits(target)) return;
        mc.interactionManager.attackEntity(mc.player, target);
        mc.player.swingHand(Hand.MAIN_HAND);

        if (target instanceof CreeperEntity && creeperKite.get() && hitsNeeded > 1) {
            startRetreat(target, System.currentTimeMillis(), 2200L);
        }
    }

    /** Ванильные условия крита (кроме самого падения). */
    private boolean canCrit() {
        var p = mc.player;
        return !p.isTouchingWater() && !p.isInLava() && !p.isClimbing() && !p.hasVehicle()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasStatusEffect(StatusEffects.LEVITATION)
                && !p.getAbilities().flying
                && !(mc.world.getBlockState(p.getBlockPos()).getBlock() instanceof net.minecraft.block.CobwebBlock)
                && BotPath.passable(mc.world, p.getBlockPos().up(2));
    }

    /** Точка прицеливания: ближайшая к глазам точка хитбокса, чуть внутрь и с лёгким "человеческим" дрейфом. */
    private Vec3d aimPoint(LivingEntity e) {
        Box box = e.getBoundingBox().contract(e.getWidth() * 0.2, e.getHeight() * 0.15, e.getWidth() * 0.2);
        Vec3d eye = mc.player.getEyePos();
        double t = System.currentTimeMillis() / 1000.0;
        double y = MathHelper.clamp(eye.y, box.minY, box.maxY) + Math.sin(t * 1.7) * e.getHeight() * 0.06;
        return new Vec3d(
                MathHelper.clamp(eye.x, box.minX, box.maxX) + Math.sin(t * 2.3) * 0.04,
                MathHelper.clamp(y, box.minY, box.maxY),
                MathHelper.clamp(eye.z, box.minZ, box.maxZ) + Math.cos(t * 2.1) * 0.04);
    }

    /** Луч взгляда реально попадает в хитбокс цели. */
    private boolean rayHits(LivingEntity e) {
        Vec3d eye = mc.player.getEyePos();
        Vec3d look = mc.player.getRotationVec(1f);
        Box box = e.getBoundingBox().expand(e.getTargetingMargin() + 0.05);
        if (box.contains(eye)) return true;
        return box.raycast(eye, eye.add(look.multiply(3.2))).isPresent();
    }

    /** Отбегаем от крипера на безопасное расстояние, потом возвращаемся добить. */
    private void retreat(long now) {
        if (threat != null) {
            if (!threat.isAlive() || threat.isRemoved()) {
                // взорвался/умер — опасность миновала
                threat = null;
                state = State.SEEK;
                mover.stop();
                return;
            }
            threatPos = threat.getPos();
        }
        if (threatPos == null) {
            state = State.SEEK;
            return;
        }
        double d = Math.sqrt(mc.player.squaredDistanceTo(threatPos.x, mc.player.getY(), threatPos.z));
        boolean calm = !(threat instanceof CreeperEntity c) || c.getFuseSpeed() <= 0 && c.getClientFuseTime(1f) < 0.05f;
        double safeD = creeperRadius.get().doubleValue() + 1.5;
        if ((d > safeD && calm && now > retreatUntil - 1500L) || now > retreatUntil + 3000L) {
            state = State.SEEK;
            threat = null;
            mover.stop();
            return;
        }
        // уходим и при этом следим за угрозой: если она подошла ближе — перестраиваем путь
        if (mover.hasPath() && d < 2.5 && mover.pathEnd() != null
                && mover.pathEnd().toCenterPos().squaredDistanceTo(threatPos) < 9) mover.stop();
        if (!mover.hasPath()) {
            Vec3d away = mc.player.getPos().subtract(threatPos).multiply(1, 0, 1);
            if (away.lengthSquared() < 1e-4) away = new Vec3d(1, 0, 0);
            away = away.normalize();
            boolean ok = false;
            // пробуем прямо от крипера, потом в стороны — путь не выйдет за зону и не уйдёт с обрыва
            for (double angle : new double[]{0, 45, -45, 90, -90}) {
                Vec3d dir = away.rotateY((float) Math.toRadians(angle));
                Vec3d goal = mc.player.getPos().add(dir.multiply(7));
                if (mover.pathTo(goal, 2.0, this::inZone)) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                // бежать некуда — пятимся, глядя на угрозу, но не с обрыва
                BotMover.aim(threat != null ? threat.getBoundingBox().getCenter() : threatPos.add(0, 1.5, 0));
                Vec3d back = mc.player.getPos().add(away.multiply(0.8));
                mover.set(mc.options.backKey, !edgeSafe.get() || BotMover.safeGround(mc.world, back.x, mc.player.getY(), back.z));
                if (edgeSafe.get()) mover.edgeGuard();
                return;
            }
        }
        mover.sprint = true;
        mover.tick();
    }

    // ---------------------------------------------------------------- расчёт урона

    /** Сколько критов нужно, чтобы убить моба текущим оружием (с учётом его брони). */
    private int critsToKill(LivingEntity t) {
        ItemStack weapon = mc.player.getMainHandStack();
        double base = mc.player.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
        double crit = base * 1.5 + enchantBonus(weapon, t);
        double armor = t.getArmor();
        double tough = t.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
        double reduced = crit * (1 - Math.min(20, Math.max(armor / 5, armor - 4 * crit / (tough + 8))) / 25);
        double hp = t.getHealth() + t.getAbsorptionAmount();
        return Math.max(1, (int) Math.ceil(hp / Math.max(0.5, reduced)));
    }

    private static double enchantBonus(ItemStack stack, LivingEntity t) {
        double bonus = 0;
        for (Object2IntMap.Entry<RegistryEntry<Enchantment>> e : stack.getEnchantments().getEnchantmentEntries()) {
            RegistryEntry<Enchantment> ench = e.getKey();
            int lvl = e.getIntValue();
            if (ench.matchesKey(Enchantments.SHARPNESS)) bonus += 0.5 * lvl + 0.5;
            else if (ench.matchesKey(Enchantments.SMITE) && t.getType().isIn(EntityTypeTags.SENSITIVE_TO_SMITE)) bonus += 2.5 * lvl;
            else if (ench.matchesKey(Enchantments.BANE_OF_ARTHROPODS) && t.getType().isIn(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)) bonus += 2.5 * lvl;
        }
        return bonus;
    }

    /** Урон предмета: базовый урон кулака + модификатор атаки предмета + чары против этого моба. */
    private static double weaponDamage(ItemStack stack, LivingEntity t) {
        double dmg = 1.0;
        AttributeModifiersComponent mods = stack.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        for (AttributeModifiersComponent.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE) && entry.modifier().operation() == EntityAttributeModifier.Operation.ADD_VALUE) {
                dmg += entry.modifier().value();
            }
        }
        return dmg + enchantBonus(stack, t);
    }

    private void selectBestWeapon(LivingEntity t) {
        int best = -1;
        double bestDmg = weaponDamage(mc.player.getMainHandStack(), t) + 0.01;
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            double d = weaponDamage(s, t);
            if (d > bestDmg) {
                bestDmg = d;
                best = i;
            }
        }
        if (best >= 0) mc.player.getInventory().selectedSlot = best;
    }

    private Vec3d closestPoint(Entity e) {
        Vec3d eye = mc.player.getEyePos();
        var box = e.getBoundingBox();
        return new Vec3d(MathHelper.clamp(eye.x, box.minX, box.maxX), MathHelper.clamp(eye.y, box.minY, box.maxY), MathHelper.clamp(eye.z, box.minZ, box.maxZ));
    }

    // ---------------------------------------------------------------- инфо

    private void renderInfo(EventRender2D e) {
        if (target == null || mc.player == null) return;
        RenderFonts f = FontUtils.sf_medium[12];
        if (f == null) return;
        Vec3d sp = RenderUtil.render3D.worldSpaceToScreenSpace(target.getLerpedPos(mc.getRenderTickCounter().getTickDelta(true)).add(0, target.getHeight() + 0.6, 0));
        if (sp.z <= 0 || sp.z >= 1) return;
        String text = "~" + hitsNeeded + " " + (hitsNeeded == 1 ? "крит" : hitsNeeded < 5 ? "крита" : "критов")
                + (state == State.RETREAT ? "  ·  отход" : state == State.LOOT ? "  ·  дроп" : "");
        MatrixStack m = e.getMatrixStack();
        float w = f.getWidth(text) + 10, h = 11;
        float x = (float) sp.x - w / 2, y = (float) sp.y - h;
        RenderUtil.drawRoundedRect(m, x, y, w, h, 3, 0xC00B0C11);
        RenderUtil.drawRoundedBorder(m, x, y, w, h, 3, 0.25f, ColorUtil.applyAlpha(ColorUtil.getColorStyle(30) | 0xFF000000, 0.6f));
        f.drawLeftAligned(m, text, x + 5, y + (h - f.getHeight()) / 2f + 0.5f, 0xFFF2F3F6);
    }
}
