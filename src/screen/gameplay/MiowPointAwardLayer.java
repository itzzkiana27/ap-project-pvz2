package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.utils.Align;
import model.scored.ScorePattern;
import pvz.libpvz.pam.PamPlayer;

import java.util.Map;

public final class MiowPointAwardLayer extends Group {

    private static final Map<ScorePattern, String> PAM_PATH_BY_PATTERN = Map.of(
            ScorePattern.QUICK_KILL,
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_EGG_MEGAPINATA/PRIZE_EGG_MEGAPINATA.PAM",
            ScorePattern.SIMULTANEOUS_KILLS,
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_HALLOWEEN_MEGA_PINATA/PRIZE_HALLOWEEN_MEGA_PINATA.PAM",
            ScorePattern.MULTI_KILL_PROJECTILE,
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_MEGA_PINATA/PRIZE_MEGA_PINATA.PAM"
    );
    private static final String DEFAULT_PAM_PATH =
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_MEGA_PINATA/PRIZE_MEGA_PINATA.PAM";

    private static final float ENTER_SECONDS = 1.0f;
    private static final float IDLE_SECONDS = 1.0f;
    private static final float HIT_SECONDS = 0.6f;
    private static final float CROSSFADE_SECONDS = 0.25f;
    private static final float ACTOR_SIZE = 200f;
    private static final float SCALE = 0.62f;
    private static final float POINTS_VISIBLE_SECONDS = 2.6f;

    private final PamPlayer pamPlayer;
    private final FileHandle pamRoot;
    private final Skin skin;

    private int pendingAmount;
    private ScorePattern activePattern;
    private Label activePointsLabel;

    private enum State { HIDDEN, ENTERING, IDLE, HIT, SHOWING_POINTS }
    private State state = State.HIDDEN;

    public MiowPointAwardLayer(PamPlayer pamPlayer, FileHandle pamRoot, Skin skin) {
        this.pamPlayer = pamPlayer;
        this.pamRoot = pamRoot;
        this.skin = skin;
        setSize(ACTOR_SIZE, ACTOR_SIZE + 60f);
        setTouchable(Touchable.disabled);
        setVisible(false);
    }

    public void award(ScorePattern pattern, int amount) {
        if (state == State.HIDDEN) {
            pendingAmount = amount;
            activePattern = pattern;
            beginSequence();
            return;
        }

        pendingAmount += amount;
        if (state == State.SHOWING_POINTS && activePointsLabel != null) {
            activePointsLabel.setText("+" + pendingAmount + " MIOWPOINTS!");
            schedulePointsDismiss();
        }
    }

    private void beginSequence() {
        clearChildren();
        clearActions();
        activePointsLabel = null;

        setVisible(true);
        state = State.ENTERING;

        Actor enter = spawnClip("enter");
        if (enter != null) {
            enter.getColor().a = 0f;
            enter.addAction(Actions.fadeIn(CROSSFADE_SECONDS));
            addActor(enter);
        }

        addAction(Actions.sequence(
                Actions.delay(ENTER_SECONDS),
                Actions.run(this::playIdle)
        ));
    }

    private void playIdle() {
        if (state != State.ENTERING) return;
        state = State.IDLE;
        crossfadeTo("idle");
        addAction(Actions.sequence(
                Actions.delay(IDLE_SECONDS),
                Actions.run(this::playHit)
        ));
    }

    private void playHit() {
        if (state != State.IDLE) return;
        state = State.HIT;
        crossfadeTo("hit3");
        addAction(Actions.sequence(
                Actions.delay(HIT_SECONDS),
                Actions.run(this::revealPoints)
        ));
    }

    private void crossfadeTo(String clip) {
        for (Actor existing : getChildren().items) {
            if (existing != null) {
                existing.addAction(Actions.sequence(
                        Actions.fadeOut(CROSSFADE_SECONDS),
                        Actions.removeActor()
                ));
            }
        }
        Actor next = spawnClip(clip);
        if (next != null) {
            next.getColor().a = 0f;
            next.addAction(Actions.fadeIn(CROSSFADE_SECONDS));
            addActor(next);
        }
    }

    private void revealPoints() {
        if (state != State.HIT) return;
        state = State.SHOWING_POINTS;

        activePointsLabel = new Label("+" + pendingAmount + " MIOWPOINTS!", skin, "medium_outline");
        activePointsLabel.setAlignment(Align.center);
        activePointsLabel.setColor(1f, 0.87f, 0.22f, 1f);
        activePointsLabel.setBounds(-60f, ACTOR_SIZE + 4f, ACTOR_SIZE + 120f, 44f);
        activePointsLabel.setOrigin((ACTOR_SIZE + 120f) * 0.5f, 22f);
        activePointsLabel.getColor().a = 0f;
        activePointsLabel.setScale(0.7f);
        activePointsLabel.addAction(Actions.parallel(
                Actions.fadeIn(0.2f),
                Actions.scaleTo(1f, 1f, 0.24f)
        ));
        addActor(activePointsLabel);

        schedulePointsDismiss();
    }

    private void schedulePointsDismiss() {
        if (activePointsLabel == null) return;
        activePointsLabel.clearActions();
        activePointsLabel.getColor().a = 1f;
        activePointsLabel.setScale(1f);
        activePointsLabel.addAction(Actions.sequence(
                Actions.delay(POINTS_VISIBLE_SECONDS),
                Actions.fadeOut(0.3f),
                Actions.run(this::dismiss)
        ));
    }

    private void dismiss() {
        clearChildren();
        clearActions();
        activePointsLabel = null;
        activePattern = null;
        state = State.HIDDEN;
        setVisible(false);
    }

    private Actor spawnClip(String clip) {
        if (pamPlayer == null || pamRoot == null) {
            Gdx.app.log("MIOW", "pamPlayer or pamRoot is null");
            return null;
        }
        String pamPath = PAM_PATH_BY_PATTERN.getOrDefault(activePattern, DEFAULT_PAM_PATH);
        FileHandle direct = pamRoot.child(pamPath);
        FileHandle images = pamRoot.child("IMAGES").child(pamPath);
        if (!direct.exists() && !images.exists()) {
            Gdx.app.error("MIOW", "PAM NOT FOUND: " + pamPath);
            return null;
        }
        PamEnvironmentActor actor = new PamEnvironmentActor(pamPlayer, pamPath, clip, SCALE, 0f, 0f);
        actor.setBounds(0f, 0f, ACTOR_SIZE, ACTOR_SIZE);
        return actor;
    }
}