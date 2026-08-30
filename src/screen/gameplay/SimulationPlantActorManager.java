package screen.gameplay;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.utils.Scaling;
import model.enums.PlantType;
import model.inGame.projectile.ProjectileFactory;
import model.sim.SimulationWorld;
import model.sim.board.PlantInstance;
import model.sim.plant.SimulationPlantCombatSystem;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Mirrors simulation plants through Adventure's PAM and projectile catalogs. */
public final class SimulationPlantActorManager {
    private static final float PLANT_PAM_SCALE = .62f;
    private static final float PLANT_BOUNDS_SCALE = 1.75f;

    private final Group entityLayer;
    private final Group effectLayer;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final TextureBank textureBank;
    private final FileHandle pamRoot;
    private final Function<PlantType, Texture> fallbackTexture;
    private final boolean renderAttackProjectiles;
    private final Map<String, Group> actors = new LinkedHashMap<>();
    private final Map<PlantInstance, Double> renderedAttacks = new IdentityHashMap<>();
    private final Map<PlantInstance, Long> attackVisualUntil = new IdentityHashMap<>();

    public SimulationPlantActorManager(
            Group entityLayer,
            Group effectLayer,
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            TextureBank textureBank,
            FileHandle pamRoot,
            Function<PlantType, Texture> fallbackTexture
    ) {
        this(entityLayer, effectLayer, layout, pamPlayer, textureBank, pamRoot,
                fallbackTexture, true);
    }

    /**
     * Network-backed boards already receive authoritative projectile positions
     * in every snapshot.  They pass {@code false} here so the Adventure attack
     * animation does not create a second, presentation-only projectile.
     */
    public SimulationPlantActorManager(
            Group entityLayer,
            Group effectLayer,
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            TextureBank textureBank,
            FileHandle pamRoot,
            Function<PlantType, Texture> fallbackTexture,
            boolean renderAttackProjectiles
    ) {
        this.entityLayer = entityLayer;
        this.effectLayer = effectLayer;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.textureBank = textureBank;
        this.pamRoot = pamRoot;
        this.fallbackTexture = fallbackTexture;
        this.renderAttackProjectiles = renderAttackProjectiles;
    }

