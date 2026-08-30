package screen.gameplay;

import model.enums.PlantType;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Real PvZ2 Plant Food animation clips available in the supplied PAM pack.
 *
 * <p>The gameplay effect remains model-owned.  This catalog only chooses the
 * plant's own animation while that effect is being presented.  Plants whose
 * supplied PAM does not contain a dedicated Plant Food clip still receive the
 * generic on-plant power pulse from {@link PamEnvironmentActor}.</p>
 */
public final class PlantFoodAnimationCatalog {
    public record Step(String clip, float seconds) {
        public Step {
            if (clip == null || clip.isBlank()) {
                throw new IllegalArgumentException("Plant Food clip cannot be blank.");
            }
            if (seconds <= 0f) {
                throw new IllegalArgumentException("Plant Food clip duration must be positive.");
            }
        }
    }

    private static final Map<PlantType, List<Step>> SEQUENCES =
            new EnumMap<>(PlantType.class);

    static {
        sequence(PlantType.SUNFLOWER,
                step("plantfood_on", .50f), step("plantfood", .50f), step("plantfood_off", .50f));
        sequence(PlantType.TWIN_SUNFLOWER,
                step("plantfood_on", .50f), step("plantfood", .50f), step("plantfood_off", .6667f));
        sequence(PlantType.SUN_SHROOM,
                step("plantfood_stage3", 2.5333f));
        sequence(PlantType.PRIMAL_SUNFLOWER,
                step("plantfood_on", .60f), step("plantfood", .7333f), step("plantfood_off", .6333f));

        // Shooter Plant Food clips loop for the full model-owned barrage.
        sequence(PlantType.PEASHOOTER, step("plantfood", 3.00f));
        sequence(PlantType.REPEATER,
                step("plantfood", .40f), step("plantfood2", 2.4333f));
        sequence(PlantType.THREEPEATER, step("plantfood", 2.70f));
        sequence(PlantType.SNOW_PEA,
                step("plantfood_on", 1.10f), step("plantfood", 3.00f), step("plantfood_off", .30f));
        sequence(PlantType.ROTOBAGA, step("plantfood_on", 3.20f));
        sequence(PlantType.PEA_POD,
                step("plantfood_on", 1.50f), step("plantfood", 5.2667f), step("plantfood_off", .80f));
        sequence(PlantType.SPLIT_PEA, step("plantfood", 3.00f));
        sequence(PlantType.CITRON, step("plantfood", 1.3667f));
        sequence(PlantType.CAULIPOWER,
                step("plantfood_start", .3333f), step("plantfood_loop", .4333f),
                step("plantfood_loop2", .4333f), step("plantfood_end", .3333f));
        sequence(PlantType.ELECTRIC_BLUEBERRY, step("plantfood", 2.00f));
        sequence(PlantType.BOWLING_BULB,
                step("plantfood_on", 1.2333f), step("plantfood1", .80f),
                step("plantfood2", .7667f), step("plantfood3", .90f));
        sequence(PlantType.CACTUS, step("plantfood", .8667f));
        sequence(PlantType.FIRE_PEASHOOTER,
                step("plantfood", .55f), step("plantfood_loop", 1.70f), step("plantfood_end", .5667f));
        sequence(PlantType.STARFRUIT,
                step("plantfood_on", .40f), step("plantfood", .3333f), step("plantfood_off", .30f));
        sequence(PlantType.GOO_PEASHOOTER, step("plantfood", 2.30f));
        sequence(PlantType.MEGA_GATLING_PEA, step("plantfood", 3.00f));
        // Sea-shroom's supplied asset calls the Plant Food clip simply "pf".
        // animations.json reports an authored duration of 1.6333 seconds.
        sequence(PlantType.SEA_SHROOM, step("pf", 1.6333f));
        sequence(PlantType.PUFF_SHROOM,
                step("plantfood_on", .30f), step("plantfood", 1.90f), step("plantfood_off", .7667f));
        sequence(PlantType.FUME_SHROOM, step("plantfood", 5.3333f));

        sequence(PlantType.CABBAGE_PULT, step("plantfood", 2.00f));
        sequence(PlantType.KERNEL_PULT, step("plantfood", 1.5667f));
        sequence(PlantType.MELON_PULT, step("plantfood", 2.90f));
        sequence(PlantType.WINTER_MELON, step("plantfood", 2.9333f));
        sequence(PlantType.PEPPER_PULT, step("plantfood", 3.6333f));

        sequence(PlantType.POTATO_MINE,
                step("plantfood_on", .60f), step("plantfood", .50f),
                step("plantfood2", .3667f), step("plantfood3", 1.0333f),
                step("plantfood_off", .4333f));
        sequence(PlantType.PRIMAL_POTATO_MINE,
                step("plantfood_on", .5333f), step("plantfood", .50f),
                step("plantfood2", .6667f), step("plantfood3", .0667f),
                step("plantfood_off", .5333f));
        sequence(PlantType.SQUASH, step("plantfood_jump_down_right", .7333f));
        sequence(PlantType.TANGLE_KELP,
                step("plantfood_on", 2.00f), step("plantfood", 2.10f), step("plantfood_off", .6667f));
        sequence(PlantType.ICEBERG_LETTUCE, step("plantfood", 1.50f));

        sequence(PlantType.BONK_CHOY,
                step("plantfood_on", 1.00f), step("plantfood", 1.00f), step("plantfood_off", .3333f));
        sequence(PlantType.PHAT_BEET, step("plantfood", 2.00f));
        sequence(PlantType.CHOMPER,
                step("plantfood_on", 1.00f), step("plantfood", .9667f),
                step("plantfood_off", 1.9667f), step("plantfood_burp", 1.0333f),
                step("plantfood_burp_end", .70f));
        sequence(PlantType.WASABI_WHIP,
                step("plantfood_on", .3667f), step("plantfood", .1333f), step("plantfood_off", 1.10f));
        sequence(PlantType.KIWIBEAST, step("plantfood_stage3", 2.90f));

        // Wall-nut is stateful: only the assembly is one-shot. The three
        // armor clips remain visible according to live armor health, and
        // plantfood_off is reserved for the moment the shell breaks.
        sequence(PlantType.WALL_NUT, step("plantfood_on", .6667f));
        sequence(PlantType.ENDURIAN, step("plantfood_on", .5667f));
        sequence(PlantType.GARLIC, step("plantfood", 3.0333f));
        sequence(PlantType.SWEET_POTATO, step("plantfood", 1.2333f));
        // Like Wall-nut, Explode-o-nut's metal shell is a persistent state.
        // Only the assembly is one-shot; damage/break clips are selected later
        // from the live armor health instead of auto-playing to destruction.
        sequence(PlantType.EXPLODE_O_NUT, step("plantfood_on", .6667f));
        sequence(PlantType.PUMPKIN, step("idle_plantfood", .6667f));
        sequence(PlantType.SUN_BEAN,
                step("plantfood_on", 1.0333f), step("plantfood", 1.3333f));

        sequence(PlantType.TORCHWOOD,
                step("plantfood_on", .6667f), step("plantfood", .70f));
        sequence(PlantType.MAGNET_SHROOM,
                step("plantfood_on", .40f), step("plantfood_collection", 1.4667f),
                step("plantfood", .3667f), step("plantfood_off", .60f));
        sequence(PlantType.HYPNO_SHROOM,
                step("plantfood_on", 1.2667f), step("plantfood", 4.0333f));
        sequence(PlantType.LILY_PAD, step("plantfood", 2.1667f));
    }

