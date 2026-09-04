package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import model.enums.ZombieType;
import model.inGame.zombie.Zombie;
import model.inGame.zombie.ZombieArmorPart;
import pvz.libpvz.pam.PamPlayer;

import java.util.HashMap;
import java.util.Map;

/**
 * Pure presentation actor for one model Zombie.
 *
 * It never changes gameplay state. It only:
 *  - asks ZombieGraphicsRegistry which clip represents current model state,
 *  - asks the registry which optional PAM parts should be visible,
 *  - draws the selected PAM.
 */
public final class PamZombieActor extends Actor {
    private static final float HIT_REACTION_SECONDS = 0.22f;
    private static final float PIANO_DAMAGE_SECONDS = 1.0f;
    private static final float FALLBACK_DEATH_SECONDS = 0.68f;
    private static final float CITRON_FLING_SECONDS = 0.72f;
    private static final double FINISH_LINE_WARNING_X = 1.35;
    private static final float GARGANTUAR_SMASH_RATE = 0.80f;
    private static final float RA_STEAL_ANIMATION_HOLD_SECONDS = 1.15f;
    private static final float ARCADE_CABINET_FRONT_OFFSET = 115f;
    private static final float BARREL_FRONT_OFFSET = 12f;
    private static final float TROGLOBITE_ICE_FRONT_OFFSET = 112f;
    private static final String ZOMBIE_ASH_PAM =
            "768/INITIAL/EFFECTS/ZOMBIE_ASH/ZOMBIE_ASH.PAM";
    private static final String ZOMBIE_ASH_CLIP = "animation";
    private static final String ARCADE_CABINET_PAM =
            "768/FULL/EFFECTS/80S_ARCADE_CABINET/"
                    + "80S_ARCADE_CABINET.PAM";
    private static final String TROGLOBITE_ICE_PAM =
            "768/FULL/EFFECTS/FROSTBITE_ICE_BLOCK_ZOMBIE/"
                    + "FROSTBITE_ICE_BLOCK_ZOMBIE.PAM";
    private static final String BARREL_PAM =
            "768/FULL/ZOMBIE/ZOMBIE_PIRATE_BARREL_PUSHER_BARREL/"
                    + "ZOMBIE_PIRATE_BARREL_PUSHER_BARREL.PAM";

    private final PamPlayer pamPlayer;

    private ZombieRenderable zombie;
    private ZombieAnimationInfo animationInfo;

    private String previewPamPath;
    private String previewClip;
    private boolean previewMode;

    private String currentClip;
    private float stateTime;

    private float scale = 0.52f;
    private float xOffset;
    private float yOffset;
    private boolean playing = true;

    private final Map<String, Boolean> partsVisibility =
            new HashMap<>();
    private final Map<String, Boolean> arcadeCabinetVisibility =
            new HashMap<>();
    private final Map<String, Boolean> barrelVisibility =
            new HashMap<>();

    private boolean visibilityBuilt;
    private int damageVisibilitySignature = Integer.MIN_VALUE;
    private final Map<String, Integer> previousArmorHealth = new HashMap<>();
    private int previousBodyDamageStage;
    private int hitReactionSequence;
    private int gargantuarSmashSequence;
    private int raStealSequence;
    private float raStealAnimationRemaining;
    private float hitReactionRemaining;
    private boolean deathAnimationStarted;
    private boolean deathUsesDedicatedClip;
    private float deathAnimationDuration;

    public PamZombieActor(
            PamPlayer pamPlayer,
            ZombieRenderable zombie,   // was: Zombie zombie
            ZombieAnimationInfo animationInfo
    ) {
        this.pamPlayer = pamPlayer;
        this.zombie = zombie;
        this.animationInfo = animationInfo;
        this.currentClip = chooseClip();
        this.hitReactionSequence =
                zombie.getIntState("HIT_REACTION_SEQUENCE", 0);
        this.gargantuarSmashSequence =
                zombie.getIntState("GARGANTUAR_SMASH_SEQUENCE", 0);
        this.raStealSequence =
                zombie.getIntState("RA_STEAL_SEQUENCE", 0);
        initializeDetachedPartTracking();
    }

    public PamZombieActor(
            PamPlayer pamPlayer,
            String pamPath,
            String clip,
            float scale
    ) {
        this.pamPlayer = pamPlayer;
        this.previewPamPath = pamPath;
        this.previewClip = clip;
        this.scale = scale;
        this.previewMode = true;
        this.currentClip = clip;
    }

    @Override
    public void act(float delta) {
        super.act(delta);

        if (previewMode) {
            if (playing) {
                stateTime += delta;
            }
            return;
        }

        if (zombie == null || animationInfo == null) {
            return;
        }

        updateHitReaction(delta);
        syncDetachedDamageParts();
        synchronizeGargantuarSmash();
        synchronizeRaStealAnimation(delta);

        int nextDamageSignature = damageVisibilitySignature();
        if (nextDamageSignature != damageVisibilitySignature) {
            damageVisibilitySignature = nextDamageSignature;
            visibilityBuilt = false;
        }

        ensurePartVisibility();

        String nextClip = chooseClip();

        if (nextClip != null
                && !nextClip.equals(currentClip)) {
            currentClip = nextClip;
            stateTime = 0f;
        }

        ZombieVisualState visualState =
                ZombieVisualStateResolver.resolve(zombie);

        if (visualState != ZombieVisualState.FROZEN
                && visualState != ZombieVisualState.STUNNED) {
            stateTime += animationDelta(delta);
        }
    }

    private float animationDelta(float delta) {
        if (zombie.getType() == ZombieType.GARGANTUAR
                && zombie.hasState("GARGANTUAR_SMASH_ELAPSED")) {
            return delta * GARGANTUAR_SMASH_RATE;
        }
        return delta;
    }

    private void updateHitReaction(float delta) {
        int nextSequence =
                zombie.getIntState("HIT_REACTION_SEQUENCE", 0);

        if (nextSequence != hitReactionSequence) {
            hitReactionSequence = nextSequence;
            // Damage feedback is a presentation requirement for every zombie, not
            // only the handful of types that have a dedicated damage clip.
            hitReactionRemaining =
                    zombie.getType() == ZombieType.PIANIST
                            ? PIANO_DAMAGE_SECONDS
                            : HIT_REACTION_SECONDS;
        }

        hitReactionRemaining = Math.max(
                0f,
                hitReactionRemaining - delta
        );
    }

    private void synchronizeGargantuarSmash() {
        if (zombie.getType() != ZombieType.GARGANTUAR) {
            return;
        }

        int nextSequence =
                zombie.getIntState(
                        "GARGANTUAR_SMASH_SEQUENCE",
                        0
                );

        if (nextSequence != gargantuarSmashSequence) {
            gargantuarSmashSequence = nextSequence;
            stateTime = 0f;
        }
    }

    private void synchronizeRaStealAnimation(float delta) {
        if (zombie.getType() != ZombieType.RA_ZOMBIE) {
            return;
        }

        int nextSequence =
                zombie.getIntState("RA_STEAL_SEQUENCE", 0);
        if (nextSequence != raStealSequence) {
            raStealSequence = nextSequence;
            raStealAnimationRemaining = RA_STEAL_ANIMATION_HOLD_SECONDS;
            stateTime = 0f;
        }

        if (zombie.getBooleanState("STEALING_SUN")
                || zombie.getBooleanState("STEALING")) {
            raStealAnimationRemaining = Math.max(
                    raStealAnimationRemaining,
                    0.35f
            );
        } else {
            raStealAnimationRemaining = Math.max(
                    0f,
                    raStealAnimationRemaining - Math.max(0f, delta)
            );
        }
    }

    @Override
    public void draw(
            Batch batch,
            float parentAlpha
    ) {
        if (pamPlayer == null) {
            return;
        }

        if (previewMode) {
            drawPreview(batch);
        } else {
            drawGameplay(batch, parentAlpha);
        }
    }

