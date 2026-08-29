package screen.gameplay;

import model.enums.DamageType;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.inGame.plant.PlantRegistry;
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
        syncZombies(snapshot);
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
            int damage = plant.getHp() - state.hp();
            if (damage > 0) plant.takeDamage(damage);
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

    private void syncZombies(MatchSnapshot snapshot) {
        Set<Long> live = new HashSet<>();
        for (MatchSnapshot.ZombieState state : snapshot.zombies()) {
            live.add(state.id());
            ZombieInstance zombie = zombies.get(state.id());
            if (zombie == null) {
                ZombieType type = ZombieType.fromToken(state.type());
                var definition = ZombieRegistry.getDefault().requireMandatory(type);
                ZombieSpec spec = ZombieSpec.builder(definition.getName())
                        .definition(definition)
                        .health(state.maxHp())
                        .speedTilesPerSecond(definition.getSpeedTilesPerSecond())
                        .eatDamagePerSecond(definition.getEatDamagePerSecond())
                        .waveCost(definition.getWaveCost())
                        .build();
                zombie = new ZombieInstance(spec, state.x(), state.row());
                zombie.setDirection(-1);
                zombies.put(state.id(), zombie);
                world.addZombie(zombie);
            }
            zombie.setX(state.x());
            zombie.setRow(state.row());
            zombie.setDirection(-1);
            zombie.setState("EATING".equals(state.state())
                    ? ZombieInstance.State.EATING : ZombieInstance.State.MOVING);
            int damage = zombie.getHp() + zombie.getArmorHealth() - state.hp();
            if (damage > 0) zombie.takeDamage(damage, DamageType.NORMAL);
        }
        zombies.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) return false;
            world.getZombies().remove(entry.getValue());
            return true;
        });
    }
}
