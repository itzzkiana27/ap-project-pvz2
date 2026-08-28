package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import model.GameEngine;
import model.config.GameWorld;
import model.inGame.boss.ZombossState;
import pvz.libpvz.pam.PamPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Renders the shared boss body while the two invisible lane hitboxes own combat. */
public final class ZombossBattleLayer {
    private static final String EGYPT_MISSILE_FX =
            "768/INITIAL/EFFECTS/ZOMBOSS_MISSILE_EXPLOSION_EGYPT/"
                    + "ZOMBOSS_MISSILE_EXPLOSION_EGYPT.PAM";
    private static final String DARK_FIREBALL_FX =
            "768/FULL/EFFECTS/ZOMBOSS_DARK_FIREBALL/ZOMBOSS_DARK_FIREBALL.PAM";
    private static final String DARK_BURN_TILE_FX =
            "768/INITIAL/EFFECTS/JACKOLANTERN_FIRE_TILE/JACKOLANTERN_FIRE_TILE.PAM";
    private static final float DARK_FIREBALL_IMPACT_SECONDS = 1.12f;
    private static final int MAX_DARK_FIREBALLS = 5;
    private static final String FROST_MISSILE_FX =
            "768/FULL/EFFECTS/ZOMBOSS_MISSILE_EXPLOSION_ICEAGE/"
                    + "ZOMBOSS_MISSILE_EXPLOSION_ICEAGE.PAM";
    private static final String FROST_WIND_FX =
            "768/FULL/EFFECTS/FROSTBITE_CHILL_WIND/FROSTBITE_CHILL_WIND.PAM";
    private static final String FROST_GLACIER_FOG_FX =
            "768/FULL/EFFECTS/ZOMBOSS_GLACIER_FOGGING/ZOMBOSS_GLACIER_FOGGING.PAM";
    private static final String FROST_GLACIER_MIDDLE_FX =
            "768/FULL/EFFECTS/ZOMBOSS_GLACIER_MIDDLE/ZOMBOSS_GLACIER_MIDDLE.PAM";
    private static final float FROST_MISSILE_IMPACT_SECONDS = 0.98f;
    private static final float FROST_WIND_IMPACT_SECONDS = 0.78f;
    private static final float FROST_COLUMN_IMPACT_SECONDS = 0.92f;
    private static final String BEACH_SHARK_FX =
            "768/FULL/EFFECTS/ZOMBOSS_SHARK_PROJECTILE/ZOMBOSS_SHARK_PROJECTILE.PAM";
    private static final String BEACH_TURBINE_WIND_FX =
            "768/FULL/EFFECTS/ZOMBOSS_TURBINE_WIND/ZOMBOSS_TURBINE_WIND.PAM";
    private static final String BEACH_PLANT_PULLED_FX =
            "768/FULL/EFFECTS/ZOMBOSS_PLANT_PULLED/ZOMBOSS_PLANT_PULLED.PAM";
    private static final String ZOMBOSS_DAMAGE_CHUNKS_FX =
            "768/INITIAL/EFFECTS/ZOMBOSS_DAMAGE_CHUNKS/ZOMBOSS_DAMAGE_CHUNKS.PAM";
    private static final float BEACH_SHARK_IMPACT_SECONDS = 1.12f;
    private static final int MAX_BEACH_SHARKS = 6;
    private static final int BEACH_SUCTION_STREAKS = 12;

    private final Group root = new Group();
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final Texture whiteTexture;
    private PamEnvironmentActor actor;
    private PamEnvironmentActor egyptReticle;
    private PamEnvironmentActor egyptMissile;
    private PamEnvironmentActor egyptExplosion;
    private final PamEnvironmentActor[] darkFireballs = new PamEnvironmentActor[MAX_DARK_FIREBALLS];
    private final Image[] darkTargetWarnings = new Image[MAX_DARK_FIREBALLS];
    private final Image[] darkRowWarnings = new Image[2];
    private final Map<Integer, Group> darkBurnTiles = new HashMap<>();
    private PamEnvironmentActor frostReticle;
    private PamEnvironmentActor frostMissile;
    private PamEnvironmentActor frostExplosion;
    private final PamEnvironmentActor[] frostWinds = new PamEnvironmentActor[2];
    private final Image[] frostRowWarnings = new Image[2];
    private Image frostColumnWarning;
    private PamEnvironmentActor frostColumnFog;
    private final PamEnvironmentActor[] frostColumnBursts = new PamEnvironmentActor[BattlefieldLayout.ROWS];
    private final PamEnvironmentActor[] beachSharks = new PamEnvironmentActor[MAX_BEACH_SHARKS];
    private final Image[] beachSharkWarnings = new Image[MAX_BEACH_SHARKS];
    private final Image[] beachSuctionStreaks = new Image[BEACH_SUCTION_STREAKS];
    private final PamEnvironmentActor[] beachTurbineWinds = new PamEnvironmentActor[2];
    private final PamEnvironmentActor[] beachPullImpacts = new PamEnvironmentActor[2];
    private final float[] beachPullImpactRemaining = new float[2];
    private GameWorld actorWorld;
    private int lastHealth = -1;
    private int lastStunSequence = -1;
    private int lastSpawnSequence = -1;
    private int lastRowMoveSequence = -1;
    private int lastEgyptMissileSequence = -1;
    private int lastDarkFireballSequence = -1;
    private int lastDarkRowInfernoSequence = -1;
    private int lastFrostMissileSequence = -1;
    private int lastFrostWindSequence = -1;
    private int lastFrostColumnSequence = -1;
    private int lastBeachSharkSequence = -1;
    private int lastBeachTurbineSequence = -1;
    private int previousTopRow = 1;
    private float displayedCenterY = Float.NaN;
    private float spawnVisualRemaining;
    private float rowMoveVisualRemaining;
    private float stunIntroRemaining;
    private float stunOutroRemaining;
    private boolean wasStunned;

