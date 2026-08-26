package screen.gameplay;

import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.utils.Disposable;
import model.sim.projectile.ScoredProjectile;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mirrors Scored Game's simulation projectiles ({@link ScoredProjectile}) into
 * Scene2D. Scored Game has no impact-marker concept yet (no {@code ProjectileImpact}
 * equivalent), so this only renders the flying projectile itself.
 */
public final class ScoredGameProjectileActorManager implements Disposable {
    private final Group entityLayer;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final TextureBank textureBank;
    private final Map<Integer, ProjectileVisualActor> projectileActors = new HashMap<>();

    public ScoredGameProjectileActorManager(
            Group entityLayer,
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            TextureBank textureBank
    ) {
        this.entityLayer = entityLayer;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.textureBank = textureBank;
    }

    public void sync(List<ScoredProjectile> projectiles) {
        if (projectiles == null || projectiles.isEmpty()) {
            clear();
            return;
        }

        Set<Integer> liveIds = new HashSet<>();
        for (ScoredProjectile projectile : projectiles) {
            if (projectile == null || !projectile.isActive()) {
                continue;
            }
            liveIds.add(projectile.getId());
            ProjectileVisualActor actor = projectileActors.computeIfAbsent(
                    projectile.getId(),
                    ignored -> {
                        ProjectileVisualActor created = new ProjectileVisualActor(pamPlayer, textureBank);
                        entityLayer.addActor(created);
                        return created;
                    }
            );
            actor.updateStyle(ProjectileAssetCatalog.forPlantType(projectile.getSourceType()));
            updatePosition(actor, projectile);
            actor.toFront();
        }

        projectileActors.entrySet().removeIf(entry -> {
            if (liveIds.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
    }

    private void updatePosition(ProjectileVisualActor actor, ScoredProjectile projectile) {
        Rectangle board = layout.boardBounds();
        float centerX = board.x + (float) projectile.getX() * layout.cellWidth();
        float centerY = rowCenter(projectile.getRow()) + layout.cellHeight() * 0.10f;

        float size = Math.min(layout.cellWidth(), layout.cellHeight())
                * actor.getProjectileSizeTiles();
        actor.setTarget(centerX, centerY, size);
    }

    private float rowCenter(int row) {
        Rectangle board = layout.boardBounds();
        return board.y
                + (float) (BattlefieldLayout.ROWS - 0.5 - row) * layout.cellHeight();
    }

    public void clear() {
        for (ProjectileVisualActor actor : projectileActors.values()) {
            actor.remove();
        }
        projectileActors.clear();
    }

    @Override
    public void dispose() {
        clear();
    }
}