    private void drawPreview(Batch batch) {
        if (previewPamPath == null
                || previewClip == null) {
            return;
        }

        float centerX =
                getX() + getWidth() * 0.5f + xOffset;

        float centerY =
                getY() + getHeight() * 0.5f + yOffset;

        pamPlayer.draw(
                batch,
                previewPamPath,
                previewClip,
                stateTime,
                centerX,
                centerY,
                scale,
                scale,
                true
        );
    }

    private void drawGameplay(Batch batch, float parentAlpha) {
        if (zombie == null
                || animationInfo == null
                || currentClip == null) {
            return;
        }

        float centerX =
                getX() + getWidth() * 0.5f + xOffset;

        float centerY =
                getY() + getHeight() * 0.5f + yOffset;
        boolean ashDeath = deathAnimationStarted
                && zombie.getBooleanState("EXPLOSION_DEATH");
        String pamPath = ashDeath ? ZOMBIE_ASH_PAM : animationInfo.getPath();

        // The supplied Snorkel PAM has no dedicated swim/submerge clip. Phase 2
        // still requires the underwater state to be visually distinguishable,
        // so present the model's SUBMERGED flag by lowering and partially
        // water-tinting the zombie while preserving the authored walk artwork.
        boolean snorkelSubmerged = zombie.getType() == ZombieType.SNORKEL
                && (zombie.getBooleanState("SUBMERGED")
                || zombie.getBooleanState("UNDERWATER"));
        if (snorkelSubmerged) {
            centerY -= getHeight() * 0.18f;
        }

        float hitScale = 1f;
        if (hitReactionRemaining > 0f
                && zombie.getType() != ZombieType.PIANIST) {
            float progress =
                    1f - hitReactionRemaining
                            / HIT_REACTION_SECONDS;
            float pulse = MathUtils.sin(progress * MathUtils.PI);
            // One clean recoil away from the zombie's walking direction reads as
            // impact instead of the old small left/right jitter.
            centerX -= zombie.getDirection() * pulse * 8.0f;
            hitScale += pulse * 0.040f;
        }

        float deathRotation = 0f;
        float deathScaleX = 1f;
        float deathScaleY = 1f;
        if (deathAnimationStarted && zombie.getBooleanState("CITRON_PLANT_FOOD_FLUNG")) {
            float progress = deathProgress();
            centerX += getWidth() * 2.65f * progress;
            centerY += getHeight() * 1.15f
                    * MathUtils.sin(progress * MathUtils.PI);
            deathRotation = -zombie.getDirection() * 620f * progress;
            deathScaleX = 1f - 0.18f * progress;
            deathScaleY = 1f - 0.18f * progress;
        } else if (deathAnimationStarted && !deathUsesDedicatedClip) {
            // A handful of PAMs do not expose a die/death clip. Do not leave
            // those zombies standing in an idle pose after reaching zero HP:
            // give them a short presentation-only collapse while the manager
            // waits for removal. Dedicated PvZ2 death clips remain untouched.
            float progress = deathProgress();
            float fall = MathUtils.sin(progress * MathUtils.PI * 0.5f);
            centerY -= 12f * fall;
            deathRotation = -zombie.getDirection() * 11f * fall;
            deathScaleX += 0.06f * fall;
            deathScaleY -= 0.16f * fall;
        }

        float horizontalScale =
                zombie.getDirection() < 0
                        ? scale * hitScale * deathScaleX
                        : -scale * hitScale * deathScaleX;
        float verticalScale = scale * hitScale * deathScaleY;

        Matrix4 originalTransform =
                new Matrix4(
                        batch.getTransformMatrix()
                );

        Matrix4 zombieTransform =
                new Matrix4(originalTransform);

        zombieTransform.translate(
                centerX,
                centerY,
                0f
        );

        if (deathRotation != 0f) {
            zombieTransform.rotate(
                    0f, 0f, 1f, deathRotation
            );
        }

        zombieTransform.scale(
                horizontalScale,
                verticalScale,
                1f
        );

        zombieTransform.translate(
                -centerX,
                -centerY,
                0f
        );

        batch.setTransformMatrix(
                zombieTransform
        );

        drawTroglobiteIce(
                batch,
                centerX,
                centerY
        );

        drawBarrel(
                batch,
                centerX,
                centerY
        );

        drawArcadeCabinet(
                batch,
                centerX,
                centerY
        );

        /*
         * PAM rendering must not inherit whatever tint/alpha the previously drawn
         * Scene2D actor left on the shared Batch. Night Ops deliberately ends its
         * environment layer with translucent blue overlays; without resetting the
         * Batch here, zombies inherit that alpha and look like ghosts.
         */
        Color originalBatchColor = new Color(batch.getColor());
        Color actorColor = getColor();
        float actorAlpha = actorColor.a * parentAlpha * deathOpacity();
        if (snorkelSubmerged) {
            actorAlpha *= 0.84f;
        }

        /*
         * Phase 2 requires active zombie effects to be visually obvious; a
         * colour change is explicitly sufficient. Keep the tint subtle enough
         * that the original PAM artwork and armor remain readable.
         *
         * Priority follows the strongest movement-affecting state first. Butter
         * uses STUNNED, so the warm yellow tint also makes a buttered zombie
         * immediately distinguishable after the butter splat lands.
         */
        float tintR = actorColor.r;
        float tintG = actorColor.g;
        float tintB = actorColor.b;

        if (snorkelSubmerged) {
            tintR = 0.68f;
            tintG = 0.86f;
            tintB = 1.00f;
        }

        // Phase 2 beauty: make a zombie that is about to cross the finish line
        // visibly dangerous. Keep this as a presentation-only pulse and let
        // stronger status colours (freeze, butter, poison, etc.) take priority.
        boolean nearFinishLine = !zombie.isHypnotized()
                && zombie.getDirection() < 0
                && zombie.getX() > 0.0
                && zombie.getX() <= FINISH_LINE_WARNING_X;
        if (nearFinishLine) {
            float dangerPulse = MathUtils.sin(stateTime * 6.0f) * 0.5f + 0.5f;
            tintR = 1.00f;
            tintG = 0.70f - 0.16f * dangerPulse;
            tintB = 0.70f - 0.16f * dangerPulse;
        }

        if (zombie.isFrozen()) {
            tintR = 0.58f;
            tintG = 0.84f;
            tintB = 1.00f;
        } else if (zombie.isStunned()) {
            tintR = 1.00f;
            tintG = 0.88f;
            tintB = 0.46f;
        } else if (zombie.isPoisoned()) {
            tintR = 0.64f;
            tintG = 1.00f;
            tintB = 0.55f;
        } else if (zombie.isSlowed()) {
            tintR = 0.72f;
            tintG = 0.91f;
            tintB = 1.00f;
        } else if (zombie.isHypnotized()) {
            tintR = 0.82f;
            tintG = 0.67f;
            tintB = 1.00f;
        } else if (zombie.getBooleanState("GLOWING")) {
            float pulse = MathUtils.sin(stateTime * 7.0f) * 0.5f + 0.5f;
            tintR = 1f;
            tintG = 0.78f + 0.18f * pulse;
            tintB = 0.30f + 0.24f * pulse;
        }

        // The existing lateral recoil already communicates a hit. Add a brief
        // warm flash so damage is also readable when the zombie is stationary,
        // frozen, stunned, or visually busy with armor/status effects.
        float flashRemaining = hitReactionRemaining;
        if (zombie.getType() == ZombieType.PIANIST) {
            flashRemaining = Math.max(
                    0f,
                    hitReactionRemaining - (PIANO_DAMAGE_SECONDS - HIT_REACTION_SECONDS)
            );
        }
        batch.setColor(tintR, tintG, tintB, actorAlpha);

        pamPlayer.draw(
                batch,
                pamPath,
                currentClip,
                stateTime,
                centerX,
                centerY,
                shouldLoopCurrentClip(),
                ashDeath || partsVisibility.isEmpty()
                        ? null
                        : partsVisibility
        );

        if (flashRemaining > 0f) {
            float strength = Math.min(1f, flashRemaining / HIT_REACTION_SECONDS);
            int oldSrc = batch.getBlendSrcFunc();
            int oldDst = batch.getBlendDstFunc();
            batch.flush();
            try {
                batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
                batch.setColor(1f, 1f, 1f, actorAlpha * 0.52f * strength);
                pamPlayer.draw(
                        batch,
                        pamPath,
                        currentClip,
                        stateTime,
                        centerX,
                        centerY,
                        shouldLoopCurrentClip(),
                        ashDeath || partsVisibility.isEmpty()
                                ? null
                                : partsVisibility
                );
                batch.flush();
            } finally {
                batch.setBlendFunction(oldSrc, oldDst);
            }
        }

        batch.setColor(originalBatchColor);
        batch.setTransformMatrix(
                originalTransform
        );
    }

