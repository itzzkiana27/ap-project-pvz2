package model.sim.board;

import model.enums.PlantType;
import model.enums.PlantTag;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRepository;
import model.sim.TickContext;

import java.util.Set;

/**
 * Production {@link PlantSpecSource} that adapts a {@link PlantDefinition} from
 * the plant repository into a {@link PlantSpec}.
 *
 * <p>Cost, recharge and health come straight from the definition. Capability
 * flags (water-capable, support, fire, plant-food effect) are not yet present in
 * the plant data, so they default to false until the plant data layer carries
 * them. When the repository has no definition for a type (as while the data load
 * is unresolved), this returns {@code null} and planting reports missing data
 * rather than inventing values.</p>
 */
public class DefaultPlantSpecSource implements PlantSpecSource {

    private final PlantRepository plantRepository;
    private static final Set<PlantType> ZERO_HP_NEEDS_FLOOR = Set.of(
            PlantType.GOLD_BLOOM,
            PlantType.CHERRY_BOMB,
            PlantType.JALAPENO,
            PlantType.DOOM_SHROOM,
            PlantType.GRAPESHOT,
            PlantType.GRAVE_BUSTER,
            PlantType.ICE_SHROOM,      // also Base HP 0 — not yet reported broken,
            PlantType.HOT_POTATO,      // but same root cause; worth fixing now
            PlantType.ENLIGHTEN_MINT, PlantType.APPEASE_MINT, PlantType.ARMA_MINT,
            PlantType.BOMBARD_MINT, PlantType.ENFORCE_MINT, PlantType.REINFORCE_MINT,
            PlantType.ENCHANT_MINT
    );

    public DefaultPlantSpecSource(PlantRepository plantRepository) {
        this.plantRepository = plantRepository;
    }
    @Override
    public PlantSpec specOf(PlantType type) {
        PlantDefinition definition = plantRepository.findByType(type);

        if (definition == null) {
            return null;
        }

        boolean lilyPad = type == PlantType.LILY_PAD;
        int sunProduction = switch (type) {
            case SUNFLOWER -> 50;
            case TWIN_SUNFLOWER -> 100;
            case SUN_SHROOM -> 25;
            case PRIMAL_SUNFLOWER -> 75;
            case GOLD_BLOOM -> 375;
            default -> 0;
        };

        boolean instant = type == PlantType.GOLD_BLOOM;
        int intervalTicks = instant || sunProduction <= 0
                ? 0
                : Math.max(1, (int) Math.round(
                definition.getActionInterval() * TickContext.TICKS_PER_SECOND));

        // Gold Bloom's plant data has no real combat HP (it isn't meant to be
        // attacked in the normal sense) but PlantInstance.isDead() is hp <= 0 —
        // without a nominal floor, an instant producer is dead on construction
        // and never gets a render actor, even though it still grants sun.
        int hp = definition.getHp();
        if (hp <= 0 && ZERO_HP_NEEDS_FLOOR.contains(type)) {
            hp = 1;
        }

        return PlantSpec.builder(type)
                .sunCost(definition.getCost())
                .rechargeTicks(definition.getRechargeTime() * TickContext.TICKS_PER_SECOND)
                .hp(hp)
                .waterCapable(definition.hasTag(PlantTag.WATER))
                .providesSupport(lilyPad)
                .stacksOnSupport(!lilyPad)
                .fire(definition.hasTag(PlantTag.FIRE))
                .hasPlantFoodEffect(definition.getPlantFoodEffect() != null
                        && !definition.getPlantFoodEffect().isBlank()
                        && !definition.getPlantFoodEffect().equalsIgnoreCase("none"))
                .sunProductionAmount(sunProduction)
                .productionIntervalTicks(intervalTicks)
                .instantProduction(instant)
                .build();
    }
}
