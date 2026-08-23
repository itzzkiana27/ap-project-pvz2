package screen.gameplay;

import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import model.sim.zombie.ZombieInstance;
import pvz.libpvz.pam.PamPlayer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ZombieActorManager's counterpart for the Scored Game engine. Identical
 * responsibilities and identical PAM/animation pipeline (via ZombieRenderable);
 * the only difference is the source list is List<ZombieInstance> from
 * MiniGameSimulation's SimulationWorld instead of GameEngine.getZombies().
 */
public final class ScoredGameZombieActorManager {

    private final Group entityLayer;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final List<ZombieAnimationInfo> animationInfos;

    private final Map<Long, PamZombieActor> actors = new HashMap<>();

    public ScoredGameZombieActorManager(
            Group entityLayer,
            BattlefieldLayout layout,
            PamPlayer pamPlayer
    ) {
        this.entityLayer = entityLayer;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.animationInfos = ZombieAnimationCatalog.load();
    }

    public void sync(List<ZombieInstance> liveZombies) {
        if (liveZombies == null || pamPlayer == null) {
            clear();
            return;
        }

        Set<Long> aliveIds = new HashSet<>();

        for (ZombieInstance zombie : liveZombies) {
            if (zombie == null || zombie.isDead()) {
                continue;
            }
            aliveIds.add(zombie.getId());

            PamZombieActor actor = actors.get(zombie.getId());
            if (actor == null) {
                actor = createActor(zombie);
                if (actor == null) {
                    continue;
                }
                actors.put(zombie.getId(), actor);
                entityLayer.addActor(actor);
            }
            updatePosition(actor, zombie);
        }

        actors.entrySet().removeIf(entry -> {
            if (aliveIds.contains(entry.getKey())) {
                return false;
            }
            PamZombieActor actor = entry.getValue();
            if (actor.isZombieDead()) {
                actor.beginDeathAnimation();
                if (!actor.isDeathAnimationComplete()) {
                    return false;
                }
            }
            actor.remove();
            return true;
        });
    }

    private PamZombieActor createActor(ZombieInstance zombie) {
        ZombieAnimationInfo info = ZombieAnimationCatalog.findForZombie(zombie, animationInfos);
        if (info == null) {
            System.err.println("[ScoredGameZombieGraphics] No PAM animation found for " + zombie.getType());
            return null;
        }
        PamZombieActor actor = new PamZombieActor(pamPlayer, zombie, info);
        actor.setScale(defaultScale(zombie));
        return actor;
    }

    private void updatePosition(PamZombieActor actor, ZombieInstance zombie) {
        int row = Math.max(0, Math.min(4, zombie.getRow()));
        double zombieX = zombie.getX();
        int column = Math.max(0, Math.min(8, (int) Math.floor(zombieX)));
        Rectangle cell = layout.cellBounds(row, column);
        double fraction = zombieX - Math.floor(zombieX);
        float screenX = cell.x + (float) fraction * cell.width;

        actor.setBounds(
                screenX - cell.width * 0.60f,
                cell.y - cell.height * 0.08f,
                cell.width * 1.45f,
                cell.height * 1.85f
        );
    }

    private float defaultScale(ZombieInstance zombie) {
        return switch (zombie.getType()) {
            case GARGANTUAR -> 0.68f;
            case IMP, DRAGON_IMP -> 0.42f;
            default -> 0.52f;
        };
    }

    public void clear() {
        for (PamZombieActor actor : actors.values()) {
            actor.remove();
        }
        actors.clear();
    }
}