    private boolean shouldLoopCurrentClip() {
        if (zombie.isDead()) {
            return false;
        }

        return zombie.getType() != ZombieType.GARGANTUAR
                || !zombie.getBooleanState("EATING")
                || currentClip == null
                || !currentClip.toLowerCase().contains("smash");
    }

    private float deathProgress() {
        if (!deathAnimationStarted || deathAnimationDuration <= 0f) {
            return 0f;
        }
        return MathUtils.clamp(
                stateTime / deathAnimationDuration,
                0f,
                1f
        );
    }

    private float deathOpacity() {
        if (!deathAnimationStarted) {
            return 1f;
        }

        float progress = deathProgress();
        // Keep authentic die clips fully readable almost to their final frame.
        // Fallback collapses start fading a little earlier so their removal is
        // still smooth instead of popping away.
        float fadeStart = deathUsesDedicatedClip ? 0.90f : 0.62f;
        if (progress <= fadeStart) {
            return 1f;
        }
        return 1f - (progress - fadeStart) / (1f - fadeStart);
    }

    private void drawArcadeCabinet(
            Batch batch,
            float centerX,
            float centerY
    ) {
        if (zombie.getBooleanState("EXPLOSION_DEATH")
                || zombie.getType() != ZombieType.ARCADE_ZOMBIE
                || !zombie.getBooleanState("PUSHING")) {
            return;
        }

        pamPlayer.draw(
                batch,
                ARCADE_CABINET_PAM,
                "active",
                stateTime,
                centerX - ARCADE_CABINET_FRONT_OFFSET,
                centerY,
                true,
                buildArcadeCabinetVisibility()
        );
    }

    private Map<String, Boolean> buildArcadeCabinetVisibility() {
        arcadeCabinetVisibility.clear();

        int stage = arcadeCabinetDamageStage();
        for (int i = 0; i <= 5; i++) {
            arcadeCabinetVisibility.put(
                    "arcade_cabinet_active_damage" + i,
                    i == stage
            );
        }

        return arcadeCabinetVisibility;
    }

    private int arcadeCabinetDamageStage() {
        ZombieArmorPart machine =
                zombie.findArmorPart("arcadeMachine");

        if (machine == null || machine.getMaxHealth() <= 0) {
            return 5;
        }

        double damageRatio =
                1.0 - (double) machine.getHealth()
                        / machine.getMaxHealth();

        if (damageRatio < 280.0 / 1200.0) {
            return 0;
        }
        if (damageRatio < 560.0 / 1200.0) {
            return 1;
        }
        if (damageRatio < 840.0 / 1200.0) {
            return 2;
        }
        if (damageRatio < 1120.0 / 1200.0) {
            return 3;
        }
        return machine.isBroken() ? 5 : 4;
    }

    private void drawTroglobiteIce(
            Batch batch,
            float centerX,
            float centerY
    ) {
        ZombieArmorPart ice = zombie.findArmorPart("groundIce");
        if (zombie.getBooleanState("EXPLOSION_DEATH")
                || zombie.getType() != ZombieType.TROGLOBITE
                || ice == null
                || ice.isBroken()) {
            return;
        }

        pamPlayer.draw(
                batch,
                TROGLOBITE_ICE_PAM,
                "idle",
                stateTime,
                centerX - TROGLOBITE_ICE_FRONT_OFFSET,
                centerY,
                true
        );
    }

    private void drawBarrel(
            Batch batch,
            float centerX,
            float centerY
    ) {
        ZombieArmorPart barrel = zombie.findArmorPart("barrel");
        if (zombie.getBooleanState("EXPLOSION_DEATH")
                || zombie.getType() != ZombieType.BARREL_ROLLER
                || barrel == null
                || barrel.isBroken()) {
            return;
        }

        pamPlayer.draw(
                batch,
                BARREL_PAM,
                "roll",
                stateTime,
                centerX - BARREL_FRONT_OFFSET,
                centerY,
                true,
                buildBarrelVisibility(barrel)
        );
    }

    private Map<String, Boolean> buildBarrelVisibility(
            ZombieArmorPart barrel
    ) {
        barrelVisibility.clear();

        int stage = armorDamageStage(
                barrel.getHealth(),
                barrel.getMaxHealth()
        );

        barrelVisibility.put("barrel_front_normal", stage == 0);
        barrelVisibility.put("barrel_front_damage_01", stage == 1);
        barrelVisibility.put("barrel_front_damage_02", stage == 2);

        return barrelVisibility;
    }

    private void ensurePartVisibility() {
        if (visibilityBuilt) {
            return;
        }

        visibilityBuilt = true;
        partsVisibility.clear();

        if (zombie == null
                || animationInfo == null
                || pamPlayer == null) {
            return;
        }

        String[] wantedTokens =
                ZombieGraphicsRegistry.visiblePartTokens(
                        zombie.getType() == ZombieType.NORMAL
                                && zombie.getBooleanState("KING_PROMOTED")
                                ? ZombieType.KNIGHT
                                : zombie.getType()
                );

        PamPlayer.AnimationPart root =
                pamPlayer.getParts(
                        animationInfo.getPath()
                );

        if (root == null) {
            return;
        }

        if (wantedTokens.length > 0) {
            enableMatchingHierarchy(
                    root,
                    wantedTokens,
                    false
            );
        }

        applyBasicZombieDamageVisibility(root);
        applyNetworkSpecialPropVisibility(root);

    }

    /**
     * Presentation-only history used to turn the existing armor/body damage
     * stages into the PvZ-style detached-part effects required by Phase 2.
     * Gameplay health, armor absorption, and death handling remain untouched.
     */
    private void initializeDetachedPartTracking() {
        previousArmorHealth.clear();
        if (zombie == null) {
            previousBodyDamageStage = 0;
            return;
        }

        for (ZombieArmorPart part : zombie.getArmorParts()) {
            previousArmorHealth.put(
                    normalize(part.getName()),
                    part.getHealth()
            );
        }
        previousBodyDamageStage = bodyDamageStage();
    }

    private void syncDetachedDamageParts() {
        if (zombie == null || animationInfo == null || pamPlayer == null) {
            return;
        }

        for (ZombieArmorPart part : zombie.getArmorParts()) {
            String key = normalize(part.getName());
            Integer previous = previousArmorHealth.get(key);
            int current = part.getHealth();

            if (previous != null && previous > 0 && current <= 0) {
                spawnBrokenArmor(part.getName());
            }

            previousArmorHealth.put(key, current);
        }

        int currentBodyStage = bodyDamageStage();
        if (!zombie.isDead()
                && previousBodyDamageStage < 1
                && currentBodyStage >= 1) {
            spawnDetachedParticlePart(
                    "particle_arm",
                    0.72f,
                    28f,
                    28f,
                    24f,
                    250f
            );
        }
        previousBodyDamageStage = currentBodyStage;
    }

