package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import pvz.libpvz.pam.PamPlayer;

/** Scene2D wrapper for supplied non-plant PAM assets such as mowers and graves. */
public final class PamEnvironmentActor extends Actor {
    private static final float HIT_FLASH_SECONDS = 0.18f;
    private static final float DAMAGE_REACTION_SECONDS = 0.18f;
    private static final float DAMAGE_REACTION_COOLDOWN_SECONDS = 0.30f;
    private static final float PLANT_FOOD_PULSE_SECONDS = 0.55f;
    private static final float FALLBACK_FRAME_SECONDS = 0.22f;
    private static final float FALLBACK_ACTION_FRAME_SECONDS = 0.12f;
    private final PamPlayer player;
    private final String pamPath;
    private String clip;
    private final float scale;
    private final float xOffset;
    private final float yOffset;
    private float stateTime;
    private boolean failed;
    private java.util.List<String> idleClips = java.util.List.of();
    private float idleCycleSeconds = 2.2f;
    private int idleIndex;
    private float idleTimer;
    private boolean idleMode;
    private float timeScale = 1f;
    private float hitFlashRemaining;
    private float damageReactionRemaining;
    private float damageReactionCooldown;
    private int damageSequence;
    private boolean damageSequenceInitialized;
    private float plantFoodPulseRemaining;
    private int plantFoodSequence;
    private boolean plantFoodSequenceInitialized;
    private boolean mirroredX;
    private Texture fallbackTexture;
    private TextureRegion[] fallbackFrames;
    private TextureRegion[] fallbackActionFrames;

    public PamEnvironmentActor(
            PamPlayer player,
            String pamPath,
            String clip,
            float scale,
            float xOffset,
            float yOffset
    ) {
        this.player = player;
        this.pamPath = pamPath;
        this.clip = clip;
        this.scale = scale;
        this.xOffset = xOffset;
        this.yOffset = yOffset;
    }

    public void setIdleClips(java.util.List<String> clips) {
        this.idleClips = clips == null || clips.isEmpty() ? java.util.List.of("idle") : clips;
    }

    public void setTimeScale(float timeScale) {
        this.timeScale = timeScale <= 0f ? 1f : timeScale;
    }

    /**
     * Optional static artwork used when a project plant has no PAM in the
     * supplied PvZ2 pack, or when an optional PAM/clip fails at runtime.
     * Keeping the fallback on the same actor preserves drag positioning,
     * damage wobble and the generic Plant Food pulse.
     */
    public void setFallbackTexture(Texture fallbackTexture) {
        this.fallbackTexture = fallbackTexture;
    }

    /** Adds a compact horizontal sprite sheet to otherwise static fallback art. */
    public void setFallbackAnimation(Texture spriteSheet, int frameCount) {
        fallbackFrames = splitFrames(spriteSheet, frameCount);
    }

    /** Adds shooting or activation frames selected by the actor's active clip. */
    public void setFallbackActionAnimation(Texture spriteSheet, int frameCount) {
        fallbackActionFrames = splitFrames(spriteSheet, frameCount);
    }

    private TextureRegion[] splitFrames(Texture spriteSheet, int frameCount) {
        if (spriteSheet == null || frameCount < 2 || spriteSheet.getWidth() < frameCount) {
            return null;
        }
        int frameWidth = spriteSheet.getWidth() / frameCount;
        TextureRegion[] frames = new TextureRegion[frameCount];
        for (int frame = 0; frame < frameCount; frame++) {
            frames[frame] = new TextureRegion(
                    spriteSheet, frame * frameWidth, 0, frameWidth, spriteSheet.getHeight());
        }
        return frames;
    }

    /**
     * Starts cycling through {@link #setIdleClips}. If no idle clips were ever
     * set (a caller forgot to call {@link #setIdleClips} first — this has
     * happened before, see {@code ScoredGameBoardScreen.syncZombies}), this
     * falls back to whatever {@link #clip} is already showing instead of
     * throwing: an actor that just keeps its current pose is a much smaller
     * problem than a crashed render thread.
     */
    public void resumeIdleCycle() {
        if (!idleMode) {
            idleMode = true;
            idleIndex = 0;
            idleTimer = 0f;
            if (!idleClips.isEmpty()) {
                this.clip = idleClips.get(0);
                this.stateTime = 0f;
                this.failed = false;
            }
        }
        this.timeScale = 1f; // idle always plays at normal speed
    }

    public void setClip(String clip) {
        if (clip != null && !clip.equals(this.clip)) {
            this.clip = clip;
            this.stateTime = 0f;
            this.failed = false;
            this.idleMode = false;
        }
    }

    /**
     * Starts a clip at an authoritative timeline offset. Used by network Plant
     * Food so the opponent does not restart the animation late merely because
     * the activation was first observed one snapshot after the server tick.
     */
    public void restartClipAt(String clip, float secondsIntoClip) {
        if (clip == null) return;
        this.clip = clip;
        this.stateTime = Math.max(0f, secondsIntoClip);
        this.failed = false;
        this.idleMode = false;
    }

