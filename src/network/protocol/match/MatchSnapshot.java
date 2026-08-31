package network.protocol.match;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import network.protocol.matchmaking.MatchRole;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable, transport-safe view of one authoritative network I, Zombie match. */
public record MatchSnapshot(
        String matchId,
        int levelNumber,
        String status,
        MatchRole winnerRole,
        long tick,
        int remainingSeconds,
        int plantSun,
        int zombieSun,
        int plantFood,
        int redLineColumn,
        Map<String, Integer> plantPrices,
        Map<String, Integer> zombiePrices,
        List<BrainState> brains,
        List<PlantState> plants,
        List<ZombieState> zombies,
        List<ProjectileState> projectiles,
        List<ImpactState> impacts
) {
    public MatchSnapshot {
        brains = List.copyOf(brains == null ? List.of() : brains);
        plants = List.copyOf(plants == null ? List.of() : plants);
        zombies = List.copyOf(zombies == null ? List.of() : zombies);
        projectiles = List.copyOf(projectiles == null ? List.of() : projectiles);
        impacts = List.copyOf(impacts == null ? List.of() : impacts);
        plantPrices = Map.copyOf(plantPrices == null ? Map.of() : plantPrices);
        zombiePrices = Map.copyOf(zombiePrices == null ? Map.of() : zombiePrices);
    }

    /** Backward-compatible constructor for snapshots created before impact events. */
    public MatchSnapshot(
            String matchId, int levelNumber, String status, MatchRole winnerRole,
            long tick, int remainingSeconds, int plantSun, int zombieSun,
            int plantFood, int redLineColumn, Map<String, Integer> plantPrices,
            Map<String, Integer> zombiePrices, List<BrainState> brains,
            List<PlantState> plants, List<ZombieState> zombies,
            List<ProjectileState> projectiles
    ) {
        this(matchId, levelNumber, status, winnerRole, tick, remainingSeconds,
                plantSun, zombieSun, plantFood, redLineColumn, plantPrices, zombiePrices,
                brains, plants, zombies, projectiles, List.of());
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("matchId", matchId);
        json.addProperty("levelNumber", levelNumber);
        json.addProperty("status", status);
        if (winnerRole != null) {
            json.addProperty("winnerRole", winnerRole.name());
        }
        json.addProperty("tick", tick);
        json.addProperty("remainingSeconds", remainingSeconds);
        json.addProperty("plantSun", plantSun);
        json.addProperty("zombieSun", zombieSun);
        json.addProperty("plantFood", plantFood);
        json.addProperty("redLineColumn", redLineColumn);
        json.add("plantPrices", pricesToJson(plantPrices));
        json.add("zombiePrices", pricesToJson(zombiePrices));

        JsonArray brainArray = new JsonArray();
        for (BrainState brain : brains) brainArray.add(brain.toJson());
        json.add("brains", brainArray);
        JsonArray plantArray = new JsonArray();
        for (PlantState plant : plants) plantArray.add(plant.toJson());
        json.add("plants", plantArray);
        JsonArray zombieArray = new JsonArray();
        for (ZombieState zombie : zombies) zombieArray.add(zombie.toJson());
        json.add("zombies", zombieArray);
        JsonArray projectileArray = new JsonArray();
        for (ProjectileState projectile : projectiles) {
            projectileArray.add(projectile.toJson());
        }
        json.add("projectiles", projectileArray);
        JsonArray impactArray = new JsonArray();
        for (ImpactState impact : impacts) impactArray.add(impact.toJson());
        json.add("impacts", impactArray);
        return json;
    }

    public static MatchSnapshot fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("Match snapshot payload is required.");
        }
        return new MatchSnapshot(
                text(json, "matchId"),
                number(json, "levelNumber"),
                text(json, "status"),
                json.has("winnerRole")
                        ? MatchRole.valueOf(text(json, "winnerRole")) : null,
                longNumber(json, "tick"),
                number(json, "remainingSeconds"),
                number(json, "plantSun"),
                number(json, "zombieSun"),
                json.has("plantFood") ? number(json, "plantFood") : 0,
                number(json, "redLineColumn"),
                readPrices(json, "plantPrices"),
                readPrices(json, "zombiePrices"),
                readArray(json, "brains", BrainState::fromJson),
                readArray(json, "plants", PlantState::fromJson),
                readArray(json, "zombies", ZombieState::fromJson),
                readArray(json, "projectiles", ProjectileState::fromJson),
                json.has("impacts")
                        ? readArray(json, "impacts", ImpactState::fromJson)
                        : List.of()
        );
    }

    public record BrainState(int row, boolean eaten) {
        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("row", row);
            json.addProperty("eaten", eaten);
            return json;
        }

        static BrainState fromJson(JsonObject json) {
            return new BrainState(number(json, "row"),
                    json.get("eaten").getAsBoolean());
        }
    }

    public record PlantState(
            long id, String type, int column, int row, int hp, int maxHp,
            int armorHp, int maxArmorHp,
            long attackSequence, long plantFoodSequence, long plantFoodActivatedTick,
            boolean transformed, long transformedBy, List<String> flags
    ) {
        public PlantState {
            flags = List.copyOf(flags == null ? List.of() : flags);
        }

        /** Backward-compatible constructor for pre-Phase-3 snapshots/tests. */
        public PlantState(
                long id, String type, int column, int row, int hp, int maxHp,
                long attackSequence, long plantFoodSequence
        ) {
            this(id, type, column, row, hp, maxHp, 0, 0,
                    attackSequence, plantFoodSequence, -1L, false, -1L, List.of());
        }

        JsonObject toJson() {
            JsonObject json = entityJson(id, type, row, hp, maxHp);
            json.addProperty("column", column);
            json.addProperty("armorHp", armorHp);
            json.addProperty("maxArmorHp", maxArmorHp);
            json.addProperty("attackSequence", attackSequence);
            json.addProperty("plantFoodSequence", plantFoodSequence);
            json.addProperty("plantFoodActivatedTick", plantFoodActivatedTick);
            json.addProperty("transformed", transformed);
            json.addProperty("transformedBy", transformedBy);
            json.add("flags", stringsToJson(flags));
            return json;
        }

        static PlantState fromJson(JsonObject json) {
            return new PlantState(longNumber(json, "id"), text(json, "type"),
                    number(json, "column"), number(json, "row"),
                    number(json, "hp"), number(json, "maxHp"),
                    optionalNumber(json, "armorHp", 0),
                    optionalNumber(json, "maxArmorHp", 0),
                    json.has("attackSequence") ? longNumber(json, "attackSequence") : 0L,
                    json.has("plantFoodSequence") ? longNumber(json, "plantFoodSequence") : 0L,
                    optionalLong(json, "plantFoodActivatedTick", -1L),
                    optionalBoolean(json, "transformed", false),
                    optionalLong(json, "transformedBy", -1L),
                    readStrings(json, "flags"));
        }
    }

    public record ZombieState(
            long id, String type, double x, int row, int hp, int maxHp,
            int armorHp, int maxArmorHp, String state, int direction,
            boolean slowed, boolean frozen, List<String> flags
    ) {
        public ZombieState {
            flags = List.copyOf(flags == null ? List.of() : flags);
        }

        /** Backward-compatible constructor for pre-expanded snapshots/tests. */
        public ZombieState(
                long id, String type, double x, int row, int hp, int maxHp, String state
        ) {
            this(id, type, x, row, hp, maxHp, 0, 0, state, -1,
                    false, false, List.of());
        }

        JsonObject toJson() {
            JsonObject json = entityJson(id, type, row, hp, maxHp);
            json.addProperty("x", x);
            json.addProperty("armorHp", armorHp);
            json.addProperty("maxArmorHp", maxArmorHp);
            json.addProperty("state", state);
            json.addProperty("direction", direction);
            json.addProperty("slowed", slowed);
            json.addProperty("frozen", frozen);
            json.add("flags", stringsToJson(flags));
            return json;
        }

        static ZombieState fromJson(JsonObject json) {
            return new ZombieState(longNumber(json, "id"), text(json, "type"),
                    decimal(json, "x"), number(json, "row"),
                    number(json, "hp"), number(json, "maxHp"),
                    optionalNumber(json, "armorHp", 0),
                    optionalNumber(json, "maxArmorHp", 0),
                    text(json, "state"), optionalNumber(json, "direction", -1),
                    optionalBoolean(json, "slowed", false),
                    optionalBoolean(json, "frozen", false),
                    readStrings(json, "flags"));
        }
    }

    public record ProjectileState(
            long id, String type, double x, int row,
            double heightTiles, double scale, boolean lobbed, boolean plantFoodVisual,
            double velocityXTilesPerSecond, double velocityHeightTilesPerSecond
    ) {
        /** Backward-compatible constructor for old straight projectile snapshots. */
        public ProjectileState(long id, String type, double x, int row) {
            this(id, type, x, row, 0.0, 1.0, false, false, 0.0, 0.0);
        }

        /** Backward-compatible constructor for snapshots created before velocity hints. */
        public ProjectileState(
                long id, String type, double x, int row, double heightTiles,
                double scale, boolean lobbed, boolean plantFoodVisual
        ) {
            this(id, type, x, row, heightTiles, scale, lobbed, plantFoodVisual, 0.0, 0.0);
        }

        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("type", type);
            json.addProperty("x", x);
            json.addProperty("row", row);
            json.addProperty("heightTiles", heightTiles);
            json.addProperty("scale", scale);
            json.addProperty("lobbed", lobbed);
            json.addProperty("plantFoodVisual", plantFoodVisual);
            json.addProperty("velocityXTilesPerSecond", velocityXTilesPerSecond);
            json.addProperty("velocityHeightTilesPerSecond", velocityHeightTilesPerSecond);
            return json;
        }

        static ProjectileState fromJson(JsonObject json) {
            return new ProjectileState(longNumber(json, "id"), text(json, "type"),
                    decimal(json, "x"), number(json, "row"),
                    optionalDecimal(json, "heightTiles", 0.0),
                    optionalDecimal(json, "scale", 1.0),
                    optionalBoolean(json, "lobbed", false),
                    optionalBoolean(json, "plantFoodVisual", false),
                    optionalDecimal(json, "velocityXTilesPerSecond", 0.0),
                    optionalDecimal(json, "velocityHeightTilesPerSecond", 0.0));
        }
    }

    /** Short-lived authoritative projectile impact used only for synchronized visuals. */
    public record ImpactState(
            long id, String type, double x, int row,
            boolean plantFoodVisual, boolean secondary,
            long targetZombieId, boolean blocked
    ) {
        /** Backward-compatible constructor for pre-block-feedback snapshots/tests. */
        public ImpactState(
                long id, String type, double x, int row,
                boolean plantFoodVisual, boolean secondary
        ) {
            this(id, type, x, row, plantFoodVisual, secondary, -1L, false);
        }

        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("type", type);
            json.addProperty("x", x);
            json.addProperty("row", row);
            json.addProperty("plantFoodVisual", plantFoodVisual);
            json.addProperty("secondary", secondary);
            json.addProperty("targetZombieId", targetZombieId);
            json.addProperty("blocked", blocked);
            return json;
        }

        static ImpactState fromJson(JsonObject json) {
            return new ImpactState(
                    longNumber(json, "id"), text(json, "type"),
                    decimal(json, "x"), number(json, "row"),
                    optionalBoolean(json, "plantFoodVisual", false),
                    optionalBoolean(json, "secondary", false),
                    optionalLong(json, "targetZombieId", -1L),
                    optionalBoolean(json, "blocked", false));
        }
    }

    private static JsonObject entityJson(
            long id, String type, int row, int hp, int maxHp
    ) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("type", type);
        json.addProperty("row", row);
        json.addProperty("hp", hp);
        json.addProperty("maxHp", maxHp);
        return json;
    }

    private static JsonObject pricesToJson(Map<String, Integer> prices) {
        JsonObject json = new JsonObject();
        for (Map.Entry<String, Integer> entry : prices.entrySet()) {
            json.addProperty(entry.getKey(), entry.getValue());
        }
        return json;
    }

    private static Map<String, Integer> readPrices(JsonObject json, String name) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (!json.has(name) || !json.get(name).isJsonObject()) return result;
        for (Map.Entry<String, JsonElement> entry
                : json.getAsJsonObject(name).entrySet()) {
            result.put(entry.getKey(), entry.getValue().getAsInt());
        }
        return result;
    }

    private static <T> List<T> readArray(
            JsonObject json,
            String name,
            java.util.function.Function<JsonObject, T> parser
    ) {
        List<T> result = new ArrayList<>();
        JsonArray array = json.has(name) ? json.getAsJsonArray(name) : new JsonArray();
        for (JsonElement element : array) {
            result.add(parser.apply(element.getAsJsonObject()));
        }
        return result;
    }

    private static JsonArray stringsToJson(List<String> values) {
        JsonArray array = new JsonArray();
        if (values != null) {
            for (String value : values) {
                if (value != null && !value.isBlank()) array.add(value);
            }
        }
        return array;
    }

    private static List<String> readStrings(JsonObject json, String name) {
        List<String> result = new ArrayList<>();
        if (!json.has(name) || !json.get(name).isJsonArray()) return result;
        for (JsonElement value : json.getAsJsonArray(name)) {
            if (!value.isJsonNull()) result.add(value.getAsString());
        }
        return result;
    }

    private static int optionalNumber(JsonObject json, String name, int fallback) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsInt() : fallback;
    }

    private static long optionalLong(JsonObject json, String name, long fallback) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsLong() : fallback;
    }

    private static double optionalDecimal(JsonObject json, String name, double fallback) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsDouble() : fallback;
    }

    private static boolean optionalBoolean(JsonObject json, String name, boolean fallback) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsBoolean() : fallback;
    }

    private static String text(JsonObject json, String name) {
        return json.get(name).getAsString();
    }

    private static int number(JsonObject json, String name) {
        return json.get(name).getAsInt();
    }

    private static long longNumber(JsonObject json, String name) {
        return json.get(name).getAsLong();
    }

    private static double decimal(JsonObject json, String name) {
        return json.get(name).getAsDouble();
    }
}