    private void spawnBrokenArmor(String armorName) {
        ZombieType type = zombie.getType();

        if (type == ZombieType.CONEHEAD) {
            spawnDetachedCurrentPart(
                    "zombie_armor_cone_damage_02",
                    0.82f, 38f, 36f, 28f, 300f
            );
            return;
        }

        if (type == ZombieType.BUCKETHEAD) {
            spawnDetachedCurrentPart(
                    "zombie_armor_bucket_damage_02",
                    0.88f, 42f, 42f, 30f, 330f
            );
            return;
        }

        if ((type == ZombieType.KNIGHT)
                || (type == ZombieType.NORMAL
                && zombie.getBooleanState("KING_PROMOTED"))) {
            // Knight armor is visually made of a crown/helmet plus shoulder armor.
            spawnDetachedCurrentPart(
                    "zombie_armor_crown_damage_02",
                    0.90f, 42f, 44f, 30f, 320f
            );
            spawnDetachedCurrentPart(
                    "zombie_shoulder_armor_damage_02",
                    0.78f, 30f, 28f, 24f, -250f
            );
            return;
        }

        if (type == ZombieType.BLOCKHEAD) {
            spawnDetachedCurrentPart(
                    "zombie_roman_helmet_damage_02",
                    0.92f, 44f, 44f, 32f, 340f
            );
            return;
        }

        if ((type == ZombieType.NEWSPAPER_ZOMBIE
                || type == ZombieType.NEWSPAPER)
                && "NEWSPAPER".equals(normalize(armorName))) {
            spawnDetachedCurrentPart(
                    "_zombie_newspaper_dmg2",
                    0.76f, 36f, 30f, 24f, 210f
            );
        }
    }

    private void spawnDetachedCurrentPart(
            String wantedPart,
            float duration,
            float horizontalTravel,
            float arcHeight,
            float fallDistance,
            float spinDegrees
    ) {
        String part = findPartName(wantedPart, false);
        if (part == null || currentClip == null) {
            return;
        }

        spawnDetachedPart(
                currentClip,
                stateTime,
                part,
                duration,
                horizontalTravel,
                arcHeight,
                fallDistance,
                spinDegrees
        );
    }

    private void spawnDetachedParticlePart(
            String wantedPrefix,
            float duration,
            float horizontalTravel,
            float arcHeight,
            float fallDistance,
            float spinDegrees
    ) {
        String particlesClip = firstExactClip("particles");
        if (particlesClip == null) {
            return;
        }

        String part = findPartName(wantedPrefix, true);
        if (part == null) {
            return;
        }

        spawnDetachedPart(
                particlesClip,
                0f,
                part,
                duration,
                horizontalTravel,
                arcHeight,
                fallDistance,
                spinDegrees
        );
    }

    private void spawnDetachedDeathHead() {
        String particlesClip = firstExactClip("particles");
        if (particlesClip == null) {
            return;
        }

        String part = findPartName("particle_head", true);
        if (part == null) {
            // Gargantuars and a few themed PAMs name the same authored part
            // Head_Particle rather than particle_head. Match both tokens so we
            // still use their real PvZ2 head art instead of a substitute.
            part = findPartNameContaining("head", "particle");
        }
        if (part == null) {
            return;
        }

        float duration = 0.92f;
        float horizontalTravel = 36f;
        float arcHeight = 44f;
        float fallDistance = 40f;
        float spinDegrees = 320f;

        if (zombie.getType() == ZombieType.GARGANTUAR) {
            duration = 1.08f;
            horizontalTravel = 48f;
            arcHeight = 54f;
            fallDistance = 48f;
            spinDegrees = 250f;
        } else if (zombie.getType() == ZombieType.IMP
                || zombie.getType() == ZombieType.DRAGON_IMP) {
            duration = 0.76f;
            horizontalTravel = 30f;
            arcHeight = 36f;
            fallDistance = 34f;
            spinDegrees = 380f;
        }

        spawnDetachedPart(
                particlesClip,
                0f,
                part,
                duration,
                horizontalTravel,
                arcHeight,
                fallDistance,
                spinDegrees
        );
    }

    private void spawnDetachedPart(
            String clip,
            float clipTime,
            String part,
            float duration,
            float horizontalTravel,
            float arcHeight,
            float fallDistance,
            float spinDegrees
    ) {
        Group parent = getParent();
        if (parent == null) {
            return;
        }

        float centerX = getX() + getWidth() * 0.5f + xOffset;
        float centerY = getY() + getHeight() * 0.5f + yOffset;

        PamDetachedZombiePartActor detached =
                new PamDetachedZombiePartActor(
                        pamPlayer,
                        animationInfo.getPath(),
                        clip,
                        clipTime,
                        part,
                        centerX,
                        centerY,
                        scale,
                        zombie.getDirection(),
                        duration,
                        horizontalTravel,
                        arcHeight,
                        fallDistance,
                        spinDegrees
                );
        parent.addActor(detached);
    }

    private String firstExactClip(String wanted) {
        if (wanted == null || animationInfo == null) {
            return null;
        }
        for (String clip : animationInfo.getClips()) {
            if (wanted.equalsIgnoreCase(clip)) {
                return clip;
            }
        }
        return null;
    }

    private String findPartName(String wanted, boolean prefix) {
        if (wanted == null || animationInfo == null || pamPlayer == null) {
            return null;
        }
        PamPlayer.AnimationPart root =
                pamPlayer.getParts(animationInfo.getPath());
        return findPartName(root, wanted, prefix);
    }

