package screen.gameplay;

import model.config.GameWorld;
import model.inGame.GameSession;
import model.level.AdventureLevelConfig;
import model.level.SpecialLevelType;
import model.level.TimedWarObjective;
import model.sim.TickContext;

import java.util.ArrayList;
import java.util.List;

/** Builds the exact objective text shown by both the start modal and pause menu. */
public final class BattlefieldMissionObjectives {
    private BattlefieldMissionObjectives() { }

    public record MissionInfo(String levelName, List<String> objectives) { }

    public static MissionInfo forSession(GameSession session, GameWorld previewWorld) {
        if (session == null || session.getLevel() == null) {
            String name = previewWorld == null ? "BATTLEFIELD PREVIEW"
                    : previewWorld.getDisplayName() + " - PREVIEW";
            return new MissionInfo(name, List.of(
                    "Defeat the zombies and protect your lawn!"
            ));
        }

        String name = session.getLevel().getName();
        AdventureLevelConfig config = session.getLevel().getAdventureConfig();
        List<String> objectives = new ArrayList<>();

        if (config == null || config.getSpecialType() == null) {
            objectives.add("Defeat the zombies and protect your lawn!");
            return new MissionInfo(name, List.copyOf(objectives));
        }

        SpecialLevelType type = config.getSpecialType();
        switch (type) {
            case SAVE_OUR_SEEDS -> {
                objectives.add("Protect the endangered plants!");
                objectives.add("Don't let the zombies reach your house!");
            }
            case DEAD_LINE ->
                    objectives.add("Don't let the zombies cross the red line!");
            case TIMED_WAR -> {
                int seconds = Math.max(1,
                        (config.getTimedWarTicks() + TickContext.TICKS_PER_SECOND - 1)
                                / TickContext.TICKS_PER_SECOND);
                int target = Math.max(1, config.getTimedWarTarget());
                TimedWarObjective objective = config.getTimedWarObjective();
                if (objective == TimedWarObjective.SUN_PRODUCED) {
                    objectives.add("Produce " + target + " sun before time runs out! ("
                            + seconds + " seconds)");
                } else {
                    objectives.add("Defeat " + target + " zombies before time runs out! ("
                            + seconds + " seconds)");
                }
                objectives.add("Don't let the zombies reach your house!");
            }
            case LOVE_YOUR_PLANTS -> {
                objectives.add("Don't lose more than "
                        + Math.max(1, config.getMaximumPlantLosses()) + " plants!");
                objectives.add("Keep an eye on the plant-loss meter.");
                objectives.add("Don't let the zombies reach your house!");
            }
            case PLANT_WHAT_YOU_GET -> {
                objectives.add("Plan your defense, then start the battle!");
                objectives.add("Don't let the zombies reach your house!");
            }
            case CONVEYOR_BELT -> {
                objectives.add("Use the conveyor-belt plants to defeat the zombies!");
                objectives.add("Don't let the zombies reach your house!");
            }
            case LOCKED_PLANTS -> {
                var rules = session.getLevel().getSelectionRules();
                String required = rules.getForcedPlants().stream()
                        .map(Enum::name)
                        .map(namePart -> namePart.replace('_', ' '))
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("the required plants");
                String locked = rules.getExcludedCategories().stream()
                        .map(Enum::name)
                        .map(namePart -> namePart.replace('_', ' '))
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("restricted");
                objectives.add("You must use: " + required + ".");
                objectives.add("Unavailable plant families: " + locked + ".");
                objectives.add("Don't let the zombies reach your house!");
            }
            case NIGHT_OPS -> {
                objectives.add("No sun falls from the sky - bring sun-producing plants!");
                objectives.add("Don't let the zombies reach your house!");
            }
        }

        return new MissionInfo(name, List.copyOf(objectives));
    }
}
