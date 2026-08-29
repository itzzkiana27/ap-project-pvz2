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
        List<ProjectileState> projectiles
) {
    public MatchSnapshot {
        brains = List.copyOf(brains == null ? List.of() : brains);
        plants = List.copyOf(plants == null ? List.of() : plants);
        zombies = List.copyOf(zombies == null ? List.of() : zombies);
        projectiles = List.copyOf(projectiles == null ? List.of() : projectiles);
        plantPrices = Map.copyOf(plantPrices == null ? Map.of() : plantPrices);
        zombiePrices = Map.copyOf(zombiePrices == null ? Map.of() : zombiePrices);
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
                readArray(json, "projectiles", ProjectileState::fromJson)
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
            long attackSequence, long plantFoodSequence
    ) {
        JsonObject toJson() {
            JsonObject json = entityJson(id, type, row, hp, maxHp);
            json.addProperty("column", column);
            json.addProperty("attackSequence", attackSequence);
            json.addProperty("plantFoodSequence", plantFoodSequence);
            return json;
        }

        static PlantState fromJson(JsonObject json) {
            return new PlantState(longNumber(json, "id"), text(json, "type"),
                    number(json, "column"), number(json, "row"),
                    number(json, "hp"), number(json, "maxHp"),
                    json.has("attackSequence") ? longNumber(json, "attackSequence") : 0L,
                    json.has("plantFoodSequence") ? longNumber(json, "plantFoodSequence") : 0L);
        }
    }

    public record ZombieState(
            long id, String type, double x, int row, int hp, int maxHp, String state
    ) {
        JsonObject toJson() {
            JsonObject json = entityJson(id, type, row, hp, maxHp);
            json.addProperty("x", x);
            json.addProperty("state", state);
            return json;
        }

        static ZombieState fromJson(JsonObject json) {
            return new ZombieState(longNumber(json, "id"), text(json, "type"),
                    decimal(json, "x"), number(json, "row"),
                    number(json, "hp"), number(json, "maxHp"),
                    text(json, "state"));
        }
    }

    public record ProjectileState(long id, String type, double x, int row) {
        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("type", type);
            json.addProperty("x", x);
            json.addProperty("row", row);
            return json;
        }

        static ProjectileState fromJson(JsonObject json) {
            return new ProjectileState(longNumber(json, "id"), text(json, "type"),
                    decimal(json, "x"), number(json, "row"));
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
