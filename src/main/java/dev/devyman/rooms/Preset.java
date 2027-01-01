package dev.devyman.rooms;

import java.util.Locale;

public enum Preset {
    NOBUILD_1V1("1v1nobuild", 1, false),
    BUILD_1V1("1v1build", 1, true),
    NOBUILD_2V2("2v2nobuild", 2, false),
    BUILD_2V2("2v2build", 2, true);

    public final String id;
    public final int teamSize;
    public final boolean build;

    Preset(String id, int teamSize, boolean build) {
        this.id = id;
        this.teamSize = teamSize;
        this.build = build;
    }

    public int players() {
        return teamSize * 2;
    }

    public static Preset byId(String id) {
        for (Preset preset : values()) {
            if (preset.id.equals(id.toLowerCase(Locale.ROOT))) {
                return preset;
            }
        }
        return null;
    }
}
