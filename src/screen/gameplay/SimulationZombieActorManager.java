package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.Group;
import model.enums.DamageType;
import model.enums.ZombieType;
import model.inGame.zombie.CompositeZombieBehavior;
import model.inGame.zombie.Zombie;
import model.inGame.zombie.ZombieDefinition;
import model.sim.SimulationWorld;
import model.sim.zombie.ZombieInstance;
import pvz.libpvz.pam.PamPlayer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Presentation adapter that renders simulation zombies through the exact same
 * {@link PamZombieActor} used by Adventure mode.
 */
public final class SimulationZombieActorManager {
    private static final String[] BOOLEAN_STATES = {
            "CHARGING", "POST_CHARGE", "TACKLING", "ENRAGED", "PUSHING",
            "IMP_THROWING", "FIRING", "LASER", "STEALING_SUN",
            "STEALING", "TORCH_LIT", "DYNAMITE_LIT", "SPINNING",
            "BARREL_BROKEN", "REVERSED", "SPECIAL_ANIMATION_LOCK",
            "NEWSPAPER_DEFEAT", "PROSPECTOR_BLASTOFF",
            "PROSPECTOR_FLYING", "PROSPECTOR_LANDING",
            "TORCH_EXTINGUISHED", "TORCH_ATTACK", "CASTING", "TRANSFORMING"
    };
    private static final String[] INTEGER_STATES = {
            "RA_STEAL_SEQUENCE"
    };

    private final Group entityLayer;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final List<ZombieAnimationInfo> animationInfos;
    private final Map<Long, VisualZombie> zombies = new HashMap<>();

    public SimulationZombieActorManager(
            Group entityLayer,
            BattlefieldLayout layout,
            PamPlayer pamPlayer
    ) {
        this.entityLayer = entityLayer;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.animationInfos = ZombieAnimationCatalog.load();
    }

    public void sync(SimulationWorld world) {
        if (world == null || pamPlayer == null) {
            clear();
            return;
        }
        Set<Long> present = new HashSet<>();
        for (ZombieInstance source : world.getZombieInstances()) {
            if (source.getBooleanState("I_ZOMBIE_SUN_PRODUCER")) {
                // Economy-only I, Zombie units share the spawn edge with
                // purchased Bucketheads. Rendering both made the stationary
                // producer cover the moving attacker, so only player-placed
                // zombies belong on the battlefield layer.
                continue;
            }
            present.add(source.getId());
            VisualZombie visual = zombies.computeIfAbsent(
                    source.getId(), ignored -> createVisual(source));
            if (visual == null) {
                continue;
            }
            synchronizeModel(visual, source);
            updatePosition(visual.actor, source);
        }

        zombies.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) {
                return false;
            }
            VisualZombie visual = entry.getValue();
            if (!visual.model.isDead()) {
                visual.model.takeDamage(Integer.MAX_VALUE, DamageType.TRUE);
            }
            visual.actor.beginDeathAnimation();
            if (!visual.actor.isDeathAnimationComplete()) {
                return false;
            }
            visual.actor.remove();
            return true;
        });
    }

    private VisualZombie createVisual(ZombieInstance source) {
        ZombieDefinition definition = source.getDefinition();
        if (definition == null) {
            return null;
        }
        Zombie model = new Zombie(
                definition, source.getRow(), source.getX(),
                new CompositeZombieBehavior(null, null, List.of()));
        model.overrideBaseHealthForPresentation(source.getHp());
        ZombieAnimationInfo info = ZombieGraphicsRegistry.resolveAnimation(
                model, animationInfos);
        if (info == null) {
            return null;
        }
        PamZombieActor actor = new PamZombieActor(pamPlayer, model, info);
        actor.setScale(defaultScale(source.getType()));
        entityLayer.addActor(actor);
        int initialCombinedHealth = source.getHp() + source.getArmorHealth();
        return new VisualZombie(model, actor, initialCombinedHealth);
    }

    private void synchronizeModel(VisualZombie visual, ZombieInstance source) {
        visual.model.setX(source.getX());
        visual.model.setDirection(source.getDirection());
        visual.model.putState("EATING", source.getState() == ZombieInstance.State.EATING);
        for (String key : BOOLEAN_STATES) {
            visual.model.putState(key, source.getBooleanState(key));
        }
        for (String key : INTEGER_STATES) {
            visual.model.putState(
                    key,
                    source.getIntState(key, 0)
            );
        }

        int combinedHealth = source.getHp() + source.getArmorHealth();
        if (combinedHealth < visual.lastCombinedHealth) {
            int damage = visual.lastCombinedHealth - combinedHealth;
            visual.model.takeDamage(damage, DamageType.NORMAL);
            visual.model.putState("HIT_REACTION_SEQUENCE",
                    visual.model.getIntState("HIT_REACTION_SEQUENCE", 0) + 1);
        }
        visual.lastCombinedHealth = combinedHealth;
    }

    private void updatePosition(PamZombieActor actor, ZombieInstance zombie) {
        int row = Math.max(0, Math.min(4, zombie.getRow()));
        double zombieX = zombie.getX();
        int column = Math.max(0, Math.min(8, (int) Math.floor(zombieX)));
        Rectangle cell = layout.cellBounds(row, column);
        double fraction = zombieX - column;
        float screenX = cell.x + (float) fraction * cell.width;
        actor.setBounds(
                screenX - cell.width * .60f,
                cell.y - cell.height * .08f,
                cell.width * 1.45f,
                cell.height * 1.85f);
    }

    private float defaultScale(ZombieType type) {
        return switch (type) {
            case GARGANTUAR -> .68f;
            case IMP, DRAGON_IMP -> .42f;
            default -> .52f;
        };
    }

    /** Short presentation-only response when a Parasol blocks a lobbed shot. */
    public void flashParasolBlock(long zombieId) {
        VisualZombie visual = zombies.get(zombieId);
        if (visual == null || visual.actor == null) return;
        visual.actor.clearActions();
        visual.actor.setColor(Color.WHITE);
        visual.actor.addAction(Actions.sequence(
                Actions.color(new Color(.72f, .92f, 1f, 1f), .07f),
                Actions.color(Color.WHITE, .20f)
        ));
    }

    public void clear() {
        for (VisualZombie zombie : zombies.values()) {
            zombie.actor.remove();
        }
        zombies.clear();
    }

    private static final class VisualZombie {
        private final Zombie model;
        private final PamZombieActor actor;
        private int lastCombinedHealth;

        private VisualZombie(Zombie model, PamZombieActor actor, int lastCombinedHealth) {
            this.model = model;
            this.actor = actor;
            this.lastCombinedHealth = lastCombinedHealth;
        }
    }
}
