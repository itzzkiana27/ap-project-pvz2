package screen.gameplay;

import model.enums.DamageType;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.inGame.plant.PlantRegistry;
import model.inGame.zombie.ZombieEffectType;
import model.inGame.zombie.ZombieRegistry;
import model.sim.SimulationWorld;
import model.sim.board.DefaultPlantSpecSource;
import model.sim.board.PlantInstance;
import model.sim.board.PlantSpec;
import model.sim.zombie.ZombieInstance;
import model.sim.zombie.ZombieSpec;
import network.protocol.match.MatchSnapshot;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Converts authoritative network snapshots into Adventure-compatible render models. */
final class NetworkMatchRenderWorld {
    private final SimulationWorld world = new SimulationWorld(5, 9);
    private final DefaultPlantSpecSource plantSpecs =
            new DefaultPlantSpecSource(PlantRegistry.getDefault());
    private final Map<Long, PlantInstance> plants = new HashMap<>();
    private final Map<Long, Long> plantAttacks = new HashMap<>();
    private final Map<Long, Long> plantFoods = new HashMap<>();
    private final Map<Long, ZombieInstance> zombies = new HashMap<>();
    private long lastTick;

    SimulationWorld apply(MatchSnapshot snapshot) {
        double elapsed = Math.max(0L, snapshot.tick() - lastTick)
                / (double) server.match.NetworkIZombieMatch.TICKS_PER_SECOND;
        lastTick = snapshot.tick();
        syncPlants(snapshot, elapsed);
        syncZombies(snapshot, elapsed);
        return world;
    }

    SimulationWorld world() {
        return world;
    }

