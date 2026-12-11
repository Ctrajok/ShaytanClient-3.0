package ctr.Shaytan.events.impl.world;

import net.minecraft.client.render.FogShape;
import ctr.Shaytan.events.Event;

public class EventFog extends Event {
    public boolean modified = false;
    public float r, g, b, alpha;
    public float start, end;
    public FogShape shape;
}
