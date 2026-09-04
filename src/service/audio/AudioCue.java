package service.audio;

/** Short sound effects bundled with the game. */
public enum AudioCue {
    UI_CLICK("audio/sfx/ui_click.mp3", 0.72f, 45L),
    PLANT_SELECT("audio/sfx/plant_select.mp3", 0.80f, 70L),
    PLANT_PLACE("audio/sfx/plant_place.mp3", 0.90f, 70L),
    SUN_COLLECT("audio/sfx/sun_collect.mp3", 0.86f, 45L),
    COIN_COLLECT("audio/sfx/coin_collect.mp3", 0.82f, 60L),
    GEM_COLLECT("audio/sfx/gem_collect.mp3", 0.82f, 60L),
    SHOVEL("audio/sfx/shovel.mp3", 0.88f, 90L),
    PLANT_FOOD_SPAWN("audio/sfx/plant_food_spawn.mp3", 0.88f, 120L),
    PLANT_FOOD_USE("audio/sfx/plant_food_use.mp3", 0.92f, 120L),
    PROJECTILE_HIT("audio/sfx/projectile_hit.mp3", 0.58f, 55L),
    EXPLOSION("audio/sfx/explosion.mp3", 0.86f, 110L),
    MOWER("audio/sfx/mower.mp3", 0.82f, 250L),
    READY_SET_PLANT("audio/sfx/ready_set_plant.mp3", 0.92f, 400L),
    WAVE_START("audio/sfx/wave_start.mp3", 0.86f, 500L),
    WIN("audio/sfx/win.mp3", 0.94f, 1000L),
    LOSS("audio/sfx/loss.mp3", 0.94f, 1000L),
    ZOMBIE_BITE("audio/sfx/zombie_bite.mp3", 0.72f, 140L),
    ZOMBIE_DEFEAT("audio/sfx/zombie_defeat.mp3", 0.66f, 90L),
    ZOMBIE_GROAN_1("audio/sfx/zombie_groan_1.mp3", 0.46f, 750L),
    ZOMBIE_GROAN_2("audio/sfx/zombie_groan_2.mp3", 0.46f, 750L),
    ZOMBIE_GROAN_3("audio/sfx/zombie_groan_3.mp3", 0.46f, 750L),
    VASE_BREAK("audio/sfx/vase_break.mp3", 0.86f, 80L);

    private final String assetPath;
    private final float gain;
    private final long cooldownMillis;

    AudioCue(String assetPath, float gain, long cooldownMillis) {
        this.assetPath = assetPath;
        this.gain = gain;
        this.cooldownMillis = cooldownMillis;
    }

    public String assetPath() {
        return assetPath;
    }

    public float gain() {
        return gain;
    }

    public long cooldownMillis() {
        return cooldownMillis;
    }
}
