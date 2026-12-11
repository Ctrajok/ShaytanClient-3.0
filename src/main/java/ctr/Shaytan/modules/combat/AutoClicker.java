package ctr.Shaytan.modules.combat;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.AmbientEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.player.AutoEat;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Умный автокликер: бьёт того, на кого смотришь (как обычный клик, без поворотов),
 * и только когда оружие "перезарядилось" — меч, топор, трезубец бьют на полную силу.
 * Пока AutoEat ест или ты что-то используешь (еда, щит, лук) — ждёт.
 * Вместе с KeepFocus можно свернуть игру и оставить фармить мобов.
 */
@FunctionAnnotation(name = "AutoClicker", desc = "Сам бьёт цель под прицелом по кулдауну оружия", type = Type.Combat,
        keywords = {"кликер", "автокликер", "клик", "бить", "атака", "мобы", "ферма", "clicker", "autoclicker", "attack", "afk"})
public class AutoClicker extends Function {
    private final ModeSetting timing = new ModeSetting("Тайминг", "Кулдаун оружия", "Кулдаун оружия", "CPS");
    private final SliderSetting charge = new SliderSetting("Заряд удара, %", 95, 70, 100, 1, () -> timing.is("Кулдаун оружия"));
    private final SliderSetting randomDelay = new SliderSetting("Случайная задержка, мс", 40, 0, 200, 5, () -> timing.is("Кулдаун оружия"));
    private final SliderSetting minCps = new SliderSetting("Мин. CPS", 8, 1, 20, 1, () -> timing.is("CPS"));
    private final SliderSetting maxCps = new SliderSetting("Макс. CPS", 12, 1, 20, 1, () -> timing.is("CPS"));
    private final MultiSetting targets = new MultiSetting("Цели", java.util.Arrays.asList("Мобы", "Животные"), new String[]{"Мобы", "Животные", "Игроки", "Жители"});
    private final BooleanSetting onlyWeapon = new BooleanSetting("Только с оружием", false, "Бить, только если в руке меч/топор/трезубец/булава");
    private final BooleanSetting autoWeapon = new BooleanSetting("Брать оружие", false, "Перед ударом взять лучший меч (или топор) из хотбара");
    private final BooleanSetting crits = new BooleanSetting("Ждать криты в прыжке", true, "Если прыгнул — бить на падении, чтобы вышел крит");
    private final BooleanSetting skipNamed = new BooleanSetting("Не бить с неймтегом", true);

    private long nextAttackAt = 0L;

    public AutoClicker() {
        addSettings(timing, charge, randomDelay, minCps, maxCps, targets, onlyWeapon, autoWeapon, crits, skipNamed);
    }

    @Override
    protected void onEnable() {
        nextAttackAt = 0L;
        super.onEnable();
    }

    @Override
    public void onEvent(Event event) {
        if (!(event instanceof EventUpdate) || mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.currentScreen != null || mc.player.isDead() || mc.player.isSpectator()) return;
        // не мешаем еде (AutoEat) и любому использованию предмета: щит, лук, зелье
        if (AutoEat.eating || mc.player.isUsingItem()) return;

        Entity target = pickTarget();
        if (target == null) return;

        if (autoWeapon.get()) selectWeapon();
        if (onlyWeapon.get() && !isWeapon(mc.player.getMainHandStack())) return;

        long now = System.currentTimeMillis();
        if (now < nextAttackAt) return;

        if (timing.is("CPS")) {
            attack(target);
            int lo = Math.min(minCps.get().intValue(), maxCps.get().intValue());
            int hi = Math.max(minCps.get().intValue(), maxCps.get().intValue());
            int cps = ThreadLocalRandom.current().nextInt(lo, hi + 1);
            nextAttackAt = now + 1000L / Math.max(1, cps);
            return;
        }

        if (mc.player.getAttackCooldownProgress(0.5f) < charge.get().floatValue() / 100f) return;
        if (crits.get() && !mc.player.isOnGround() && !mc.player.isTouchingWater() && !mc.player.isClimbing()
                && mc.player.getVelocity().y > -0.08) {
            return; // ещё летим вверх после прыжка — подождём падения для крита
        }
        attack(target);
        int rnd = randomDelay.get().intValue();
        nextAttackAt = now + (rnd > 0 ? ThreadLocalRandom.current().nextInt(rnd + 1) : 0);
    }

    private void attack(Entity target) {
        mc.interactionManager.attackEntity(mc.player, target);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    /** Сущность под прицелом, как у обычного клика: в пределах досягаемости и не за стеной. */
    private Entity pickTarget() {
        double range = mc.player.getEntityInteractionRange();
        Vec3d eye = mc.player.getEyePos();
        Vec3d look = mc.player.getRotationVec(1f);
        Vec3d end = eye.add(look.multiply(range));

        double maxSq = range * range;
        HitResult block = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, mc.player));
        if (block != null && block.getType() != HitResult.Type.MISS) {
            maxSq = Math.min(maxSq, eye.squaredDistanceTo(block.getPos()));
        }
        Box area = mc.player.getBoundingBox().stretch(look.multiply(range)).expand(1.0);
        EntityHitResult hit = ProjectileUtil.raycast(mc.player, eye, end, area,
                e -> !e.isSpectator() && e.canHit(), maxSq);
        if (hit == null) return null;
        Entity e = hit.getEntity();
        return isValid(e) ? e : null;
    }

    private boolean isValid(Entity e) {
        if (!(e instanceof LivingEntity living) || e == mc.player || !living.isAlive() || living.isInvulnerable()) return false;
        if (skipNamed.get() && e.hasCustomName() && !(e instanceof PlayerEntity)) return false;

        if (e instanceof PlayerEntity p) {
            if (!targets.get("Игроки")) return false;
            return Manager.FRIEND_MANAGER == null || !Manager.FRIEND_MANAGER.isFriend(p.getName().getString());
        }
        if (e instanceof MerchantEntity) return targets.get("Жители");
        if (e instanceof TameableEntity t && t.isTamed()) return false;
        if (e instanceof Monster) return targets.get("Мобы");
        if (e instanceof AnimalEntity || e instanceof WaterCreatureEntity || e instanceof AmbientEntity) return targets.get("Животные");
        return false;
    }

    private static boolean isWeapon(ItemStack s) {
        return s.isIn(ItemTags.SWORDS) || s.isIn(ItemTags.AXES) || s.isOf(Items.TRIDENT) || s.isOf(Items.MACE);
    }

    /** Лучший меч в хотбаре, если мечей нет — лучший топор. */
    private void selectWeapon() {
        var inv = mc.player.getInventory();
        int best = -1;
        double bestScore = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getStack(i);
            if (!isWeapon(s)) continue;
            double score = attackDamage(s) + (s.isIn(ItemTags.SWORDS) ? 100 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best >= 0) inv.selectedSlot = best;
    }

    private static double attackDamage(ItemStack s) {
        AttributeModifiersComponent mods = s.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        double dmg = 0;
        for (AttributeModifiersComponent.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE)
                    && entry.modifier().operation() == EntityAttributeModifier.Operation.ADD_VALUE) {
                dmg += entry.modifier().value();
            }
        }
        return dmg;
    }
}