    /** Restarts a one-shot clip even when it is already the active clip. */
    public void restartClip(String clip) {
        if (clip == null) {
            return;
        }
        this.clip = clip;
        this.stateTime = 0f;
        this.failed = false;
        this.idleMode = false;
    }

    public String getClip() {
        return clip;
    }

    /** Mirrors only this PAM actor around its center without moving its bounds. */
    public void setMirroredX(boolean mirroredX) {
        this.mirroredX = mirroredX;
    }


    /**
     * Starts a fresh plant-style reaction exactly once for every model damage event.
     * Environment actors that only need a flash can keep using triggerHitFlash().
     */
    public void setDamageSequence(int sequence) {
        if (!damageSequenceInitialized) {
            damageSequenceInitialized = true;
            damageSequence = sequence;
            return;
        }
        if (sequence != damageSequence) {
            damageSequence = sequence;
            // Chewing damage can arrive every 0.1 s. Throttle only the visual
            // restart so the reaction reads as deliberate bites instead of
            // becoming a permanent glow while gameplay damage remains unchanged.
            if (damageReactionCooldown <= 0f) {
                damageReactionRemaining = DAMAGE_REACTION_SECONDS;
                hitFlashRemaining = HIT_FLASH_SECONDS;
                damageReactionCooldown = DAMAGE_REACTION_COOLDOWN_SECONDS;
            }
        }
    }

    /**
     * Synchronizes a model-owned Plant Food activation.  The return value is
     * true exactly once for a newly observed activation so callers can restart
     * the first PAM clip.  The subtle scale/lift pulse is also the fallback
     * plant animation for the few supplied PAMs without a dedicated food clip.
     */
    public boolean setPlantFoodSequence(int sequence) {
        if (!plantFoodSequenceInitialized) {
            plantFoodSequenceInitialized = true;
            plantFoodSequence = sequence;
            return false;
        }
        if (sequence == plantFoodSequence) {
            return false;
        }
        plantFoodSequence = sequence;
        plantFoodPulseRemaining = PLANT_FOOD_PULSE_SECONDS;
        return true;
    }

    /** Brief presentation-only damage cue. Does not alter the active PAM clip. */
    public void triggerHitFlash() {
        hitFlashRemaining = HIT_FLASH_SECONDS;
    }

    /** Keeps the cue alive while the model reports a very recent damage event. */
    public void setHitFlash(boolean active) {
        if (active) {
            hitFlashRemaining = HIT_FLASH_SECONDS;
        }
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        stateTime += delta * timeScale;
        hitFlashRemaining = Math.max(0f, hitFlashRemaining - delta);
        damageReactionRemaining = Math.max(0f, damageReactionRemaining - delta);
        damageReactionCooldown = Math.max(0f, damageReactionCooldown - delta);
        plantFoodPulseRemaining = Math.max(0f, plantFoodPulseRemaining - delta);
        if (idleMode && !idleClips.isEmpty()) {
            idleTimer += delta;
            if (idleTimer >= idleCycleSeconds) {
                idleTimer -= idleCycleSeconds;
                idleIndex = (idleIndex + 1) % idleClips.size();
                this.clip = idleClips.get(idleIndex);
                this.stateTime = 0f;
                this.failed = false;
            }
        }
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        super.draw(batch, parentAlpha);
        if (failed || player == null || pamPath == null || clip == null) {
            drawFallback(batch, parentAlpha);
            return;
        }
        float centerX = getX() + getWidth() * 0.5f + xOffset;
        float centerY = getY() + getHeight() * 0.5f + yOffset;
        float drawScaleX = mirroredX ? -scale : scale;
        float drawScaleY = scale;
        if (damageReactionRemaining > 0f) {
            float progress = 1f - damageReactionRemaining / DAMAGE_REACTION_SECONDS;
            float pulse = (float) Math.sin(progress * Math.PI);
            // A quick PVZ-like wobble/squash makes the bite reaction readable even
            // when the plant artwork is already bright or the battlefield is busy.
            centerX += (float) Math.sin(progress * Math.PI * 2.0) * 2.7f;
            centerY -= pulse * 0.7f;
            drawScaleX *= 1f + pulse * 0.022f;
            drawScaleY *= 1f - pulse * 0.015f;
        }
        if (plantFoodPulseRemaining > 0f) {
            float progress = 1f - plantFoodPulseRemaining / PLANT_FOOD_PULSE_SECONDS;
            float pulse = (float) Math.sin(progress * Math.PI);
            // Keep this gentler than damage feedback: Plant Food should read as a
            // deliberate power-up, not as another hit/recoil reaction.
            centerY += pulse * 1.1f;
            drawScaleX *= 1f + pulse * 0.030f;
            drawScaleY *= 1f + pulse * 0.030f;
        }

        /*
         * Scene2D shares one Batch across every actor. Tinted translucent overlays
         * (Dark Ages atmosphere, Night Ops, mower glows, etc.) can leave that Batch
         * with a low alpha. PAM drawing does not reset it by itself, so mowers and
         * other PAM environment actors can accidentally render ghost-like.
         */
        Color originalBatchColor = new Color(batch.getColor());
        Color actorColor = getColor();
        float actorAlpha = actorColor.a * parentAlpha;
        batch.setColor(actorColor.r, actorColor.g, actorColor.b, actorAlpha);
        boolean fallbackAfterFailure = false;
        try {
            player.draw(batch, pamPath, clip, stateTime,
                    centerX, centerY, drawScaleX, drawScaleY, true);

            // Multiplying a normally white Batch tint cannot make a texture
            // brighter. Draw a low-alpha additive copy instead: this produces
            // an actual visible PVZ-style hit flash without a custom shader.
            if (hitFlashRemaining > 0f) {
                float strength = Math.min(1f, hitFlashRemaining / HIT_FLASH_SECONDS);
                int oldSrc = batch.getBlendSrcFunc();
                int oldDst = batch.getBlendDstFunc();
                batch.flush();
                try {
                    batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
                    float flashAlpha = damageReactionRemaining > 0f ? 0.27f : 0.42f;
                    batch.setColor(1f, 1f, 1f, actorAlpha * flashAlpha * strength);
                    player.draw(batch, pamPath, clip, stateTime,
                            centerX, centerY, drawScaleX, drawScaleY, true);
                    batch.flush();
                } finally {
                    batch.setBlendFunction(oldSrc, oldDst);
                }
            }
        } catch (RuntimeException exception) {
            // A missing optional asset should never take down the gameplay screen.
            failed = true;
            fallbackAfterFailure = true;
            Gdx.app.error("PamEnvironmentActor",
                    "Could not render PAM " + pamPath + " clip " + clip, exception);
        } finally {
            batch.setColor(originalBatchColor);
        }
        if (fallbackAfterFailure) {
            drawFallback(batch, parentAlpha);
        }
    }