    private String findPartName(
            PamPlayer.AnimationPart part,
            String wanted,
            boolean prefix
    ) {
        if (part == null) {
            return null;
        }

        String actual = part.name == null ? "" : part.name;
        boolean matches = prefix
                ? normalize(actual).startsWith(normalize(wanted))
                : normalizeSymbol(actual).equals(normalize(wanted));
        if (matches) {
            return part.name;
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child : part.children) {
                String match = findPartName(child, wanted, prefix);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private String findPartNameContaining(String... wantedTokens) {
        if (wantedTokens == null
                || wantedTokens.length == 0
                || animationInfo == null
                || pamPlayer == null) {
            return null;
        }
        return findPartNameContaining(
                pamPlayer.getParts(animationInfo.getPath()),
                wantedTokens
        );
    }

    private String findPartNameContaining(
            PamPlayer.AnimationPart part,
            String... wantedTokens
    ) {
        if (part == null) {
            return null;
        }

        String actual = normalizeSymbol(part.name);
        boolean matches = !actual.isEmpty();
        for (String token : wantedTokens) {
            if (!actual.contains(normalize(token))) {
                matches = false;
                break;
            }
        }
        if (matches) {
            return part.name;
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child : part.children) {
                String match = findPartNameContaining(child, wantedTokens);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private int damageVisibilitySignature() {
        if (zombie == null) {
            return 0;
        }

        int signature =
                switch (zombie.getType()) {
                    case ALL_STAR -> allStarDamageStage();
                    case DODO_RIDER -> dodoDamageStage();
                    default -> bodyDamageStage();
                };

        for (ZombieArmorPart part : zombie.getArmorParts()) {
            signature = 31 * signature + part.getHealth();
        }

        signature = 31 * signature
                + (zombie.getBooleanState("IMP_THROWN") ? 1 : 0);
        signature = 31 * signature
                + (zombie.getBooleanState("TORCH_LIT") ? 1 : 0);
        signature = 31 * signature
                + (zombie.getBooleanState("DYNAMITE_LIT") ? 1 : 0);
        signature = 31 * signature
                + (zombie.getBooleanState("REVERSED") ? 1 : 0);
        signature = 31 * signature
                + (zombie.getBooleanState("NEWSPAPER_DEFEAT") ? 1 : 0);

        return signature;
    }

    private int bodyDamageStage() {
        if (zombie == null
                || zombie.getMaxHealth() <= 0
                || zombie.isDead()) {
            return 0;
        }

        int armDropHealth =
                switch (zombie.getType()) {
                    case GARGANTUAR, DODO_RIDER, PIANIST -> -1;
                    case ALL_STAR -> 525;
                    case PROSPECTOR -> 105;
                    default -> zombie.getMaxHealth() / 2;
                };

        return armDropHealth >= 0
                && zombie.getHealth() <= armDropHealth
                ? 1
                : 0;
    }

    private int dodoDamageStage() {
        if (zombie == null
                || zombie.getMaxHealth() <= 0
                || zombie.isDead()) {
            return 0;
        }

        double ratio =
                (double) zombie.getHealth()
                        / zombie.getMaxHealth();

        if (ratio > 2.0 / 3.0) {
            return 0;
        }
        if (ratio > 1.0 / 3.0) {
            return 1;
        }
        return 2;
    }

    private int armorDamageStage() {
        if (zombie == null) {
            return 3;
        }

        int health = 0;
        int maxHealth = 0;

        for (ZombieArmorPart part : zombie.getArmorParts()) {
            health += part.getHealth();
            maxHealth += part.getMaxHealth();
        }

        if (maxHealth <= 0 || health <= 0) {
            return 3;
        }

        return armorDamageStage(health, maxHealth);
    }

    private void applyBasicZombieDamageVisibility(
            PamPlayer.AnimationPart root
    ) {
        ZombieType type = zombie.getType();

        if (type == ZombieType.NORMAL
                && zombie.getBooleanState("KING_PROMOTED")) {
            applyKnightVisibility(root);
        } else if (type == ZombieType.CONEHEAD) {
            selectArmorVariant(
                    root,
                    "ZOMBIE_ARMOR_CONE_NORM",
                    "ZOMBIE_ARMOR_CONE_DAMAGE_01",
                    "ZOMBIE_ARMOR_CONE_DAMAGE_02"
            );
        } else if (type == ZombieType.BUCKETHEAD) {
            selectArmorVariant(
                    root,
                    "ZOMBIE_ARMOR_BUCKET_NORM",
                    "ZOMBIE_ARMOR_BUCKET_DAMAGE_01",
                    "ZOMBIE_ARMOR_BUCKET_DAMAGE_02"
            );
        } else if (type == ZombieType.KNIGHT) {
            applyKnightVisibility(root);
        } else if (type == ZombieType.BLOCKHEAD) {
            applyBlockheadVisibility(root);
        } else if (type == ZombieType.ALL_STAR
                && !zombie.isDead()) {
            applyAllStarDamageVisibility(root);
        } else if (type == ZombieType.NEWSPAPER_ZOMBIE
                || type == ZombieType.NEWSPAPER) {
            hideGenericHeadArmor(root);
            hideInactiveButterParts(root);
            applyNewspaperVisibility(root);
        } else if (type == ZombieType.BARREL_ROLLER) {
            hideGenericHeadArmor(root);
            hideInactiveButterParts(root);
            if (zombie.findArmorPart("barrel") != null
                    && !zombie.findArmorPart("barrel").isBroken()) {
                hideMainBarrel(root);
            }
        } else if (type == ZombieType.GARGANTUAR
                && zombie.getBooleanState("IMP_THROWN")) {
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_IMP",
                    false
            );
        }

        if (zombie.isDead()) {
            return;
        }

        if (type == ZombieType.DODO_RIDER) {
            applyDodoDamageVisibility(root, dodoDamageStage());
            return;
        }

        if (type != ZombieType.NORMAL
                && type != ZombieType.CONEHEAD
                && type != ZombieType.BUCKETHEAD
                && type != ZombieType.KNIGHT
                && type != ZombieType.BLOCKHEAD
                && type != ZombieType.GARGANTUAR
                && type != ZombieType.IMP
                && type != ZombieType.ARCADE_ZOMBIE
                && type != ZombieType.PARASOL_ZOMBIE
                && type != ZombieType.TURQUOISE_ZOMBIE
                && type != ZombieType.PROSPECTOR
                && type != ZombieType.NEWSPAPER_ZOMBIE
                && type != ZombieType.NEWSPAPER
                && type != ZombieType.BARREL_ROLLER
                && type != ZombieType.RA_ZOMBIE
                && type != ZombieType.EXPLORER
                && type != ZombieType.TOMBRAISER
                && type != ZombieType.HUNTER
                && type != ZombieType.TROGLOBITE
                && type != ZombieType.FISHERMAN
                && type != ZombieType.SNORKEL
                && type != ZombieType.OCTOPUS_ZOMBIE
                && type != ZombieType.JESTER
                && type != ZombieType.WIZARD
                && type != ZombieType.KING
                && type != ZombieType.DRAGON_IMP) {
            return;
        }

        int bodyStage = bodyDamageStage();

        applyBodyDamageVisibility(root, type, bodyStage);
    }

    /**
     * Explorer and Prospector PAMs contain their lit/unlit prop artwork in the
     * same animation. Keep those authored parts aligned with gameplay state.
     */
    private void applyNetworkSpecialPropVisibility(PamPlayer.AnimationPart root) {
        if (zombie == null || root == null || zombie.isDead()) return;
        ZombieType type = zombie.getType();

        if (type == ZombieType.EXPLORER && !zombie.getBooleanState("TORCH_LIT")) {
            setAllMatchingSubtreeVisibility(root, "TORCH_FIRE", false);
            setAllMatchingSubtreeVisibility(root, "TORCH_END_LIT", false);
        }

        if (type == ZombieType.PROSPECTOR) {
            if (zombie.getBooleanState("REVERSED")) {
                setAllMatchingSubtreeVisibility(root, "DYNAMITE", false);
                setAllMatchingSubtreeVisibility(root, "FUSE_SPARK", false);
            } else if (!zombie.getBooleanState("DYNAMITE_LIT")) {
                setAllMatchingSubtreeVisibility(root, "DYNAMITE_BURNING", false);
                setAllMatchingSubtreeVisibility(root, "FUSE_SPARK", false);
                setExactPartVisibility(root, "_DYNAMITE_EXTINGUISHED", true);
                setAllMatchingSubtreeVisibility(root, "DYNAMITE_FUSE_EXTINGUISHED", true);
            }
        }
    }

    private void hideMainBarrel(PamPlayer.AnimationPart root) {
        hideArmorFamily(root, "BARREL_FRONT");
        hideArmorFamily(root, "BARREL_SIDE");
        hideArmorFamily(root, "BARREL_SLAT");
        hideArmorFamily(root, "BARREL_EYES");
    }

    private void hideGenericHeadArmor(PamPlayer.AnimationPart root) {
        hideArmorFamily(root, "ZOMBIE_ARMOR_CONE");
        hideArmorFamily(root, "ZOMBIE_ARMOR_BUCKET");
        hideArmorFamily(root, "CONEHEAD");
    }

    private void hideInactiveButterParts(PamPlayer.AnimationPart root) {
        if (zombie.isStunned()) {
            return;
        }
        hideArmorFamily(root, "BUTTER");
        hideArmorFamily(root, "KERNEL");
        hideArmorFamily(root, "KERNAL");
        hideArmorFamily(root, "CORN");
    }

    private void applyBodyDamageVisibility(
            PamPlayer.AnimationPart root,
            ZombieType type,
            int bodyStage
    ) {
        if (bodyStage < 1 || type == ZombieType.GARGANTUAR) {
            return;
        }

        if (type == ZombieType.NORMAL
                && zombie.getBooleanState("KING_PROMOTED")) {
            showDamagedOuterArm(
                    root,
                    "ZOMBIE_ARM_OUTER_UPPER",
                    "ZOMBIE_ARM_OUTER_UPPER_BONE",
                    "ZOMBIE_ARM_OUTER_LOWER",
                    "ZOMBIE_HAND_OUTER"
            );
            return;
        }

        switch (type) {
            case NORMAL, CONEHEAD, BUCKETHEAD ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_EGYPT_ARM_OUTER_UPPER",
                            "ZOMBIE_EGYPT_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_EGYPT_ARM_OUTER_LOWER",
                            "ZOMBIE_EGYPT_HAND_OUTER"
                    );
            case KNIGHT, BLOCKHEAD, ALL_STAR ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_ARM_OUTER_UPPER",
                            "ZOMBIE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_ARM_OUTER_LOWER",
                            "ZOMBIE_HAND_OUTER"
                    );
            case IMP ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_IMP_ARM_OUTER_UPPER_01",
                            "ZOMBIE_IMP_ARM_OUTER_UPPER_02",
                            "ZOMBIE_IMP_ARM_OUTER_LOWER",
                            "ZOMBIE_IMP_HAND_OUTER"
                    );
            case ARCADE_ZOMBIE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_UPPER",
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_LOWER",
                            "ZOMBIE_TROGLOBITE_HAND_OUTER"
                    );
            case PARASOL_ZOMBIE ->
                    showDamagedParasolArm(root);
            case TURQUOISE_ZOMBIE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_UPPER_01",
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_UPPER_02",
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_LOWER",
                            "ZOMBIE_EGYPT_RA_HAND_OUTER"
                    );
            case PROSPECTOR ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_PROS_ARM_OUTER_UPPER_01",
                            "ZOMBIE_PROS_ARM_OUTER_UPPER_02",
                            "ZOMBIE_PROS_ARM_OUTER_LOWER",
                            "ZOMBIE_PROS_HAND_OUTER"
                    );
            case NEWSPAPER_ZOMBIE, BARREL_ROLLER,
                 RA_ZOMBIE, EXPLORER, TOMBRAISER ->
                    applySecondGroupDamage(root, type);
            case HUNTER, TROGLOBITE, SNORKEL ->
                    applyFrostbiteDamage(root, type);
            case FISHERMAN, OCTOPUS_ZOMBIE ->
                    applyBeachDamage(root, type);
            case JESTER, WIZARD, KING, DRAGON_IMP ->
                    applyDarkAgesDamage(root, type);
            default -> { }
        }
    }

    private void applySecondGroupDamage(
            PamPlayer.AnimationPart root,
            ZombieType type
    ) {
        switch (type) {
            case NEWSPAPER_ZOMBIE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_ARM_OUTER_UPPER",
                            "ZOMBIE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_ARM_OUTER_LOWER",
                            "ZOMBIE_HAND_OUTER"
                    );
            case BARREL_ROLLER ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_BARREL_ARM_OUTER_UPPER_01",
                            "ZOMBIE_BARREL_ARM_OUTER_UPPER_02",
                            "ZOMBIE_BARREL_ARM_OUTER_LOWER",
                            "ZOMBIE_BARREL_HAND_OUTER"
                    );
            case RA_ZOMBIE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_UPPER_01",
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_UPPER_02",
                            "ZOMBIE_EGYPT_RA_ARM_OUTER_LOWER",
                            "ZOMBIE_EGYPT_RA_HAND_OUTER"
                    );
            case EXPLORER ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_EXPL_ARM_OUTER_UPPER_01",
                            "ZOMBIE_EXPL_ARM_OUTER_UPPER_02",
                            "ZOMBIE_EXPL_ARM_OUTER_LOWER",
                            "ZOMBIE_EXPL_HAND_OUTER"
                    );
            case TOMBRAISER ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_EGYPT_TR_ARM_OUTER_UPPER_01",
                            "ZOMBIE_EGYPT_TR_ARM_OUTER_UPPER_02",
                            "ZOMBIE_EGYPT_TR_ARM_OUTER_LOWER",
                            "ZOMBIE_EGYPT_TR_HAND_OUTER"
                    );
            default -> { }
        }
    }

    private void applyFrostbiteDamage(
            PamPlayer.AnimationPart root,
            ZombieType type
    ) {
        switch (type) {
            case HUNTER ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_ARM_OUTER_UPPER",
                            "ZOMBIE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_ARM_OUTER_LOWER",
                            "ZOMBIE_HAND_OUTER"
                    );
            case TROGLOBITE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_UPPER",
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_TROGLOBITE_ARM_OUTER_LOWER",
                            "ZOMBIE_TROGLOBITE_HAND_OUTER"
                    );
            case SNORKEL ->
                    showSnorkelDamagedArm(root);
            default -> { }
        }
    }

    private void applyBeachDamage(
            PamPlayer.AnimationPart root,
            ZombieType type
    ) {
        switch (type) {
            case FISHERMAN ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_ARM_OUTER_UPPER",
                            "ZOMBIE_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_ARM_OUTER_LOWER",
                            "ZOMBIE_HAND_OUTER"
                    );
            case OCTOPUS_ZOMBIE ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_OCTO_ARM_OUTER_UPPER",
                            "ZOMBIE_OCTO_ARM_OUTER_UPPER_BONE",
                            "ZOMBIE_OCTO_ARM_OUTER_LOWER",
                            "ZOMBIE_OCTO_HAND_OUTER"
                    );
            default -> { }
        }
    }

    private void applyDarkAgesDamage(
            PamPlayer.AnimationPart root,
            ZombieType type
    ) {
        switch (type) {
            case JESTER ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_PROS_ARM_OUTER_UPPER_01",
                            "ZOMBIE_PROS_ARM_OUTER_UPPER_02",
                            "ZOMBIE_PROS_ARM_OUTER_LOWER",
                            "ZOMBIE_PROS_HAND_OUTER"
                    );
            case WIZARD ->
                    hideDroppedOuterArm(
                            root,
                            "ZOMBIE_EGYPTFLAG_ARM_OUTER_UPPER",
                            "ZOMBIE_EGYPTFLAG_ARM_OUTER_LOWER",
                            "ZOMBIE_EGYPTFLAG_HAND_OUTER"
                    );
            case KING ->
                    hideDroppedOuterArm(
                            root,
                            "KING_ARM_FRONT_UPPER",
                            "KING_ARM_FRONT_LOWER",
                            "KING_HAND_FRONT"
                    );
            case DRAGON_IMP ->
                    showDamagedOuterArm(
                            root,
                            "ZOMBIE_IMP_ARM_OUTER_UPPER_01",
                            "ZOMBIE_IMP_ARM_OUTER_UPPER_02",
                            "ZOMBIE_IMP_ARM_OUTER_LOWER",
                            "ZOMBIE_IMP_HAND_OUTER"
                    );
            default -> { }
        }
    }

    private void showSnorkelDamagedArm(
            PamPlayer.AnimationPart root
    ) {
        setAllMatchingSubtreeVisibility(
                root,
                "ZOMBIE_SNORKELER_ARM_OUTER_LOWER",
                false
        );
        setAllMatchingSubtreeVisibility(
                root,
                "ZOMBIE_SNORKELER_HAND_OUTER",
                false
        );
        setExactPartVisibility(
                root,
                "ZOMBIE_SNORKELER_ARM_OUTER_UPPER_03",
                true
        );
    }

    private void hideDroppedOuterArm(
            PamPlayer.AnimationPart root,
            String upperArmFamily,
            String lowerArmFamily,
            String handFamily
    ) {
        setAllMatchingSubtreeVisibility(root, upperArmFamily, false);
        setAllMatchingSubtreeVisibility(root, lowerArmFamily, false);
        setAllMatchingSubtreeVisibility(root, handFamily, false);
    }

    private void showDamagedParasolArm(
            PamPlayer.AnimationPart root
    ) {
        setExactPartVisibility(
                root,
                "ZOMBIE_ARM_OUTER_UPPER",
                false
        );
        setExactPartVisibility(
                root,
                "ZOMBIE_ARM_OUTER_UPPER_BONE",
                true
        );
        setAllMatchingSubtreeVisibility(
                root,
                "ZOMBIE_ARM_OUTER_LOWER",
                false
        );
        // PvZ2 deliberately leaves her glove holding the parasol in place.
    }

    private void showDamagedOuterArm(
            PamPlayer.AnimationPart root,
            String intactUpperArm,
            String damagedUpperArm,
            String lowerArmFamily,
            String handFamily
    ) {
        setExactPartVisibility(root, intactUpperArm, false);
        setExactPartVisibility(root, damagedUpperArm, true);
        setAllMatchingSubtreeVisibility(root, lowerArmFamily, false);
        setAllMatchingSubtreeVisibility(root, handFamily, false);
    }

    private int allStarDamageStage() {
        if (zombie == null || zombie.getMaxHealth() <= 0) {
            return 0;
        }

        double ratio =
                (double) zombie.getHealth()
                        / zombie.getMaxHealth();

        if (ratio > 0.75) {
            return 0;
        }
        if (ratio > 0.50) {
            return 1;
        }
        if (ratio > 0.25) {
            return 2;
        }
        return 3;
    }

    private void applyAllStarDamageVisibility(
            PamPlayer.AnimationPart root
    ) {
        int stage = allStarDamageStage();

        setMatchingSubtreeVisibility(
                root,
                "ALLSTAR_HEAD_HELMET_PARTICLE",
                stage < 1
        );

        if (stage >= 2) {
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_ARM_OUTER_UPPER",
                    false
            );
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_ARM_OUTER_LOWER",
                    false
            );
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_HAND_OUTER_01",
                    false
            );
        }

        if (stage >= 3) {
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_SKULL",
                    false
            );
            setAllMatchingSubtreeVisibility(
                    root,
                    "ZOMBIE_JAW",
                    false
            );
        }
    }

    private void applyNewspaperVisibility(
            PamPlayer.AnimationPart root
    ) {
        int stage = armorDamageStage("newspaper");

        setExactPartVisibility(root, "_ZOMBIE_NEWSPAPER", false);
        setExactPartVisibility(root, "_ZOMBIE_NEWSPAPER_DMG1", false);
        setExactPartVisibility(root, "_ZOMBIE_NEWSPAPER_DMG2", false);

        String selected = zombie.getBooleanState("NEWSPAPER_DEFEAT")
                ? "_ZOMBIE_NEWSPAPER_DMG2"
                : switch (stage) {
                    case 0 -> "_ZOMBIE_NEWSPAPER";
                    case 1 -> "_ZOMBIE_NEWSPAPER_DMG1";
                    case 2 -> "_ZOMBIE_NEWSPAPER_DMG2";
                    default -> null;
                };

        if (selected != null) {
            setExactPartVisibility(root, selected, true);
        }
    }

    private void applyDodoDamageVisibility(
            PamPlayer.AnimationPart root,
            int stage
    ) {
        selectDodoDamagePart(
                root,
                "DODO_BODY_BACK",
                "DAMAGE1_DODO_BODY_BACK",
                null,
                stage
        );
        selectDodoDamagePart(
                root,
                "DODO_BODY_FRONT",
                "DAMAGE1_DODO_BODY_FRONT",
                "DAMAGE2_DODO_BODY_FRONT",
                stage
        );
        selectDodoDamagePart(
                root,
                "DODO_NECK",
                "DAMAGE1_DODO_NECK",
                "DAMAGE2_DODO_NECK",
                stage
        );
        selectDodoDamagePart(
                root,
                "DODO_TAIL",
                "DAMAGE1_DODO_TAIL",
                "DAMAGE2_DODO_TAIL",
                stage
        );
        selectDodoDamagePart(
                root,
                "DODO_THIGH_FRONT",
                "DAMAGE1_DODO_THIGH_FRONT",
                "DAMAGE2_DODO_THIGH_FRONT",
                stage
        );
        selectDodoDamagePart(
                root,
                "DODO_WING_FRONT",
                "DAMAGE1_DODO_WING_FRONT",
                "DAMAGE2_DODO_WING_FRONT",
                stage
        );
    }

    private void selectDodoDamagePart(
            PamPlayer.AnimationPart root,
            String normalPart,
            String damageOnePart,
            String damageTwoPart,
            int stage
    ) {
        setExactPartVisibility(root, normalPart, false);
        setExactPartVisibility(root, damageOnePart, false);
        if (damageTwoPart != null) {
            setExactPartVisibility(root, damageTwoPart, false);
        }

        String selected =
                switch (stage) {
                    case 0 -> normalPart;
                    case 1 -> damageOnePart;
                    default -> damageTwoPart == null
                            ? damageOnePart
                            : damageTwoPart;
                };

        setExactPartVisibility(root, selected, true);
    }

    private void applyKnightVisibility(
            PamPlayer.AnimationPart root
    ) {
        hideArmorFamily(root, "ZOMBIE_ARMOR_CONE");
        hideArmorFamily(root, "ZOMBIE_ARMOR_BUCKET");

        selectArmorVariant(
                root,
                "ZOMBIE_ARMOR_CROWN_NORM",
                "ZOMBIE_ARMOR_CROWN_DAMAGE_01",
                "ZOMBIE_ARMOR_CROWN_DAMAGE_02",
                armorDamageStage("helmet")
        );

        selectArmorVariant(
                root,
                "ZOMBIE_SHOULDER_ARMOR_NORM",
                "ZOMBIE_SHOULDER_ARMOR_DAMAGE_01",
                "ZOMBIE_SHOULDER_ARMOR_DAMAGE_02",
                armorDamageStage("helmet")
        );

        setMatchingSubtreeVisibility(
                root,
                "KNIGHT_FEATHER",
                zombie.findArmorPart("helmet") != null
                        && !zombie.findArmorPart("helmet").isBroken()
        );
    }

    private void applyBlockheadVisibility(
            PamPlayer.AnimationPart root
    ) {
        setAllMatchingSubtreeVisibility(root, "FLAG", false);
        hideArmorFamily(root, "ZOMBIE_ARMOR_CONE");
        hideArmorFamily(root, "ZOMBIE_ARMOR_BUCKET");
        hideArmorFamily(root, "ZOMBIE_ARMOR_BRICK");

        selectArmorVariant(
                root,
                "ZOMBIE_ROMAN_HELMET_NORM",
                "ZOMBIE_ROMAN_HELMET_DAMAGE_01",
                "ZOMBIE_ROMAN_HELMET_DAMAGE_02",
                armorDamageStage("block")
        );
    }

    private void hideArmorFamily(
            PamPlayer.AnimationPart root,
            String familyToken
    ) {
        setAllMatchingSubtreeVisibility(
                root,
                familyToken,
                false
        );
    }

    private int armorDamageStage(String armorName) {
        ZombieArmorPart part = zombie.findArmorPart(armorName);

        if (part == null || part.isBroken()) {
            return 3;
        }

        return armorDamageStage(
                part.getHealth(),
                part.getMaxHealth()
        );
    }

    private int armorDamageStage(
            int health,
            int maxHealth
    ) {
        if (health <= 0 || maxHealth <= 0) {
            return 3;
        }

        int damage = maxHealth - health;

        if (maxHealth == 370) {
            if (damage < 130) {
                return 0;
            }
            return damage < 260 ? 1 : 2;
        }

        if (maxHealth == 1100) {
            if (damage < 350) {
                return 0;
            }
            return damage < 700 ? 1 : 2;
        }

        if (maxHealth == 1600) {
            if (damage < 534) {
                return 0;
            }
            return damage < 1067 ? 1 : 2;
        }

        double ratio = (double) health / maxHealth;
        if (ratio > 2.0 / 3.0) {
            return 0;
        }
        if (ratio > 1.0 / 3.0) {
            return 1;
        }
        return 2;
    }

    private void setAllMatchingSubtreeVisibility(
            PamPlayer.AnimationPart part,
            String wantedToken,
            boolean visible
    ) {
        if (part == null) {
            return;
        }

        if (normalize(part.name).contains(
                normalize(wantedToken)
        )) {
            setSubtreeVisibility(part, visible);
            return;
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child
                    : part.children) {
                setAllMatchingSubtreeVisibility(
                        child,
                        wantedToken,
                        visible
                );
            }
        }
    }

    private boolean setExactPartVisibility(
            PamPlayer.AnimationPart part,
            String wantedName,
            boolean visible
    ) {
        if (part == null) {
            return false;
        }

        if (normalizeSymbol(part.name).equals(
                normalize(wantedName)
        )) {
            setSubtreeVisibility(part, visible);
            return true;
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child
                    : part.children) {
                if (setExactPartVisibility(
                        child,
                        wantedName,
                        visible
                )) {
                    if (visible
                            && part.name != null
                            && !part.name.isBlank()) {
                        partsVisibility.put(part.name, true);
                    }
                    return true;
                }
            }
        }

        return false;
    }

    private void selectArmorVariant(
            PamPlayer.AnimationPart root,
            String normalToken,
            String damageOneToken,
            String damageTwoToken
    ) {
        selectArmorVariant(
                root,
                normalToken,
                damageOneToken,
                damageTwoToken,
                armorDamageStage()
        );
    }

    private void selectArmorVariant(
            PamPlayer.AnimationPart root,
            String normalToken,
            String damageOneToken,
            String damageTwoToken,
            int damageStage
    ) {
        setMatchingSubtreeVisibility(root, normalToken, false);
        setMatchingSubtreeVisibility(root, damageOneToken, false);
        setMatchingSubtreeVisibility(root, damageTwoToken, false);

        String selectedToken =
                switch (damageStage) {
                    case 0 -> normalToken;
                    case 1 -> damageOneToken;
                    case 2 -> damageTwoToken;
                    default -> null;
                };

        if (selectedToken != null) {
            setMatchingSubtreeVisibility(
                    root,
                    selectedToken,
                    true
            );
        }
    }

    private boolean setMatchingSubtreeVisibility(
            PamPlayer.AnimationPart part,
            String wantedToken,
            boolean visible
    ) {
        if (part == null) {
            return false;
        }

        if (normalize(part.name).contains(
                normalize(wantedToken)
        )) {
            setSubtreeVisibility(part, visible);
            return true;
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child
                    : part.children) {
                if (setMatchingSubtreeVisibility(
                        child,
                        wantedToken,
                        visible
                )) {
                    return true;
                }
            }
        }

        return false;
    }

    private void setSubtreeVisibility(
            PamPlayer.AnimationPart part,
            boolean visible
    ) {
        if (part == null) {
            return;
        }

        if (part.name != null
                && !part.name.isBlank()) {
            partsVisibility.put(part.name, visible);
        }

        if (part.children != null) {
            for (PamPlayer.AnimationPart child
                    : part.children) {
                setSubtreeVisibility(child, visible);
            }
        }
    }

    /**
     * Enables a matching part, every descendant below it, and every ancestor
     * required to reach it. This is important for nested armor/newspaper/barrel
     * PAM hierarchies.
     */
    private boolean enableMatchingHierarchy(
            PamPlayer.AnimationPart part,
            String[] wantedTokens,
            boolean insideMatchedSubtree
    ) {
        if (part == null) {
            return false;
        }

        boolean thisMatches =
                matchesAny(
                        part.name,
                        wantedTokens
                );

        boolean enableWholeSubtree =
                insideMatchedSubtree || thisMatches;

        boolean descendantMatched = false;

        if (part.children != null) {
            for (PamPlayer.AnimationPart child
                    : part.children) {

                descendantMatched |=
                        enableMatchingHierarchy(
                                child,
                                wantedTokens,
                                enableWholeSubtree
                        );
            }
        }

        if ((enableWholeSubtree || descendantMatched)
                && part.name != null
                && !part.name.isBlank()) {

            partsVisibility.put(
                    part.name,
                    true
            );
        }

        return thisMatches || descendantMatched;
    }

    private boolean matchesAny(
            String rawName,
            String[] wantedTokens
    ) {
        String normalizedName =
                normalize(rawName);

        for (String token : wantedTokens) {
            if (normalizedName.contains(
                    normalize(token)
            )) {
                return true;
            }
        }

        return false;
    }

    private String chooseClip() {
        if (zombie == null || animationInfo == null) {
            return null;
        }

        if (deathAnimationStarted && zombie.getBooleanState("EXPLOSION_DEATH")) {
            return ZOMBIE_ASH_CLIP;
        }

        if (!zombie.isDead()
                && zombie.getType() == ZombieType.PIANIST
                && hitReactionRemaining > 0f) {
            return firstAvailable("damage");
        }

        if (!zombie.isDead()
                && zombie.getType() == ZombieType.RA_ZOMBIE
                && (raStealAnimationRemaining > 0f
                || zombie.getBooleanState("STEALING_SUN")
                || zombie.getBooleanState("STEALING"))) {
            return firstAvailable(
                    "power", "power_up", "power_down", "idle"
            );
        }

        ZombieVisualState state =
                ZombieVisualStateResolver.resolve(zombie);

        String[] candidates =
                ZombieGraphicsRegistry.clipCandidates(
                        zombie,
                        state
                );

        return firstAvailable(candidates);
    }

    private String firstAvailable(
            String... wanted
    ) {
        for (String candidate : wanted) {
            for (String clip : animationInfo.getClips()) {
                if (candidate.equalsIgnoreCase(clip)) {
                    return clip;
                }
            }
        }

        return animationInfo.getClips().isEmpty()
                ? null
                : animationInfo.getClips().get(0);
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }

        return value
                .toUpperCase()
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "");
    }

    private static String normalizeSymbol(String value) {
        if (value == null) {
            return "";
        }

        int imageSeparator = value.indexOf('|');
        String symbol = imageSeparator < 0
                ? value
                : value.substring(0, imageSeparator);

        return normalize(symbol);
    }

    public void setAnimation(
            String pamPath,
            String clip
    ) {
        previewMode = true;
        previewPamPath = pamPath;
        previewClip = clip;
        currentClip = clip;
        stateTime = 0f;
    }

    public void setClip(String clip) {
        previewMode = true;
        previewClip = clip;
        currentClip = clip;
        stateTime = 0f;
    }

    public void restart() {
        stateTime = 0f;
    }

    public void setPlaying(boolean playing) {
        this.playing = playing;
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setScale(float scale) {
        this.scale = scale;
    }

    public float getScale() {
        return scale;
    }

    public void setOffsets(
            float xOffset,
            float yOffset
    ) {
        this.xOffset = xOffset;
        this.yOffset = yOffset;
    }

    public ZombieRenderable getZombie() {   // was: Zombie getZombie()
        return zombie;
    }

    public long getZombieId() {
        return zombie == null
                ? -1L
                : zombie.getId();
    }

    public String getPamPath() {
        if (previewMode) {
            return previewPamPath;
        }

        return animationInfo == null
                ? null
                : animationInfo.getPath();
    }

    public String getClip() {
        return currentClip;
    }

    public float getStateTime() {
        return stateTime;
    }

    public boolean isZombieDead() {
        return zombie != null && zombie.isDead();
    }

    public void beginDeathAnimation() {
        if (deathAnimationStarted || !isZombieDead()) {
            return;
        }

        deathAnimationStarted = true;
        hitReactionRemaining = 0f;
        visibilityBuilt = false;

        if (zombie.getBooleanState("CITRON_PLANT_FOOD_FLUNG")) {
            // Keep the current live pose and throw the actor off the board
            // instead of switching to an ordinary death animation.
            stateTime = 0f;
            deathUsesDedicatedClip = false;
            deathAnimationDuration = CITRON_FLING_SECONDS;
            return;
        }

        boolean ashDeath = zombie.getBooleanState("EXPLOSION_DEATH");
        currentClip = ashDeath ? ZOMBIE_ASH_CLIP : chooseClip();
        stateTime = 0f;

        deathUsesDedicatedClip = ashDeath || isDedicatedDeathClip(currentClip);
        float authoredDuration =
                currentClip == null
                        ? 0f
                        : pamPlayer.clipDurationSeconds(
                                ashDeath ? ZOMBIE_ASH_PAM : animationInfo.getPath(),
                                currentClip
                        );
        deathAnimationDuration =
                deathUsesDedicatedClip && authoredDuration > 0.05f
                        ? authoredDuration
                        : FALLBACK_DEATH_SECONDS;

        // The PAMs expose their detached head in the one-frame "particles"
        // clip. Launch that authored part once, alongside (not instead of) the
        // zombie's real die animation.
        if (!ashDeath) {
            spawnDetachedDeathHead();
        }
    }

    private boolean isDedicatedDeathClip(String clip) {
        String normalized = normalize(clip);
        return normalized.startsWith("DIE")
                || normalized.contains("DEATH");
    }

    public boolean isDeathAnimationComplete() {
        return deathAnimationStarted
                && (currentClip == null
                || stateTime >= deathAnimationDuration);
    }

    public boolean isPreviewMode() {
        return previewMode;
    }
}
