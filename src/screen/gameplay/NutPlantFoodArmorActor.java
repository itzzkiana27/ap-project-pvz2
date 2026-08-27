package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Touchable;

/**
 * Persistent Plant-Food armor overlay for plants whose armor is stored as a
 * hidden PAM symbol (Wall-nut, Tall-nut and Endurian in the supplied assets).
 *
 * <p>Atlas rectangles cannot simply be centered over a tile: PAM symbols carry
 * their own authored position inside a 390x390 animation canvas. ArmorFrame
 * stores that logical PAM position so the overlay lands at exactly the same
 * coordinates it would have if the hidden symbol were drawn by the PAM player.</p>
 */
public final class NutPlantFoodArmorActor extends Actor {
    private static final float PAM_CANVAS_HALF = 195f; // 390x390 source canvas
    private static final float DAMAGE_REACTION_SECONDS = 0.18f;
    private static final float DAMAGE_REACTION_COOLDOWN_SECONDS = 0.28f;

    /** Logical unscaled PAM placement of one armor damage stage. */
    public record ArmorFrame(
            TextureRegion region,
            float pamX,
            float pamY,
            float logicalWidth,
            float logicalHeight
    ) {
        public ArmorFrame {
            if (region == null) {
                throw new IllegalArgumentException("Plant Food armor region is required.");
            }
            if (logicalWidth <= 0f || logicalHeight <= 0f) {
                throw new IllegalArgumentException("Plant Food armor dimensions must be positive.");
            }
        }
    }

    private final ArmorFrame healthy;
    private final ArmorFrame damaged;
    private final ArmorFrame critical;
    private final float pamScale;
    private float armorFraction = 1f;
    private int damageSequence;
    private boolean damageSequenceInitialized;
    private float damageReactionRemaining;
    private float damageReactionCooldown;

    public NutPlantFoodArmorActor(
            ArmorFrame healthy,
            ArmorFrame damaged,
            ArmorFrame critical,
            float pamScale
    ) {
        if (healthy == null) {
            throw new IllegalArgumentException("Healthy Plant Food armor frame is required.");
        }
        this.healthy = healthy;
        this.damaged = damaged == null ? healthy : damaged;
        this.critical = critical == null ? this.damaged : critical;
        this.pamScale = pamScale <= 0f ? 1f : pamScale;
        setTouchable(Touchable.disabled);
    }

    public void setArmorFraction(double fraction) {
        armorFraction = (float) Math.max(0.0, Math.min(1.0, fraction));
    }

    /** Restarts the shell reaction only for model damage actually absorbed by armor. */
    public void setDamageSequence(int sequence) {
        if (!damageSequenceInitialized) {
            damageSequenceInitialized = true;
            damageSequence = sequence;
            return;
        }
        if (sequence != damageSequence) {
            damageSequence = sequence;
            if (damageReactionCooldown <= 0f) {
                damageReactionRemaining = DAMAGE_REACTION_SECONDS;
                damageReactionCooldown = DAMAGE_REACTION_COOLDOWN_SECONDS;
            }
        }
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        damageReactionRemaining = Math.max(0f, damageReactionRemaining - delta);
        damageReactionCooldown = Math.max(0f, damageReactionCooldown - delta);
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        super.draw(batch, parentAlpha);
        if (armorFraction <= 0f) {
            return;
        }

        ArmorFrame frame = armorFraction > 0.66f
                ? healthy
                : armorFraction > 0.33f ? damaged : critical;

        // Reconstruct the same coordinate transform used by the plant PAM:
        // PAM x grows right; PAM y grows down from the 390x390 canvas top.
        float centerX = getX() + getWidth() * 0.5f;
        float centerY = getY() + getHeight() * 0.5f;
        float baseWidth = frame.logicalWidth() * pamScale;
        float baseHeight = frame.logicalHeight() * pamScale;
        float x = centerX + (frame.pamX() - PAM_CANVAS_HALF) * pamScale;
        float y = centerY + (PAM_CANVAS_HALF
                - (frame.pamY() + frame.logicalHeight())) * pamScale;

        float width = baseWidth;
        float height = baseHeight;
        if (damageReactionRemaining > 0f) {
            float progress = 1f - damageReactionRemaining / DAMAGE_REACTION_SECONDS;
            float pulse = (float) Math.sin(progress * Math.PI);
            float scale = 1f + pulse * 0.018f;
            width *= scale;
            height *= 1f - pulse * 0.010f;
            x -= (width - baseWidth) * 0.5f;
            y -= (height - baseHeight) * 0.5f;
            x += (float) Math.sin(progress * Math.PI * 2.0) * 2.3f;
        }

        Color old = new Color(batch.getColor());
        Color color = getColor();
        float reactionAlpha = damageReactionRemaining > 0f ? 1f : 0.98f;
        batch.setColor(color.r, color.g, color.b,
                color.a * parentAlpha * reactionAlpha);
        try {
            batch.draw(frame.region(), x, y, width, height);
        } finally {
            batch.setColor(old);
        }
    }
}