    public void sync(SimulationWorld world) {
        if (world == null) {
            clear();
            return;
        }
        java.util.Set<String> live = new java.util.HashSet<>();
        for (Object value : new ArrayList<>(world.getPlants())) {
            if (!(value instanceof PlantInstance plant) || plant.isDead()) {
                continue;
            }
            // Support plants and the plant above them occupy the same tile but
            // are distinct Adventure actors. A coordinate-only key made the
            // second actor replace the first one every sync.
            String key = plant.getTileX() + ":" + plant.getTileY() + ":"
                    + (plant.isStackedOnSupport() ? "stacked" : "support");
            live.add(key);
            String signature = plant.getType() + ":" + restingClip(plant);
            Group actor = actors.get(key);
            if (actor == null || !signature.equals(actor.getName())) {
                if (actor != null) {
                    actor.remove();
                }
                actor = createActor(plant);
                actor.setName(signature);
                actors.put(key, actor);
                entityLayer.addActor(actor);
            }
            syncAnimation(actor, plant);
            syncNetworkStateTint(actor, plant);
            spawnProjectiles(plant);
        }
        actors.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().addAction(Actions.sequence(
                    Actions.fadeOut(.22f), Actions.removeActor()));
            return true;
        });
        renderedAttacks.keySet().removeIf(plant -> plant == null || plant.isDead()
                || !world.getPlants().contains(plant));
        attackVisualUntil.keySet().removeIf(plant -> plant == null || plant.isDead()
                || !world.getPlants().contains(plant));
    }

    private Group createActor(PlantInstance plant) {
        Rectangle cell = layout.cellBounds(plant.getTileY(), plant.getTileX());
        float width = cell.width * PLANT_BOUNDS_SCALE;
        float height = cell.height * PLANT_BOUNDS_SCALE;
        Group group = new Group();
        group.setBounds(
                cell.x + (cell.width - width) * .5f,
                cell.y + (cell.height - height) * .5f,
                width, height);
        group.setTouchable(Touchable.disabled);

        String path = pamPlayer == null ? null
                : PlantAnimationCatalog.resolveExistingPamPath(plant.getType(), pamRoot);
        if (path != null) {
            String clip = restingClip(plant);
            PamEnvironmentActor animation = new PamEnvironmentActor(
                    pamPlayer, path, clip, PLANT_PAM_SCALE, 0f, 0f);
            if (fallbackTexture != null) {
                animation.setFallbackTexture(fallbackTexture.apply(plant.getType()));
            }
            animation.setName("plant-animation");
            animation.setIdleClips(PlantAnimationCatalog.idleClipSequence(plant.getType()));
            if (Objects.equals(clip, PlantAnimationCatalog.clipName(
                    plant.getType(), PlantAnimationState.IDLE))) {
                animation.resumeIdleCycle();
            }
            animation.setBounds(0f, 0f, width, height);
            animation.setTouchable(Touchable.disabled);
            group.addActor(animation);
        } else {
            Texture texture = fallbackTexture == null ? null
                    : fallbackTexture.apply(plant.getType());
            if (texture != null) {
                Image image = new Image(texture);
                image.setScaling(Scaling.fit);
                image.setBounds(width * .15f, height * .15f, width * .70f, height * .70f);
                image.setTouchable(Touchable.disabled);
                group.addActor(image);
            }
        }
        return group;
    }

    private void syncAnimation(Group group, PlantInstance plant) {
        Actor visual = group == null ? null : group.findActor("plant-animation");
        if (!(visual instanceof PamEnvironmentActor animation)) {
            return;
        }

        int plantFoodSequence = plant.getState(
                "PLANT_FOOD_SEQUENCE", Integer.class, 0);
        boolean plantFoodRestarted = animation.setPlantFoodSequence(plantFoodSequence);
        double plantFoodAt = plant.getState(
                "LAST_PLANT_FOOD_AT", Double.class, Double.NEGATIVE_INFINITY);
        PlantFoodAnimationCatalog.Step plantFoodStep = PlantFoodAnimationCatalog.stepAt(
                plant.getType(), plant.getAgeSeconds() - plantFoodAt);
        if (plantFoodStep != null) {
            if (plantFoodRestarted) {
                animation.restartClip(plantFoodStep.clip());
            } else {
                animation.setClip(plantFoodStep.clip());
            }
            animation.setTimeScale(1f);
            return;
        }

        double attackAt = plant.getState(
                "LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        double renderedAt = renderedAttacks.getOrDefault(
                plant, Double.NEGATIVE_INFINITY);
        if (attackAt > renderedAt) {
            animation.setClip(PlantAnimationCatalog.attackClipName(plant.getType()));
            attackVisualUntil.put(plant, System.nanoTime()
                    + (long) (ProjectileAssetCatalog.attackWindowSeconds(plant.getType())
                    * 1_000_000_000L));
            return;
        }
        if (System.nanoTime() < attackVisualUntil.getOrDefault(plant, 0L)) {
            return;
        }
        String rest = restingClip(plant);
        String idle = PlantAnimationCatalog.clipName(plant.getType(), PlantAnimationState.IDLE);
        if (!Objects.equals(rest, idle)) {
            animation.setClip(rest);
        } else {
            animation.resumeIdleCycle();
        }
    }

    private String restingClip(PlantInstance plant) {
        double hpRatio = plant.getSpec().getHp() <= 0 ? 0d
                : plant.getHp() / (double) plant.getSpec().getHp();
        String damage = PlantAnimationCatalog.damageStageClip(plant.getType(), hpRatio);
        return damage == null
                ? PlantAnimationCatalog.clipName(plant.getType(), PlantAnimationState.IDLE)
                : damage;
    }


    /**
     * Network I, Zombie uses the normal plant actor pipeline, so transport-only
     * state (Wizard transformation and defender Plant-Food armor) needs a small
     * presentation hint here. Other modes do not set these keys and therefore
     * remain visually unchanged.
     */
    private void syncNetworkStateTint(Group group, PlantInstance plant) {
        if (group == null || plant == null) return;
        Actor visual = group.findActor("plant-animation");
        if (visual == null && group.getChildren().size > 0) {
            visual = group.getChildren().first();
        }
        if (visual == null) return;

        if (plant.isTransformed() || plant.getBooleanState("NETWORK_TRANSFORMED")) {
            visual.setColor(new Color(.66f, .46f, .80f, .72f));
            return;
        }
        if (plant.getBooleanState("PLANT_FOOD_ARMOR_ACTIVE")) {
            double fraction = plant.getState(
                    "NETWORK_ARMOR_FRACTION", Double.class, 1.0);
            float strength = (float) Math.max(.35, Math.min(1.0, fraction));
            visual.setColor(new Color(1f, .78f + .16f * strength, .28f, 1f));
            return;
        }
        visual.setColor(Color.WHITE);
    }

    private void spawnProjectiles(PlantInstance plant) {
        double attackAt = plant.getState(
                "LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        double renderedAt = renderedAttacks.getOrDefault(
                plant, Double.NEGATIVE_INFINITY);
        if (attackAt == Double.NEGATIVE_INFINITY || attackAt <= renderedAt) {
            return;
        }
        renderedAttacks.put(plant, attackAt);
        if (!renderAttackProjectiles) {
            // The authoritative snapshot owns the projectile, but consuming
            // this attack sequence is still necessary. Otherwise the attack
            // PAM would restart on every rendered frame.
            return;
        }
        String style = plant.getState(
                SimulationPlantCombatSystem.ATTACK_STYLE,
                String.class,
                SimulationPlantCombatSystem.STYLE_PROJECTILE);
        if (!SimulationPlantCombatSystem.STYLE_PROJECTILE.equals(style)
                || !SimulationPlantCombatSystem.usesProjectile(plant.getType())) {
            return;
        }
        if (pamPlayer == null || textureBank == null) {
            return;
        }

        double targetX = plant.getState(
                "LAST_TARGET_X", Double.class, plant.getTileX() + 1.0);
        int targetRow = plant.getState(
                "LAST_TARGET_ROW", Integer.class, plant.getTileY());
        int count = Math.max(1, plant.getState(
                "LAST_PROJECTILE_COUNT", Integer.class, 1));
        ProjectileAssetCatalog.VisualSpec spec =
                ProjectileAssetCatalog.forPlantType(plant.getType());
        if (!spec.usesStaticImage() && !pamExists(spec.pamPath())) {
            return;
        }

        Rectangle start = layout.cellBounds(plant.getTileY(), plant.getTileX());
        int targetColumn = MathUtils.clamp((int) Math.floor(targetX),
                0, BattlefieldLayout.COLUMNS - 1);
        Rectangle end = layout.cellBounds(
                MathUtils.clamp(targetRow, 0, BattlefieldLayout.ROWS - 1), targetColumn);
        float size = Math.min(start.width, start.height) * spec.sizeTiles();
        double distance = Math.max(.25, targetX - (plant.getTileX() + .55));
        float duration = (float) Math.max(.08,
                Math.min(1.5, distance / ProjectileFactory.DEFAULT_SPEED));

        for (int index = 0; index < count; index++) {
            ProjectileVisualActor shot = new ProjectileVisualActor(pamPlayer, textureBank);
            shot.updateStyle(spec);
            float delay = (float) ProjectileAssetCatalog.releaseDelaySeconds(plant.getType())
                    + index * .08f;
            float startX = start.x + start.width * .63f;
            float startY = start.y + start.height * (.60f + index * .025f);
            shot.setTarget(startX, startY, size);
            shot.setExternallyDriven(true);
            shot.setVisible(false);
            float fraction = (float) (targetX - Math.floor(targetX));
            float endX = end.x + fraction * end.width + end.width * .08f - size * .5f;
            float endY = end.y + end.height * .60f - size * .5f;
            if (isLobber(plant.getType())) {
                shot.addAction(Actions.sequence(
                        Actions.delay(delay), Actions.visible(true),
                        Actions.moveTo((shot.getX() + endX) * .5f,
                                Math.max(shot.getY(), endY) + start.height * 1.35f,
                                duration * .5f),
                        Actions.moveTo(endX, endY, duration * .5f),
                        Actions.removeActor()));
            } else {
                shot.addAction(Actions.sequence(
                        Actions.delay(delay), Actions.visible(true),
                        Actions.moveTo(endX, endY, duration),
                        Actions.removeActor()));
            }
            effectLayer.addActor(shot);
        }
    }

    private boolean pamExists(String path) {
        return pamRoot != null && path != null
                && (pamRoot.child(path).exists()
                || pamRoot.child("IMAGES").child(path).exists());
    }

    private boolean isLobber(PlantType type) {
        return type == PlantType.CABBAGE_PULT
                || type == PlantType.KERNEL_PULT
                || type == PlantType.MELON_PULT
                || type == PlantType.WINTER_MELON
                || type == PlantType.PEPPER_PULT;
    }

    public void clear() {
        for (Group actor : actors.values()) {
            actor.remove();
        }
        actors.clear();
        renderedAttacks.clear();
        attackVisualUntil.clear();
    }
}
