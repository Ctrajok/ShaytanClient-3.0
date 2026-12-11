package ctr.Shaytan.mixin.world;

import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Предметы прыгали у края прогрузки: сущность предмета приходит раньше, чем клиент получил чанк с блоками
 * под ней (или ViaFabricPlus на старых версиях тикает сущности в незагруженных чанках). Клиент считает,
 * что под предметом пусто, роняет его, сервер возвращает назад — и так по кругу.
 * Пока чанк под предметом не загружен (или предмет застрял в блоке), клиентскую физику предмета не крутим:
 * он стоит там, куда его поставил сервер.
 */
@Mixin(ItemEntity.class)
public abstract class MixinItemEntityClient {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void shaytan$freezeInUnloadedChunk(CallbackInfo ci) {
        ItemEntity self = (ItemEntity) (Object) this;
        World w = self.getWorld();
        if (w == null || !w.isClient()) return;
        int cx = ChunkSectionPos.getSectionCoord(self.getBlockX()), cz = ChunkSectionPos.getSectionCoord(self.getBlockZ());
        // чанк под предметом и под соседями (предмет может лежать на краю)
        boolean loaded = w.getChunkManager().isChunkLoaded(cx, cz)
                && w.getChunkManager().isChunkLoaded(ChunkSectionPos.getSectionCoord(self.getBoundingBox().minX), ChunkSectionPos.getSectionCoord(self.getBoundingBox().minZ))
                && w.getChunkManager().isChunkLoaded(ChunkSectionPos.getSectionCoord(self.getBoundingBox().maxX), ChunkSectionPos.getSectionCoord(self.getBoundingBox().maxZ));
        // предмет чуть "сидит" в блоке (у стены, на полублоке, после округления позиции старым протоколом):
        // сервер его вытолкнет сам, а клиент без этого роняет его сквозь пол — тоже подпрыгивание
        boolean embedded = loaded && !w.isSpaceEmpty(self, self.getBoundingBox().contract(1.0E-7));
        if (loaded && !embedded) {
            shaytan$clampVelocity(self);
            return;
        }
        // стоим на месте: без гравитации, без интерполяции "падения"
        self.setVelocity(Vec3d.ZERO);
        self.lastRenderX = self.prevX = self.getX();
        self.lastRenderY = self.prevY = self.getY();
        self.lastRenderZ = self.prevZ = self.getZ();
        ci.cancel();
    }

    /**
     * Главная причина "летающих" предметов (предмет на земле взлетает на 10–30 блоков, падает, снова взлетает
     * и всё выше): баг серверов Spigot/Paper — у лежащего предмета, который сервер тикает не полностью
     * (дальность активации сущностей), копится отрицательная скорость по Y (SPIGOT-7934), и сервер присылает её
     * клиенту. Клиент роняет предмет с этой скоростью, при ударе о землю скорость ×(−0.5) — и он отскакивает
     * на десятки блоков; скорость на сервере растёт, отскоки тоже. На сервере предмет при этом спокойно лежит.
     * Лежащему предмету большая скорость вниз не нужна — у ванильного предмета на земле она не больше 0.16.
     */
    @org.spongepowered.asm.mixin.Unique
    private static void shaytan$clampVelocity(ItemEntity self) {
        Vec3d v = self.getVelocity();
        boolean onFloor = self.isOnGround() || !self.getWorld().isSpaceEmpty(self, self.getBoundingBox().offset(0, -0.2, 0));
        if (onFloor && v.y < -0.16) {
            self.setVelocity(v.x, -0.04, v.z);
        } else if (onFloor && v.y > 0.25 && v.horizontalLengthSquared() < 0.01) {
            // "отскок" от накопленной скорости — гасим
            self.setVelocity(v.x, 0, v.z);
        } else if (v.y < -3.0) {
            // предмет не падает быстрее ~2 блоков/тик (предел при сопротивлении 0.98) — больше это мусор от сервера
            self.setVelocity(v.x, -2.0, v.z);
        }
    }
}
