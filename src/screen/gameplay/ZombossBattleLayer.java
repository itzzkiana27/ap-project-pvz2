package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import model.GameEngine;
import model.config.GameWorld;
import model.inGame.boss.ZombossState;
import pvz.libpvz.pam.PamPlayer;

/** Renders the shared boss body while the two invisible lane hitboxes own combat. */
public final class ZombossBattleLayer {
    private static final String EGYPT_MISSILE_FX =
            "768/INITIAL/EFFECTS/ZOMBOSS_MISSILE_EXPLOSION_EGYPT/"
                    + "ZOMBOSS_MISSILE_EXPLOSION_EGYPT.PAM";

    private final Group root = new Group();
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private PamEnvironmentActor actor;
    private PamEnvironmentActor egyptReticle;
    private PamEnvironmentActor egyptMissile;
    private PamEnvironmentActor egyptExplosion;
    private GameWorld actorWorld;
    private int lastHealth = -1;
    private int lastStunSequence = -1;
    private int lastSpawnSequence = -1;
    private int lastRowMoveSequence = -1;
    private int lastEgyptMissileSequence = -1;
    private int previousTopRow = 1;
    private float displayedCenterY = Float.NaN;
    private float spawnVisualRemaining;
    private float rowMoveVisualRemaining;
    private float stunIntroRemaining;
    private float stunOutroRemaining;
    private boolean wasStunned;