    private void drawFallback(Batch batch, float parentAlpha) {
        boolean actionClip = clip != null && (clip.startsWith("attack")
                || clip.equals("intro") || clip.equals("loop") || clip.equals("outro"));
        TextureRegion[] activeFrames = actionClip && fallbackActionFrames != null
                ? fallbackActionFrames : fallbackFrames;
        if ((fallbackTexture == null && activeFrames == null)
                || getWidth() <= 0f || getHeight() <= 0f) {
            return;
        }

        float frameSeconds = activeFrames == fallbackActionFrames
                ? FALLBACK_ACTION_FRAME_SECONDS : FALLBACK_FRAME_SECONDS;
        TextureRegion fallbackFrame = activeFrames == null ? null
                : activeFrames[(int) (stateTime / frameSeconds) % activeFrames.length];

        float centerX = getX() + getWidth() * 0.5f + xOffset;
        float centerY = getY() + getHeight() * 0.5f + yOffset;
        float widthScale = 1f;
        float heightScale = 1f;

        if (damageReactionRemaining > 0f) {
            float progress = 1f - damageReactionRemaining / DAMAGE_REACTION_SECONDS;
            float pulse = (float) Math.sin(progress * Math.PI);
            centerX += (float) Math.sin(progress * Math.PI * 2.0) * 2.7f;
            centerY -= pulse * 0.7f;
            widthScale *= 1f + pulse * 0.022f;
            heightScale *= 1f - pulse * 0.015f;
        }
        if (plantFoodPulseRemaining > 0f) {
            float progress = 1f - plantFoodPulseRemaining / PLANT_FOOD_PULSE_SECONDS;
            float pulse = (float) Math.sin(progress * Math.PI);
            centerY += pulse * 1.1f;
            widthScale *= 1f + pulse * 0.030f;
            heightScale *= 1f + pulse * 0.030f;
        }

        float textureWidth = Math.max(1f, fallbackFrame == null
                ? fallbackTexture.getWidth() : fallbackFrame.getRegionWidth());
        float textureHeight = Math.max(1f, fallbackFrame == null
                ? fallbackTexture.getHeight() : fallbackFrame.getRegionHeight());
        float fit = Math.min(getWidth() / textureWidth, getHeight() / textureHeight) * 0.78f;
        float drawWidth = textureWidth * fit * widthScale;
        float drawHeight = textureHeight * fit * heightScale;
        if (mirroredX) {
            drawWidth = -drawWidth;
        }

        Color original = new Color(batch.getColor());
        Color actorColor = getColor();
        batch.setColor(actorColor.r, actorColor.g, actorColor.b, actorColor.a * parentAlpha);
        try {
            float drawX = centerX - drawWidth * 0.5f;
            float drawY = centerY - drawHeight * 0.5f;
            if (fallbackFrame == null) {
                batch.draw(fallbackTexture, drawX, drawY, drawWidth, drawHeight);
            } else {
                batch.draw(fallbackFrame, drawX, drawY, drawWidth, drawHeight);
            }
        } finally {
            batch.setColor(original);
        }
    }
}
