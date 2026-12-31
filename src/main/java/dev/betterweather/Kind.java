package dev.betterweather;

/** NORMAL is ordinary Minecraft weather: rain or clear, as the game decides. */
public enum Kind {
    NORMAL("normal"), LIGHT("light rain"), HEAVY("heavy rain"), HAIL("hail");

    public final String label;

    Kind(String label) {
        this.label = label;
    }

    public static Kind byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : NORMAL;
    }
}
