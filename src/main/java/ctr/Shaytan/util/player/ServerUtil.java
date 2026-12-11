package ctr.Shaytan.util.player;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.scoreboard.ScoreHolder;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.manager.IMinecraft;

import java.util.Locale;

public class ServerUtil implements IMinecraft {
    public static void selectCompass() {
        int slot = InventoryUtil.getHotBarSlot(Items.COMPASS);
        if (slot == -1) {
            return;
        }

        mc.player.getInventory().selectedSlot = slot;
        mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }
    public static float getHealth(LivingEntity target) {
        if (mc.getCurrentServerEntry() == null) {
            return target.getHealth() / target.getMaxHealth();
        }

        String serverAddress = mc.getCurrentServerEntry().address.toLowerCase(Locale.ROOT);
        boolean isLocal = mc.isConnectedToLocalServer();

        if (isLocal || serverAddress.isEmpty()) {
            return target.getHealth() / target.getMaxHealth();
        }

        if (target instanceof MobEntity) {
            return target.getHealth() / target.getMaxHealth();
        }

        if (target instanceof PlayerEntity) {
            Scoreboard scoreboard = target.getWorld().getScoreboard();
            ScoreboardObjective objective = scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot.BELOW_NAME);

            if (objective != null) {
                String objectiveName = objective.getName().toLowerCase(Locale.ROOT);
                String objectiveDisplay = objective.getDisplayName().getString().toLowerCase(Locale.ROOT);
                boolean looksLikeHealth = objectiveName.contains("health")
                        || objectiveName.contains("hp")
                        || objectiveDisplay.contains("health")
                        || objectiveDisplay.contains("hp")
                        || objectiveDisplay.contains("хп")
                        || objectiveDisplay.contains("здоров")
                        || objectiveDisplay.contains("❤");

                if (looksLikeHealth) {
                    try {
                        int score = scoreboard.getOrCreateScore(ScoreHolder.fromName(target.getNameForScoreboard()), objective).getScore();
                        float maxHealth = target.getMaxHealth();

                        float healthPoints = score;
                        if (healthPoints >= 0 && healthPoints <= 10 && maxHealth >= 20) {
                            healthPoints *= 2f;
                        }

                        if (healthPoints >= 0 && maxHealth > 0 && healthPoints <= maxHealth * 2f) {
                            return MathHelper.clamp(healthPoints / maxHealth, 0f, 1f);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        return target.getHealth() / target.getMaxHealth();
    }
    public static boolean isConnected(String ip) {
        if (mc.getCurrentServerEntry() == null) return false;
        String serverAddress = mc.getCurrentServerEntry().address;
        return serverAddress != null && serverAddress.contains(ip);
    }

}
