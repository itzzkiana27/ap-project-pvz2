package service.audio;

import model.config.GameWorld;

/** Looping music selected for menus and the implemented Phase-2 worlds. */
public enum MusicTrack {
    MENU("audio/music/menu.mp3"),
    CHOOSE_SEEDS("audio/music/choose_seeds.mp3"),
    GREENHOUSE("audio/music/greenhouse.mp3"),
    MINIGAME("audio/music/minigame.mp3"),
    ANCIENT_EGYPT("audio/music/ancient_egypt.mp3"),
    FROSTBITE_CAVES("audio/music/frostbite_caves.mp3"),
    BIG_WAVE_BEACH("audio/music/big_wave_beach.mp3"),
    DARK_AGES("audio/music/dark_ages.mp3");

    private final String assetPath;

    MusicTrack(String assetPath) {
        this.assetPath = assetPath;
    }

    public String assetPath() {
        return assetPath;
    }

    public static MusicTrack forWorld(GameWorld world) {
        if (world == null) {
            return ANCIENT_EGYPT;
        }
        return switch (world) {
            case ANCIENT_EGYPT -> ANCIENT_EGYPT;
            case FROSTBITE_CAVES -> FROSTBITE_CAVES;
            case BIG_WAVE_BEACH -> BIG_WAVE_BEACH;
            case DARK_AGES -> DARK_AGES;
        };
    }
}
