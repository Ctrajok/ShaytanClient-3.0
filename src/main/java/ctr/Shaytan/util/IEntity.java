package ctr.Shaytan.util;

import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.modules.render.Trails;

import java.util.List;

public interface IEntity {
    List<Trails.Trail> shaytanClientFabric1_21_4$getTrails();
    Vec3d shaytanClientFabric1_21_4$getLastTrailPos();
    void shaytanClientFabric1_21_4$setLastTrailPos(Vec3d pos);
}
