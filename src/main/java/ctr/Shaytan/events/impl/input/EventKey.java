package ctr.Shaytan.events.impl.input;


import ctr.Shaytan.events.Event;

public class EventKey extends Event {
    public int key;

    public EventKey(int key) {
        this.key = key;
    }
}