    public ZombossBattleLayer(BattlefieldLayout layout, PamPlayer pamPlayer, Texture whiteTexture) {
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.whiteTexture = whiteTexture;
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
        syncDarkEffects(boss);
        syncFrostEffects(boss);
        syncBeachEffects(engine, boss, delta);

        if (boss.getHealth() < lastHealth) {
            actor.triggerHitFlash();
            spawnPhaseDamageChunks(boss, lastHealth);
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

        darkBurnTiles.clear();
        for (int i = 0; i < MAX_DARK_FIREBALLS; i++) {
            darkFireballs[i] = null;
            darkTargetWarnings[i] = null;
        }
        for (int i = 0; i < darkRowWarnings.length; i++) {
            darkRowWarnings[i] = null;
        }
        if (actorWorld == GameWorld.DARK_AGES) {
            for (int i = 0; i < MAX_DARK_FIREBALLS; i++) {
                PamEnvironmentActor fireball = new PamEnvironmentActor(
                        pamPlayer, DARK_FIREBALL_FX, "fall", 0.48f, 0f, 0f);
                fireball.setVisible(false);
                darkFireballs[i] = fireball;
                root.addActor(fireball);

                if (whiteTexture != null) {
                    Image warning = new Image(whiteTexture);
                    warning.setTouchable(Touchable.disabled);
                    warning.setVisible(false);
                    darkTargetWarnings[i] = warning;
                    root.addActor(warning);
                    warning.toBack();
                }
            }
            if (whiteTexture != null) {
                for (int i = 0; i < darkRowWarnings.length; i++) {
                    Image warning = new Image(whiteTexture);
                    warning.setTouchable(Touchable.disabled);
                    warning.setVisible(false);
                    darkRowWarnings[i] = warning;
                    root.addActor(warning);
                    warning.toBack();
                }
            }
        }

        frostReticle = null;
        frostMissile = null;
        frostExplosion = null;
        frostColumnWarning = null;
        frostColumnFog = null;
        for (int i = 0; i < frostWinds.length; i++) {
            frostWinds[i] = null;
            frostRowWarnings[i] = null;
        }
        for (int i = 0; i < frostColumnBursts.length; i++) {
            frostColumnBursts[i] = null;
        }
        if (actorWorld == GameWorld.FROSTBITE_CAVES) {
            frostReticle = new PamEnvironmentActor(
                    pamPlayer, FROST_MISSILE_FX, "missile_lock_reticle", 0.48f, 0f, 0f);
            frostMissile = new PamEnvironmentActor(
                    pamPlayer, FROST_MISSILE_FX, "missile", 0.52f, 0f, 0f);
            frostExplosion = new PamEnvironmentActor(
                    pamPlayer, FROST_MISSILE_FX, "missile_explosion", 0.52f, 0f, 0f);
            frostReticle.setVisible(false);
            frostMissile.setVisible(false);
            frostExplosion.setVisible(false);
            root.addActor(frostReticle);
            root.addActor(frostMissile);
            root.addActor(frostExplosion);
            frostReticle.toBack();

            for (int i = 0; i < frostWinds.length; i++) {
                PamEnvironmentActor wind = new PamEnvironmentActor(
                        pamPlayer, FROST_WIND_FX, "animation", 1.02f, 0f, 0f);
                wind.setVisible(false);
                frostWinds[i] = wind;
                root.addActor(wind);
                if (whiteTexture != null) {
                    Image warning = new Image(whiteTexture);
                    warning.setTouchable(Touchable.disabled);
                    warning.setVisible(false);
                    frostRowWarnings[i] = warning;
                    root.addActor(warning);
                    warning.toBack();
                }
            }

            if (whiteTexture != null) {
                frostColumnWarning = new Image(whiteTexture);
                frostColumnWarning.setTouchable(Touchable.disabled);
                frostColumnWarning.setVisible(false);
                root.addActor(frostColumnWarning);
                frostColumnWarning.toBack();
            }
            frostColumnFog = new PamEnvironmentActor(
                    pamPlayer, FROST_GLACIER_FOG_FX, "animation", 0.82f, 0f, 0f);
            frostColumnFog.setVisible(false);
            root.addActor(frostColumnFog);
            for (int i = 0; i < frostColumnBursts.length; i++) {
                PamEnvironmentActor burst = new PamEnvironmentActor(
                        pamPlayer, FROST_GLACIER_MIDDLE_FX, "animation", 0.44f, 0f, 0f);
                burst.setVisible(false);
                frostColumnBursts[i] = burst;
                root.addActor(burst);
            }
        }

        for (int i = 0; i < beachSharks.length; i++) {
            beachSharks[i] = null;
            beachSharkWarnings[i] = null;
        }
        for (int i = 0; i < beachSuctionStreaks.length; i++) {
            beachSuctionStreaks[i] = null;
        }
        for (int i = 0; i < beachTurbineWinds.length; i++) {
            beachTurbineWinds[i] = null;
            beachPullImpacts[i] = null;
            beachPullImpactRemaining[i] = 0f;
        }
        if (actorWorld == GameWorld.BIG_WAVE_BEACH && whiteTexture != null) {
            for (int i = 0; i < beachSharks.length; i++) {
                PamEnvironmentActor shark = new PamEnvironmentActor(
                        pamPlayer, BEACH_SHARK_FX, "idle", 0.54f, 0f, 0f);
                shark.setVisible(false);
                beachSharks[i] = shark;
                root.addActor(shark);

                Image warning = new Image(whiteTexture);
                warning.setTouchable(Touchable.disabled);
                warning.setVisible(false);
                beachSharkWarnings[i] = warning;
                root.addActor(warning);
                warning.toBack();
            }
            for (int i = 0; i < beachSuctionStreaks.length; i++) {
                Image streak = new Image(whiteTexture);
                streak.setTouchable(Touchable.disabled);
                streak.setVisible(false);
                beachSuctionStreaks[i] = streak;
                root.addActor(streak);
                streak.toBack();
            }
            for (int i = 0; i < beachTurbineWinds.length; i++) {
                PamEnvironmentActor wind = new PamEnvironmentActor(
                        pamPlayer, BEACH_TURBINE_WIND_FX, "animation", 1.10f, 0f, 0f);
                wind.setVisible(false);
                beachTurbineWinds[i] = wind;
                root.addActor(wind);
                wind.toBack();

                PamEnvironmentActor pulled = new PamEnvironmentActor(
                        pamPlayer, BEACH_PLANT_PULLED_FX, "animation", 0.58f, 0f, 0f);
                pulled.setVisible(false);
                beachPullImpacts[i] = pulled;
                root.addActor(pulled);
            }
        }

        lastHealth = boss.getHealth();
        lastStunSequence = boss.getStunSequence();
        lastSpawnSequence = boss.getSpawnSequence();
        lastRowMoveSequence = boss.getRowMoveSequence();
        lastEgyptMissileSequence = boss.getEgyptMissileSequence();
        lastDarkFireballSequence = boss.getDarkFireballSequence();
        lastDarkRowInfernoSequence = boss.getDarkRowInfernoSequence();
        lastFrostMissileSequence = boss.getFrostMissileSequence();
        lastFrostWindSequence = boss.getFrostWindSequence();
        lastFrostColumnSequence = boss.getFrostColumnSequence();
        lastBeachSharkSequence = boss.getBeachSharkSequence();
        lastBeachTurbineSequence = boss.getBeachTurbineSequence();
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

    /** Uses the supplied common Zomboss debris burst at each major damage break. */
    private void spawnPhaseDamageChunks(ZombossState boss, int previousHealth) {
        if (boss == null || actor == null || previousHealth < 0) {
            return;
        }
        int current = boss.getHealth();
        String clip = null;
        int twoThirds = ZombossState.MAX_HEALTH * 2 / 3;
        int oneThird = ZombossState.MAX_HEALTH / 3;
        if (previousHealth > twoThirds && current <= twoThirds) {
            clip = "animation";
        } else if (previousHealth > oneThird && current <= oneThird) {
            clip = "animation2";
        } else if (previousHealth > 0 && current <= 0) {
            clip = "animation3";
        }
        if (clip == null) {
            return;
        }
        PamTransientEffectActor chunks = new PamTransientEffectActor(
                pamPlayer, ZOMBOSS_DAMAGE_CHUNKS_FX, clip,
                0.72f, 0f, 0f, 0.85f);
        chunks.setBounds(actor.getX(), actor.getY(), actor.getWidth(), actor.getHeight());
        root.addActor(chunks);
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

        if (boss.getWorld() == GameWorld.DARK_AGES
                && boss.getDarkAttack() != ZombossState.DarkAttack.NONE) {
            if (boss.getDarkAttack() == ZombossState.DarkAttack.FIREBALL_VOLLEY) {
                // The dragon PAM has a real start -> spit loop -> end sequence.
                // Keeping only fire_bomb$2 made the throw look frozen during the
                // actual projectile flight.
                double elapsed = boss.getDarkAttackElapsed();
                double duration = Math.max(0.01, boss.getDarkAttackDuration());
                if (elapsed < 0.34) {
                    actor.setClip("fire_bomb$2");
                } else if (elapsed < DARK_FIREBALL_IMPACT_SECONDS) {
                    actor.setClip("fire_bomb_loop");
                } else if (elapsed < duration) {
                    actor.setClip("fire_bomb_end");
                }
            } else {
                double progress = boss.getDarkAttackElapsed()
                        / Math.max(0.01, boss.getDarkAttackDuration());
                if (progress < 0.28) {
                    actor.setClip("fire_attack");
                } else if (progress < 0.78) {
                    actor.setClip("fire_attack_idle");
                } else {
                    actor.setClip("fire_attack_end");
                }
            }
            return;
        }

        if (boss.getWorld() == GameWorld.FROSTBITE_CAVES
                && boss.getFrostAttack() != ZombossState.FrostAttack.NONE) {
            if (boss.getFrostAttack() == ZombossState.FrostAttack.ICE_MISSILE) {
                actor.setClip("slingshot");
            } else if (boss.getFrostAttack() == ZombossState.FrostAttack.ICY_WIND) {
                int variant = 1 + Math.floorMod(boss.getFrostWindSequence() - 1, 4);
                actor.setClip("wind_" + variant + "$");
            } else {
                actor.setClip(frostColumnClip(boss.getFrostFrozenColumn()));
            }
            return;
        }

        if (boss.getWorld() == GameWorld.BIG_WAVE_BEACH
                && boss.getBeachAttack() != ZombossState.BeachAttack.NONE) {
            if (boss.getBeachAttack() == ZombossState.BeachAttack.BABY_SHARKS) {
                actor.setClip("spawn");
            } else {
                double elapsed = boss.getBeachAttackElapsed();
                double duration = Math.max(0.01, boss.getBeachAttackDuration());
                if (elapsed < 0.55) {
                    actor.setClip("suction_on");
                } else if (elapsed < duration - 0.55) {
                    actor.setClip("suction_loop");
                } else {
                    actor.setClip("suction_off");
                }
            }
            return;
        }

        if (boss.getSpawnSequence() != lastSpawnSequence) {
            lastSpawnSequence = boss.getSpawnSequence();
            spawnVisualRemaining = actorWorld == GameWorld.ANCIENT_EGYPT ? 1.34f : 1.05f;
            actor.restartClip(spawnClip("zombie_portal_start"));
        }
        if (spawnVisualRemaining > 0f) {
            if (actorWorld == GameWorld.ANCIENT_EGYPT) {
                if (spawnVisualRemaining < 0.28f) {
                    // The supplied Egypt PAM includes a real portal close clip;
                    // previously the portal snapped straight from loop to idle.
                    actor.setClip("zombie_portal_end$");
                } else if (spawnVisualRemaining < 0.82f) {
                    actor.setClip("zombie_portal_loop");
                }
            } else if (spawnVisualRemaining < 0.62f) {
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
            if (actorWorld == GameWorld.BIG_WAVE_BEACH) {
                // Beach Zomboss actually submerges, moves under water, then
                // emerges at the new pair of rows. These clips are present in
                // ZOMBIE_BEACH_ZOMBOSS.PAM and look much better than an idle glide.
                if (rowMoveVisualRemaining > 0.52f) {
                    actor.setClip("submerge");
                } else if (rowMoveVisualRemaining > 0.24f) {
                    actor.setClip("submerged");
                } else {
                    actor.setClip("emerge");
                }
            }
            return;
        }

        actor.resumeIdleCycle();
    }

    private String stunClip(String preferred) {
        // Boss PAMs do not use one universal naming convention.
        if (actorWorld == GameWorld.FROSTBITE_CAVES) {
            return "stun";
        }
        if (actorWorld == GameWorld.DARK_AGES) {
            return switch (preferred) {
                case "stun_start" -> "stun_start$2";
                case "stun_end" -> "stun_end$4";
                default -> "stun_loop";
            };
        }
        return preferred;
    }

    private String spawnClip(String egyptPreferred) {
        if (actorWorld == GameWorld.ANCIENT_EGYPT) {
            return egyptPreferred;
        }
        if (actorWorld == GameWorld.DARK_AGES) {
            return "summoning$2";
        }
        if (actorWorld == GameWorld.BIG_WAVE_BEACH) {
            return "spawn";
        }
        // Other chapters keep their current idle presentation until their
        // chapter-specific passes add authored summon clips.
        return "idle";
    }

    private String rowMoveClip(boolean movingDown) {
        if (actorWorld == GameWorld.ANCIENT_EGYPT) {
            return movingDown ? "walk_down" : "walk_up";
        }
        if (actorWorld == GameWorld.BIG_WAVE_BEACH) {
            return "submerge";
        }
        return "idle";
    }

    private String frostColumnClip(int column) {
        int variant = 1 + Math.floorMod(column, 6);
        return switch (variant) {
            case 1 -> "glacier_column_1$";
            case 5 -> "glacier_column_5$";
            case 6 -> "glacier_column_6$";
            default -> "glacier_column_" + variant;
        };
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

    private void syncFrostEffects(ZombossState boss) {
        if (boss.getWorld() != GameWorld.FROSTBITE_CAVES) {
            return;
        }

        ZombossState.FrostAttack attack = boss.getFrostAttack();
        float elapsed = (float) boss.getFrostAttackElapsed();

        // --- Ice missile --------------------------------------------------
        boolean missileAttack = attack == ZombossState.FrostAttack.ICE_MISSILE
                && boss.getFrostTargetRow() >= 0 && boss.getFrostTargetColumn() >= 0;
        if (frostReticle != null && frostMissile != null && frostExplosion != null) {
            if (!missileAttack) {
                frostReticle.setVisible(false);
                frostMissile.setVisible(false);
                frostExplosion.setVisible(false);
            } else {
                if (boss.getFrostMissileSequence() != lastFrostMissileSequence) {
                    lastFrostMissileSequence = boss.getFrostMissileSequence();
                    frostReticle.restartClip("missile_lock_reticle");
                    frostMissile.setVisible(false);
                    frostExplosion.setVisible(false);
                }

                Rectangle target = layout.cellBounds(
                        boss.getFrostTargetRow(), boss.getFrostTargetColumn());
                float targetX = target.x + target.width * 0.5f;
                float targetY = target.y + target.height * 0.52f;
                frostReticle.setVisible(elapsed < 0.80f);
                frostReticle.setBounds(targetX - target.width * 0.62f,
                        targetY - target.height * 0.62f,
                        target.width * 1.24f, target.height * 1.24f);

                float launchStart = 0.38f;
                if (elapsed >= launchStart && elapsed < FROST_MISSILE_IMPACT_SECONDS) {
                    if (!frostMissile.isVisible()) {
                        frostMissile.restartClip("missile");
                    }
                    frostMissile.setVisible(true);
                    float p = Math.max(0f, Math.min(1f,
                            (elapsed - launchStart)
                                    / (FROST_MISSILE_IMPACT_SECONDS - launchStart)));
                    float startX = actor.getX() + actor.getWidth() * 0.18f;
                    float startY = actor.getY() + actor.getHeight() * 0.74f;
                    float x = startX + (targetX - startX) * p;
                    float y = startY + (targetY - startY) * p
                            + (float) Math.sin(p * Math.PI) * 104f;
                    float size = Math.max(58f, target.width * 0.82f);
                    frostMissile.setBounds(x - size * 0.5f, y - size * 0.5f, size, size);
                } else {
                    frostMissile.setVisible(false);
                }

                boolean impactVisible = elapsed >= FROST_MISSILE_IMPACT_SECONDS;
                if (impactVisible && !frostExplosion.isVisible()) {
                    frostExplosion.restartClip("missile_explosion");
                }
                frostExplosion.setVisible(impactVisible);
                if (impactVisible) {
                    float size = Math.max(100f, target.width * 1.55f);
                    frostExplosion.setBounds(targetX - size * 0.5f,
                            targetY - size * 0.5f, size, size);
                }
            }
        }

        // --- Icy wind -----------------------------------------------------
        List<Integer> windRows = boss.getFrostWindRows();
        boolean windAttack = attack == ZombossState.FrostAttack.ICY_WIND;
        if (boss.getFrostWindSequence() != lastFrostWindSequence) {
            lastFrostWindSequence = boss.getFrostWindSequence();
            for (PamEnvironmentActor wind : frostWinds) {
                if (wind != null) {
                    wind.restartClip("animation");
                    wind.setVisible(false);
                }
            }
        }
        Rectangle board = layout.boardBounds();
        for (int i = 0; i < frostWinds.length; i++) {
            PamEnvironmentActor wind = frostWinds[i];
            Image warning = frostRowWarnings[i];
            boolean active = windAttack && i < windRows.size();
            if (!active) {
                if (wind != null) wind.setVisible(false);
                if (warning != null) warning.setVisible(false);
                continue;
            }
            int row = windRows.get(i);
            Rectangle cell = layout.cellBounds(row, 0);
            if (warning != null) {
                boolean showWarning = elapsed < 0.42f;
                warning.setVisible(showWarning);
                if (showWarning) {
                    float pulse = 0.10f + 0.08f
                            * (0.5f + 0.5f * (float) Math.sin(elapsed * 16f + i));
                    warning.setColor(0.48f, 0.92f, 1f, pulse);
                    warning.setBounds(board.x, cell.y, board.width, cell.height);
                }
            }
            if (wind == null) continue;
            float start = 0.20f + i * 0.06f;
            float end = 1.54f + i * 0.03f;
            if (elapsed >= start && elapsed < end) {
                wind.setVisible(true);
                float p = Math.max(0f, Math.min(1f, (elapsed - start) / (end - start)));
                float width = layout.cellWidth() * 4.4f;
                float height = cell.height * 1.70f;
                float startX = board.x + board.width + width * 0.10f;
                float endX = board.x - width;
                float x = startX + (endX - startX) * p;
                float y = cell.y - cell.height * 0.34f;
                wind.setBounds(x, y, width, height);
            } else {
                wind.setVisible(false);
            }
        }

        // --- Frozen zombie column ----------------------------------------
        boolean columnAttack = attack == ZombossState.FrostAttack.FROZEN_COLUMN
                && boss.getFrostFrozenColumn() >= 0;
        if (boss.getFrostColumnSequence() != lastFrostColumnSequence) {
            lastFrostColumnSequence = boss.getFrostColumnSequence();
            if (frostColumnFog != null) {
                frostColumnFog.setVisible(false);
            }
            for (PamEnvironmentActor burst : frostColumnBursts) {
                if (burst != null) {
                    burst.setVisible(false);
                }
            }
        }
        if (frostColumnFog != null) {
            boolean fogVisible = columnAttack && elapsed >= 0.18f
                    && elapsed < FROST_COLUMN_IMPACT_SECONDS + 0.52f;
            if (fogVisible && !frostColumnFog.isVisible()) {
                frostColumnFog.restartClip("animation");
            }
            frostColumnFog.setVisible(fogVisible);
            if (fogVisible) {
                Rectangle top = layout.cellBounds(0, boss.getFrostFrozenColumn());
                Rectangle bottom = layout.cellBounds(BattlefieldLayout.ROWS - 1,
                        boss.getFrostFrozenColumn());
                float y = Math.min(top.y, bottom.y);
                float h = Math.max(top.y + top.height, bottom.y + bottom.height) - y;
                frostColumnFog.setBounds(top.x - top.width * 0.70f,
                        y - top.height * 0.18f,
                        top.width * 2.40f, h + top.height * 0.36f);
            }
        }
        if (frostColumnWarning != null) {
            frostColumnWarning.setVisible(columnAttack && elapsed < FROST_COLUMN_IMPACT_SECONDS);
            if (frostColumnWarning.isVisible()) {
                Rectangle top = layout.cellBounds(0, boss.getFrostFrozenColumn());
                Rectangle bottom = layout.cellBounds(BattlefieldLayout.ROWS - 1,
                        boss.getFrostFrozenColumn());
                float y = Math.min(top.y, bottom.y);
                float h = Math.max(top.y + top.height, bottom.y + bottom.height) - y;
                float pulse = 0.12f + 0.10f
                        * (0.5f + 0.5f * (float) Math.sin(elapsed * 14f));
                frostColumnWarning.setColor(0.60f, 0.94f, 1f, pulse);
                frostColumnWarning.setBounds(top.x + 2f, y + 2f, top.width - 4f, h - 4f);
            }
        }
        for (int row = 0; row < frostColumnBursts.length; row++) {
            PamEnvironmentActor burst = frostColumnBursts[row];
            if (burst == null) continue;
            boolean show = columnAttack
                    && elapsed >= FROST_COLUMN_IMPACT_SECONDS
                    && elapsed < FROST_COLUMN_IMPACT_SECONDS + 0.82f;
            if (show && !burst.isVisible()) {
                burst.restartClip(switch (row % 3) {
                    case 1 -> "animation2";
                    case 2 -> "animation3";
                    default -> "animation";
                });
            }
            burst.setVisible(show);
            if (show) {
                Rectangle cell = layout.cellBounds(row, boss.getFrostFrozenColumn());
                float cx = cell.x + cell.width * 0.5f;
                float cy = cell.y + cell.height * 0.52f;
                float size = Math.max(84f, cell.width * 1.26f);
                burst.setBounds(cx - size * 0.5f, cy - size * 0.5f, size, size);
            }
        }
    }

    private void syncBeachEffects(GameEngine engine, ZombossState boss, float delta) {
        if (boss.getWorld() != GameWorld.BIG_WAVE_BEACH || whiteTexture == null) {
            return;
        }

        float elapsed = (float) boss.getBeachAttackElapsed();
        boolean sharks = boss.getBeachAttack() == ZombossState.BeachAttack.BABY_SHARKS;
        List<model.Position> targets = boss.getBeachSharkTargets();
        if (boss.getBeachSharkSequence() != lastBeachSharkSequence) {
            lastBeachSharkSequence = boss.getBeachSharkSequence();
            for (PamEnvironmentActor shark : beachSharks) {
                if (shark != null) {
                    shark.clearActions();
                    shark.setColor(Color.WHITE);
                    shark.setVisible(false);
                }
            }
        }

        for (int i = 0; i < beachSharks.length; i++) {
            PamEnvironmentActor shark = beachSharks[i];
            Image warning = beachSharkWarnings[i];
            boolean active = sharks && i < targets.size();
            if (!active) {
                if (shark != null) shark.setVisible(false);
                if (warning != null) warning.setVisible(false);
                continue;
            }

            model.Position target = targets.get(i);
            Rectangle cell = layout.cellBounds(target.getRow(), target.getColumn());
            float cx = cell.x + cell.width * 0.50f;
            float surfaceY = cell.y + cell.height * 0.46f;
            if (warning != null) {
                boolean warn = elapsed < 0.68f;
                warning.setVisible(warn);
                if (warn) {
                    float pulse = 0.09f + 0.08f * (0.5f + 0.5f
                            * (float) Math.sin(elapsed * 15f + i));
                    warning.setColor(0.18f, 0.88f, 1f, pulse);
                    warning.setBounds(cell.x + 4f, cell.y + 4f,
                            cell.width - 8f, cell.height - 8f);
                }
            }
            if (shark == null) continue;
            float stagger = i * 0.035f;
            float local = elapsed - stagger;
            boolean show = local >= 0.18f && local < 1.62f;
            shark.setVisible(show);
            if (!show) continue;

            float p;
            float y;
            float scale;
            float alpha;
            if (local < 0.72f) {
                // A fin/body rises from below the water surface.
                p = Math.max(0f, Math.min(1f, (local - 0.18f) / 0.54f));
                p = p * p * (3f - 2f * p);
                y = surfaceY - cell.height * (0.78f - 0.56f * p);
                scale = 0.72f + 0.28f * p;
                alpha = Math.min(1f, p * 1.6f);
            } else if (local < BEACH_SHARK_IMPACT_SECONDS) {
                p = (local - 0.72f) / (BEACH_SHARK_IMPACT_SECONDS - 0.72f);
                y = surfaceY - cell.height * 0.22f + cell.height * 0.20f * p;
                scale = 1f + 0.18f * p;
                alpha = 1f;
            } else {
                p = Math.max(0f, Math.min(1f,
                        (local - BEACH_SHARK_IMPACT_SECONDS) / 0.50f));
                y = surfaceY - cell.height * 0.02f - cell.height * 0.50f * p;
                scale = 1.18f - 0.36f * p;
                alpha = 1f - p;
            }
            if (local < 0.72f) {
                shark.setClip((i & 1) == 0 ? "idle" : "idle2");
            } else if (local < BEACH_SHARK_IMPACT_SECONDS) {
                shark.setClip("attack");
            } else {
                shark.setClip("submerge");
            }
            float w = cell.width * 1.42f * scale;
            float h = cell.height * 1.34f * scale;
            shark.setBounds(cx - w * 0.50f, y - h * 0.28f, w, h);
            shark.setColor(1f, 1f, 1f, alpha);
        }

        boolean turbine = boss.getBeachAttack() == ZombossState.BeachAttack.TURBINE;
        if (boss.getBeachTurbineSequence() != lastBeachTurbineSequence) {
            lastBeachTurbineSequence = boss.getBeachTurbineSequence();
            for (PamEnvironmentActor wind : beachTurbineWinds) {
                if (wind != null) {
                    wind.restartClip("animation");
                }
            }
        }
        Rectangle board = layout.boardBounds();

        // Use the actual Zomboss turbine-wind PAM for the two affected rows.
        // The thin procedural streaks remain only as a subtle speed cue.
        for (int i = 0; i < beachTurbineWinds.length; i++) {
            PamEnvironmentActor wind = beachTurbineWinds[i];
            if (wind == null) continue;
            wind.setVisible(turbine);
            if (turbine) {
                int row = boss.getTopRow() + i;
                Rectangle lane = layout.cellBounds(row, 0);
                wind.setBounds(board.x - layout.cellWidth() * 0.15f,
                        lane.y - lane.height * 0.42f,
                        board.width + layout.cellWidth() * 0.30f,
                        lane.height * 1.84f);
            }
        }

        for (int i = 0; i < beachSuctionStreaks.length; i++) {
            Image streak = beachSuctionStreaks[i];
            if (streak == null) continue;
            streak.setVisible(turbine);
            if (!turbine) continue;
            int row = boss.getTopRow() + (i & 1);
            Rectangle lane = layout.cellBounds(row, 0);
            float phase = (elapsed * 1.65f + i * 0.137f) % 1f;
            float x = board.x + phase * board.width;
            float length = layout.cellWidth() * (0.42f + (i % 3) * 0.13f);
            float thickness = 1.6f + (i % 3) * 0.65f;
            float y = lane.y + lane.height * (0.18f + 0.12f * (i % 6));
            streak.setColor(0.72f, 0.96f, 1f, 0.10f + 0.04f * (i % 3));
            streak.setBounds(x, y, length, thickness);
        }

        // The asset pack also contains the dedicated plant-pulled impact. Show
        // it at the mouth whenever a plant is about to complete its pull.
        for (int i = 0; i < beachPullImpactRemaining.length; i++) {
            beachPullImpactRemaining[i] = Math.max(0f,
                    beachPullImpactRemaining[i] - Math.max(0f, delta));
        }
        if (turbine && engine != null) {
            for (model.inGame.plant.Plant plant : engine.getGameMap().getPlants()) {
                if (plant == null || plant.isDead() || plant.getPosition() == null) continue;
                int localRow = plant.getPosition().getRow() - boss.getTopRow();
                if (localRow < 0 || localRow >= beachPullImpacts.length) continue;
                double fraction = boss.getBeachTurbinePlantPullFraction(plant);
                if (fraction >= 0.78) {
                    PamEnvironmentActor impact = beachPullImpacts[localRow];
                    if (impact != null && beachPullImpactRemaining[localRow] <= 0f) {
                        impact.restartClip(localRow == 0 ? "animation" : "animation2");
                    }
                    beachPullImpactRemaining[localRow] = 0.52f;
                }
            }
        }
        for (int i = 0; i < beachPullImpacts.length; i++) {
            PamEnvironmentActor impact = beachPullImpacts[i];
            if (impact == null) continue;
            boolean show = beachPullImpactRemaining[i] > 0f;
            impact.setVisible(show);
            if (show) {
                int row = boss.getTopRow() + i;
                Rectangle mouth = layout.cellBounds(row, BattlefieldLayout.COLUMNS - 1);
                float size = Math.max(92f, mouth.width * 1.45f);
                impact.setBounds(mouth.x + mouth.width * 0.03f - size * 0.5f,
                        mouth.y + mouth.height * 0.50f - size * 0.5f,
                        size, size);
            }
        }
    }

    private void syncDarkEffects(ZombossState boss) {
        if (boss.getWorld() != GameWorld.DARK_AGES) {
            return;
        }

        List<model.Position> targets = boss.getDarkFireballTargets();
        float elapsed = (float) boss.getDarkAttackElapsed();
        boolean volley = boss.getDarkAttack() == ZombossState.DarkAttack.FIREBALL_VOLLEY;

        if (boss.getDarkFireballSequence() != lastDarkFireballSequence) {
            lastDarkFireballSequence = boss.getDarkFireballSequence();
            for (PamEnvironmentActor fireball : darkFireballs) {
                if (fireball != null) {
                    fireball.restartClip("fall");
                    fireball.setVisible(false);
                }
            }
        }

        final float launchStart = 0.34f;
        for (int i = 0; i < MAX_DARK_FIREBALLS; i++) {
            PamEnvironmentActor fireball = darkFireballs[i];
            Image warning = darkTargetWarnings[i];
            boolean activeTarget = volley && i < targets.size();
            if (!activeTarget) {
                if (fireball != null) fireball.setVisible(false);
                if (warning != null) warning.setVisible(false);
                continue;
            }

            model.Position targetPosition = targets.get(i);
            Rectangle target = layout.cellBounds(
                    targetPosition.getRow(), targetPosition.getColumn());
            float targetX = target.x + target.width * 0.5f;
            float targetY = target.y + target.height * 0.52f;

            if (warning != null) {
                boolean warningVisible = elapsed < DARK_FIREBALL_IMPACT_SECONDS;
                warning.setVisible(warningVisible);
                if (warningVisible) {
                    float pulse = 0.14f + 0.10f
                            * (0.5f + 0.5f * (float) Math.sin(elapsed * 13f + i));
                    warning.setColor(1f, 0.18f, 0.02f, pulse);
                    warning.setBounds(target.x + 3f, target.y + 3f,
                            target.width - 6f, target.height - 6f);
                }
            }

            if (fireball == null) continue;
            if (elapsed >= launchStart && elapsed < DARK_FIREBALL_IMPACT_SECONDS) {
                if (!fireball.isVisible() || !"fall".equals(fireball.getClip())) {
                    fireball.restartClip("fall");
                }
                fireball.setVisible(true);
                float staggeredStart = launchStart + i * 0.055f;
                float p = Math.max(0f, Math.min(1f,
                        (elapsed - staggeredStart)
                                / (DARK_FIREBALL_IMPACT_SECONDS - staggeredStart)));
                // Slightly stagger launches while keeping the model-owned impact
                // simultaneous, so every projectile still arrives cleanly.
                float startX = actor.getX() + actor.getWidth() * 0.20f;
                float startY = actor.getY() + actor.getHeight() * 0.67f;
                float x = startX + (targetX - startX) * p;
                float y = startY + (targetY - startY) * p
                        + (float) Math.sin(p * Math.PI) * (92f + i * 8f);
                float size = Math.max(58f, target.width * 0.86f);
                fireball.setBounds(x - size * 0.5f, y - size * 0.5f, size, size);
            } else if (elapsed >= DARK_FIREBALL_IMPACT_SECONDS
                    && elapsed < boss.getDarkAttackDuration()) {
                String impactClip = (i & 1) == 0 ? "impact$" : "impact2$";
                if (!impactClip.equals(fireball.getClip())) {
                    fireball.restartClip(impactClip);
                }
                fireball.setVisible(true);
                float size = Math.max(86f, target.width * 1.32f);
                fireball.setBounds(targetX - size * 0.5f,
                        targetY - size * 0.5f, size, size);
            } else {
                fireball.setVisible(false);
            }
        }

        boolean rowInferno = boss.getDarkAttack() == ZombossState.DarkAttack.ROW_INFERNO;
        if (boss.getDarkRowInfernoSequence() != lastDarkRowInfernoSequence) {
            lastDarkRowInfernoSequence = boss.getDarkRowInfernoSequence();
        }
        for (int i = 0; i < darkRowWarnings.length; i++) {
            Image warning = darkRowWarnings[i];
            if (warning == null) continue;
            boolean visible = rowInferno && elapsed < 0.86f;
            warning.setVisible(visible);
            if (visible) {
                int row = boss.getTopRow() + i;
                Rectangle first = layout.cellBounds(row, 0);
                Rectangle last = layout.cellBounds(row, BattlefieldLayout.COLUMNS - 1);
                float pulse = 0.10f + 0.09f
                        * (0.5f + 0.5f * (float) Math.sin(elapsed * 15f));
                warning.setColor(1f, 0.12f, 0.01f, pulse);
                warning.setBounds(first.x, first.y,
                        last.x + last.width - first.x, first.height);
            }
        }

        syncDarkBurningGround(boss);
    }

    private void syncDarkBurningGround(ZombossState boss) {
        if (whiteTexture == null) return;
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                int key = row * BattlefieldLayout.COLUMNS + column;
                double remaining = boss.getDarkBurnRemaining(row, column);
                Group tile = darkBurnTiles.get(key);
                if (remaining <= 0.0) {
                    if (tile != null) {
                        tile.remove();
                        darkBurnTiles.remove(key);
                    }
                    continue;
                }
                Rectangle cell = layout.cellBounds(row, column);
                if (tile == null) {
                    tile = createBurningTile(cell, key);
                    darkBurnTiles.put(key, tile);
                    root.addActor(tile);
                    // Burning terrain is part of the lawn and must remain below
                    // the boss/plant/zombie presentation.
                    tile.toBack();
                } else {
                    tile.setBounds(cell.x, cell.y, cell.width, cell.height);
                }
                float fade = remaining < 0.55
                        ? (float) Math.max(0.15, remaining / 0.55) : 1f;
                // During the two-row dragon breath, let the visible flames race
                // from Zomboss (right) toward the left lawn instead of turning
                // all 18 cells on in the same frame.
                if (boss.getDarkAttack() == ZombossState.DarkAttack.ROW_INFERNO
                        && row >= boss.getTopRow() && row <= boss.getBottomRow()) {
                    float afterImpact = (float) Math.max(0.0,
                            boss.getDarkAttackElapsed() - 0.86);
                    float sweepDelay = (BattlefieldLayout.COLUMNS - 1 - column) * 0.055f;
                    if (afterImpact < sweepDelay) {
                        fade = 0f;
                    } else if (afterImpact < sweepDelay + 0.16f) {
                        fade *= (afterImpact - sweepDelay) / 0.16f;
                    }
                }
                tile.getColor().a = fade;
            }
        }
    }

    private Group createBurningTile(Rectangle cell, int key) {
        Group tile = new Group();
        tile.setTouchable(Touchable.disabled);
        tile.setBounds(cell.x, cell.y, cell.width, cell.height);

        // Keep a subtle charred floor under the actual animated flame PAM. The
        // previous stretched white rectangles read like UI bars rather than fire.
        Image charred = new Image(whiteTexture);
        charred.setColor(0.16f, 0.018f, 0.008f, 0.42f);
        charred.setBounds(0f, 0f, cell.width, cell.height);
        tile.addActor(charred);

        Image ember = new Image(whiteTexture);
        ember.setColor(1f, 0.13f, 0.01f, 0.14f);
        ember.setBounds(cell.width * 0.06f, cell.height * 0.07f,
                cell.width * 0.88f, cell.height * 0.86f);
        ember.addAction(Actions.forever(Actions.sequence(
                Actions.alpha(0.25f, 0.28f),
                Actions.alpha(0.08f, 0.34f))));
        tile.addActor(ember);

        if (pamPlayer != null) {
            String clip = switch (Math.floorMod(key, 3)) {
                case 1 -> "idle2";
                case 2 -> "idle3";
                default -> "idle";
            };
            PamEnvironmentActor fire = new PamEnvironmentActor(
                    pamPlayer, DARK_BURN_TILE_FX, clip, 0.56f, 0f, 1.5f);
            fire.setBounds(0f, 0f, cell.width, cell.height);
            fire.setIdleClips(java.util.List.of(clip));
            fire.resumeIdleCycle();
            tile.addActor(fire);
        }
        return tile;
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
