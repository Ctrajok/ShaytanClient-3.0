package ctr.Shaytan.util.render;

/** Метка на состоянии отрисовки сущности: рисовать ли Chams и "семя" узора. */
public interface ChamsState {
    boolean shaytan$chams();

    int shaytan$chamsSeed();

    void shaytan$setChams(boolean value, int seed);
}