    private PlantFoodAnimationCatalog() {
    }

    private static Step step(String clip, float seconds) {
        return new Step(clip, seconds);
    }

    private static void sequence(PlantType type, Step... steps) {
        SEQUENCES.put(type, List.of(steps));
    }

    /** Returns the real PAM clip that should be visible at this point in the Plant Food sequence. */
    public static Step stepAt(PlantType type, double elapsedSeconds) {
        if (type == null || elapsedSeconds < 0.0) {
            return null;
        }
        List<Step> sequence = SEQUENCES.get(type);
        if (sequence == null) {
            return null;
        }
        double remaining = elapsedSeconds;
        for (Step step : sequence) {
            if (remaining < step.seconds()) {
                return step;
            }
            remaining -= step.seconds();
        }
        return null;
    }

    public record Position(Step step, double secondsIntoStep) { }

    /** Returns both the active PAM step and the offset inside that step. */
    public static Position positionAt(PlantType type, double elapsedSeconds) {
        if (type == null || elapsedSeconds < 0.0) return null;
        List<Step> sequence = SEQUENCES.get(type);
        if (sequence == null) return null;
        double remaining = elapsedSeconds;
        for (Step step : sequence) {
            if (remaining < step.seconds()) {
                return new Position(step, Math.max(0.0, remaining));
            }
            remaining -= step.seconds();
        }
        return null;
    }

    public static double durationSeconds(PlantType type) {
        List<Step> sequence = SEQUENCES.get(type);
        if (sequence == null) {
            return 0.0;
        }
        double total = 0.0;
        for (Step step : sequence) {
            total += step.seconds();
        }
        return total;
    }
}