    private void syncPlants(MatchSnapshot snapshot, double elapsed) {
        Set<Long> live = new HashSet<>();
        for (MatchSnapshot.PlantState state : snapshot.plants()) {
            live.add(state.id());
            PlantInstance plant = plants.get(state.id());
            if (plant == null) {
                PlantType type = PlantType.fromCanonicalName(state.type());
                PlantSpec base = plantSpecs.specOf(type);
                if (base == null) continue;
                PlantSpec spec = PlantSpec.builder(type)
                        .sunCost(base.getSunCost())
                        .rechargeTicks(base.getRechargeTicks())
                        .hp(state.maxHp())
                        .waterCapable(base.isWaterCapable())
                        .providesSupport(base.providesSupport())
                        .stacksOnSupport(base.stacksOnSupport())
                        .fire(base.isFire())
                        .hasPlantFoodEffect(true)
                        .build();
                plant = new PlantInstance(spec, state.column(), state.row());
                plants.put(state.id(), plant);
                world.addPlant(plant);
            }
            plant.advanceAge(Math.max(.001, elapsed));
            syncPlantHealth(plant, state.hp(), state.maxHp());

            if (state.transformed()) {
                plant.transform(state.transformedBy());
            } else if (plant.isTransformed()) {
                plant.restoreFromTransformation();
            }
            plant.putState("NETWORK_TRANSFORMED", state.transformed() ? true : null);
            if (state.armorHp() > 0 && state.maxArmorHp() > 0) {
                plant.putState("PLANT_FOOD_ARMOR_ACTIVE", true);
                plant.putState("PLANT_FOOD_ARMOR_MAX", state.maxArmorHp());
                plant.putState("NETWORK_ARMOR_FRACTION",
                        state.armorHp() / (double) state.maxArmorHp());
            } else {
                plant.putState("PLANT_FOOD_ARMOR_ACTIVE", null);
                plant.putState("PLANT_FOOD_ARMOR_MAX", null);
                plant.putState("NETWORK_ARMOR_FRACTION", null);
            }

            long priorAttack = plantAttacks.getOrDefault(state.id(), 0L);
            if (state.attackSequence() > priorAttack) plant.markAttacked();
            plantAttacks.put(state.id(), state.attackSequence());
            long priorFood = plantFoods.getOrDefault(state.id(), 0L);
            if (state.plantFoodSequence() > priorFood) plant.markPlantFoodUsed();
            plantFoods.put(state.id(), state.plantFoodSequence());
        }
        plants.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) return false;
            world.getPlants().remove(entry.getValue());
            plantAttacks.remove(entry.getKey());
            plantFoods.remove(entry.getKey());
            return true;
        });
    }

    private static void syncPlantHealth(PlantInstance plant, int targetHp, int maxHp) {
        if (targetHp > plant.getHp()) {
            plant.restoreToFullHealth();
            int damage = Math.max(0, maxHp - targetHp);
            if (damage > 0) plant.takeDamage(damage);
            return;
        }
        int damage = plant.getHp() - targetHp;
        if (damage > 0) plant.takeDamage(damage);
    }

    private void syncZombies(MatchSnapshot snapshot, double elapsed) {
        Set<Long> live = new HashSet<>();
        for (MatchSnapshot.ZombieState state : snapshot.zombies()) {
            live.add(state.id());
            ZombieInstance zombie = zombies.get(state.id());
            if (zombie == null) {
                ZombieType type = ZombieType.fromToken(state.type());
                // The online I, Zombie roster is defined by its server-side level rules,
                // not by Phase-2's mandatory/bonus classification. Wizard is deliberately
                // selectable in Phase 3 even though the canonical registry classifies it
                // as a bonus (blue) zombie, so requireMandatory() crashes as soon as a
                // Wizard reaches the render snapshot. Resolve any canonical zombie that
                // the authoritative match has already admitted instead.
                var definition = ZombieRegistry.getDefault().require(type);
                ZombieSpec spec = ZombieSpec.builder(definition.getName())
                        .definition(definition)
                        .health(state.maxHp())
                        .speedTilesPerSecond(definition.getSpeedTilesPerSecond())
                        .eatDamagePerSecond(definition.getEatDamagePerSecond())
                        .waveCost(definition.getWaveCost())
                        .build();
                zombie = new ZombieInstance(spec, state.x(), state.row());
                zombies.put(state.id(), zombie);
                world.addZombie(zombie);
            }
            zombie.tickEffects(Math.max(.001, elapsed));
            zombie.setX(state.x());
            zombie.setRow(state.row());
            zombie.setDirection(state.direction());
            boolean eating = "EATING".equals(state.state());
            zombie.setState(eating ? ZombieInstance.State.EATING : ZombieInstance.State.MOVING);
            zombie.putState("EATING", eating ? true : null);
            syncZombieHealth(zombie, state);

            if (state.slowed()) {
                zombie.applyEffect(ZombieEffectType.CHILLED, .35, 0);
            }
            if (state.frozen()) {
                zombie.applyEffect(ZombieEffectType.FROZEN, .35, 0);
            }
            syncZombieFlags(zombie, state.flags());
        }
        zombies.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) return false;
            world.getZombies().remove(entry.getValue());
            return true;
        });
    }

    private static void syncZombieHealth(
            ZombieInstance zombie, MatchSnapshot.ZombieState state
    ) {
        int currentTotal = zombie.getHp() + zombie.getArmorHealth();
        int targetTotal = Math.max(0, state.hp()) + Math.max(0, state.armorHp());
        int damage = currentTotal - targetTotal;
        if (damage > 0) zombie.takeDamage(damage, DamageType.NORMAL);
    }

    private static void syncZombieFlags(ZombieInstance zombie, java.util.List<String> flags) {
        Set<String> incoming = new HashSet<>(flags == null ? java.util.List.of() : flags);
        String[] known = {
                "CHARGING", "POST_CHARGE", "TACKLING", "ENRAGED", "NEWSPAPER_BROKEN",
                "NEWSPAPER_DEFEAT",
                "TORCH_LIT", "TORCH_EXTINGUISHED", "TORCH_ATTACK",
                "DYNAMITE_LIT", "DYNAMITE_EXTINGUISHED", "REVERSED",
                "EXPLODING", "FLIPPING", "LAUNCHED",
                "PROSPECTOR_BLASTOFF", "PROSPECTOR_FLYING", "PROSPECTOR_LANDING",
                "CASTING", "TRANSFORMING"
        };
        for (String key : known) {
            zombie.putState(key, incoming.contains(key) ? true : null);
        }
    }
}