    public ZombossBattleLayer(BattlefieldLayout layout, PamPlayer pamPlayer) {
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        root.setSize(1280f, 720f);
        root.setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.disabled);
    }

    public Group actor() {
        return root;
    }

    public void sync(GameEngine engine) {
        ZombossState boss = engine == null ? null : engine.getZombossState();
        if (boss == null || pamPlayer == null) {
            root.setVisible(false);
            return;
        }
        root.setVisible(true);
        float delta = Gdx.graphics == null ? 1f / 60f
                : Math.min(0.05f, Math.max(0f, Gdx.graphics.getDeltaTime()));

        if (actor == null || actorWorld != boss.getWorld()) {
            rebuildActor(boss);
        }

        positionActor(boss, delta);
        syncEgyptEffects(boss);

        if (boss.getHealth() < lastHealth) {
            actor.triggerHitFlash();
        }
        lastHealth = boss.getHealth();

        updateVisualTimers(delta);
        updateBossClip(boss, delta);
    }

    private void rebuildActor(ZombossState boss) {
        root.clearChildren();
        actorWorld = boss.getWorld();
        actor = new PamEnvironmentActor(
                pamPlayer, pamPath(actorWorld), "idle", scale(actorWorld), 0f, 0f);
        actor.setIdleClips(java.util.List.of("idle"));
        actor.resumeIdleCycle();
        root.addActor(actor);

        if (actorWorld == GameWorld.ANCIENT_EGYPT) {
            egyptReticle = new PamEnvironmentActor(
                    pamPlayer, EGYPT_MISSILE_FX, "missile_lock_reticle", 0.48f, 0f, 0f);
            egyptMissile = new PamEnvironmentActor(
                    pamPlayer, EGYPT_MISSILE_FX, "missile", 0.52f, 0f, 0f);
            egyptExplosion = new PamEnvironmentActor(
                    pamPlayer, EGYPT_MISSILE_FX, "missile_explosion", 0.52f, 0f, 0f);
            egyptReticle.setVisible(false);
            egyptMissile.setVisible(false);
            egyptExplosion.setVisible(false);
            root.addActor(egyptReticle);
            root.addActor(egyptMissile);
            root.addActor(egyptExplosion);
            // Keep the lock marker beneath the boss, while missile/explosion pass in front.
            egyptReticle.toBack();
        } else {
            egyptReticle = null;
            egyptMissile = null;
            egyptExplosion = null;
        }

        lastHealth = boss.getHealth();
        lastStunSequence = boss.getStunSequence();
        lastSpawnSequence = boss.getSpawnSequence();
        lastRowMoveSequence = boss.getRowMoveSequence();
        lastEgyptMissileSequence = boss.getEgyptMissileSequence();
        previousTopRow = boss.getTopRow();
        displayedCenterY = targetCenterY(boss);
        wasStunned = boss.isStunned();
        spawnVisualRemaining = 0f;
        rowMoveVisualRemaining = 0f;
        stunIntroRemaining = 0f;
        stunOutroRemaining = 0f;
    }

    private void updateVisualTimers(float delta) {
        spawnVisualRemaining = Math.max(0f, spawnVisualRemaining - delta);
        rowMoveVisualRemaining = Math.max(0f, rowMoveVisualRemaining - delta);
        stunIntroRemaining = Math.max(0f, stunIntroRemaining - delta);
        stunOutroRemaining = Math.max(0f, stunOutroRemaining - delta);
    }

    private void updateBossClip(ZombossState boss, float delta) {
        actor.setTimeScale(1f);

        if (boss.getStunSequence() != lastStunSequence) {
            lastStunSequence = boss.getStunSequence();
            stunIntroRemaining = 0.52f;
            actor.restartClip(stunClip("stun_start"));
            actor.triggerHitFlash();
        }

        if (boss.isStunned()) {
            wasStunned = true;
            actor.setColor(0.72f, 0.90f, 1f, 1f);
            if (stunIntroRemaining <= 0f) {
                actor.setClip(stunClip("stun_loop"));
            }
            return;
        }

        if (wasStunned) {
            wasStunned = false;
            stunOutroRemaining = 0.55f;
            actor.restartClip(stunClip("stun_end"));
        }
        actor.setColor(Color.WHITE);
        if (stunOutroRemaining > 0f) {
            return;
        }

        // Ancient Egypt attack clips have priority over ordinary spawn/row movement.
        if (boss.getWorld() == GameWorld.ANCIENT_EGYPT
                && boss.getEgyptAttack() != ZombossState.EgyptAttack.NONE) {
            if (boss.getEgyptAttack() == ZombossState.EgyptAttack.MISSILE) {
                if (boss.getEgyptAttackElapsed() < 0.48) {
                    actor.setClip("missile_start");
                } else {
                    actor.setClip("rocket_launch");
                }
            } else {
                double progress = boss.getEgyptAttackElapsed()
                        / Math.max(0.01, boss.getEgyptAttackDuration());
                actor.setClip(progress < 0.50 ? "walk_forward" : "walk_backwards");
            }
            return;
        }

        if (boss.getSpawnSequence() != lastSpawnSequence) {
            lastSpawnSequence = boss.getSpawnSequence();
            spawnVisualRemaining = 1.05f;
            actor.restartClip(spawnClip("zombie_portal_start"));
        }
        if (spawnVisualRemaining > 0f) {
            if (spawnVisualRemaining < 0.62f) {
                actor.setClip(spawnClip("zombie_portal_loop"));
            }
            return;
        }

        if (boss.getRowMoveSequence() != lastRowMoveSequence) {
            int oldRow = previousTopRow;
            previousTopRow = boss.getTopRow();
            lastRowMoveSequence = boss.getRowMoveSequence();
            rowMoveVisualRemaining = 0.82f;
            actor.restartClip(rowMoveClip(previousTopRow > oldRow));
        }
        if (rowMoveVisualRemaining > 0f) {
            return;
        }

        actor.resumeIdleCycle();
    }

    private String stunClip(String preferred) {
        // The Frostbite mammoth PAM exposes one combined `stun` clip instead of
        // the start/loop/end trio used by the other supplied bosses. Falling
        // back here prevents a missing optional clip from making the PAM actor
        // mark itself failed and disappear when we later implement that fight.
        if (actorWorld == GameWorld.FROSTBITE_CAVES) {
            return "stun";
        }
        return preferred;
    }

    private String spawnClip(String egyptPreferred) {
        if (actorWorld == GameWorld.ANCIENT_EGYPT) {
            return egyptPreferred;
        }
        // Other chapters keep their current idle presentation until their
        // chapter-specific passes add authored summon clips.
        return "idle";
    }

    private String rowMoveClip(boolean movingDown) {
        if (actorWorld == GameWorld.ANCIENT_EGYPT) {
            return movingDown ? "walk_down" : "walk_up";
        }
        return "idle";
    }

    private void positionActor(ZombossState boss, float delta) {
        Rectangle upper = layout.cellBounds(boss.getTopRow(), 7);
        Rectangle right = layout.cellBounds(boss.getTopRow(), 8);
        float desiredCenterY = targetCenterY(boss);
        if (Float.isNaN(displayedCenterY)) {
            displayedCenterY = desiredCenterY;
        } else {
            // Smooth the common row change instead of teleporting the PAM body.
            float t = Math.min(1f, delta * 5.2f);
            displayedCenterY += (desiredCenterY - displayedCenterY) * t;
        }

        float x = right.x - right.width * 0.55f;
        if (boss.getWorld() == GameWorld.ANCIENT_EGYPT
                && boss.getEgyptAttack() == ZombossState.EgyptAttack.CHARGE) {
            float progress = (float) (boss.getEgyptAttackElapsed()
                    / Math.max(0.01, boss.getEgyptAttackDuration()));
            progress = Math.max(0f, Math.min(1f, progress));
            float outward = progress < 0.5f ? progress * 2f : (1f - progress) * 2f;
            // smoothstep prevents an abrupt direction change at either end.
            outward = outward * outward * (3f - 2f * outward);
            x -= right.width * 7.05f * outward;
        }

        actor.setBounds(
                x,
                displayedCenterY - upper.height * 1.35f,
                right.width * 2.4f,
                upper.height * 2.7f
        );
    }

    private float targetCenterY(ZombossState boss) {
        Rectangle upper = layout.cellBounds(boss.getTopRow(), 7);
        Rectangle lower = layout.cellBounds(boss.getBottomRow(), 8);
        float minY = Math.min(upper.y, lower.y);
        float maxY = Math.max(upper.y + upper.height, lower.y + lower.height);
        return (minY + maxY) * 0.5f;
    }

    private void syncEgyptEffects(ZombossState boss) {
        if (boss.getWorld() != GameWorld.ANCIENT_EGYPT
                || egyptReticle == null || egyptMissile == null || egyptExplosion == null) {
            return;
        }

        if (boss.getEgyptAttack() != ZombossState.EgyptAttack.MISSILE
                || boss.getEgyptTargetRow() < 0 || boss.getEgyptTargetColumn() < 0) {
            egyptReticle.setVisible(false);
            egyptMissile.setVisible(false);
            egyptExplosion.setVisible(false);
            return;
        }

        if (boss.getEgyptMissileSequence() != lastEgyptMissileSequence) {
            lastEgyptMissileSequence = boss.getEgyptMissileSequence();
            egyptReticle.restartClip("missile_lock_reticle");
            // Missile/explosion are restarted at the instant they become
            // visible. Hidden Scene2D actors still receive act(delta), so
            // restarting them here would let their PAM clips finish before
            // launch/impact actually occurs.
            egyptMissile.setVisible(false);
            egyptExplosion.setVisible(false);
        }

        Rectangle target = layout.cellBounds(boss.getEgyptTargetRow(), boss.getEgyptTargetColumn());
        float targetX = target.x + target.width * 0.5f;
        float targetY = target.y + target.height * 0.52f;
        float elapsed = (float) boss.getEgyptAttackElapsed();

        egyptReticle.setVisible(elapsed < 0.82f);
        egyptReticle.setBounds(
                targetX - target.width * 0.62f,
                targetY - target.height * 0.62f,
                target.width * 1.24f,
                target.height * 1.24f
        );

        float launchStart = 0.42f;
        float impact = 0.92f;
        if (elapsed >= launchStart && elapsed < impact) {
            if (!egyptMissile.isVisible()) {
                egyptMissile.restartClip("missile");
            }
            egyptMissile.setVisible(true);
            float p = Math.max(0f, Math.min(1f, (elapsed - launchStart) / (impact - launchStart)));
            float startX = actor.getX() + actor.getWidth() * 0.45f;
            float startY = actor.getY() + actor.getHeight() * 0.68f;
            float missileX = startX + (targetX - startX) * p;
            float missileY = startY + (targetY - startY) * p
                    + (float) Math.sin(p * Math.PI) * 96f;
            float size = Math.max(52f, target.width * 0.76f);
            egyptMissile.setBounds(missileX - size * 0.5f, missileY - size * 0.5f, size, size);
        } else {
            egyptMissile.setVisible(false);
        }

        boolean impactVisible = elapsed >= impact;
        if (impactVisible && !egyptExplosion.isVisible()) {
            egyptExplosion.restartClip("missile_explosion");
        }
        egyptExplosion.setVisible(impactVisible);
        if (egyptExplosion.isVisible()) {
            egyptExplosion.setBounds(
                    targetX - target.width * 0.95f,
                    targetY - target.height * 0.95f,
                    target.width * 1.9f,
                    target.height * 1.9f
            );
        }
    }

    private String pamPath(GameWorld world) {
        return switch (world) {
            case ANCIENT_EGYPT -> "768/INITIAL/ZOMBIE/ZOMBIE_EGYPT_ZOMBOSS/"
                    + "ZOMBIE_EGYPT_ZOMBOSS.PAM";
            case FROSTBITE_CAVES -> "768/FULL/ZOMBIE/ZOMBIE_ICEAGE_ZOMBOSS/"
                    + "ZOMBIE_ICEAGE_ZOMBOSS.PAM";
            case BIG_WAVE_BEACH -> "768/FULL/ZOMBIE/ZOMBIE_BEACH_ZOMBOSS/"
                    + "ZOMBIE_BEACH_ZOMBOSS.PAM";
            case DARK_AGES -> "768/FULL/ZOMBIE/ZOMBIE_DARK_ZOMBOSS/"
                    + "ZOMBIE_DARK_ZOMBOSS.PAM";
        };
    }

    private float scale(GameWorld world) {
        return switch (world) {
            case ANCIENT_EGYPT -> 0.50f;
            case FROSTBITE_CAVES -> 0.50f;
            case BIG_WAVE_BEACH -> 0.47f;
            case DARK_AGES -> 0.50f;
        };
    }
}
