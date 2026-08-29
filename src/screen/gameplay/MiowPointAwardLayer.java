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
import pvz.libpvz.pam.PamPlayer;

public final class MiowPointAwardLayer extends Group {

    private static final String PAM_PATH =
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_EGG_MEGAPINATA/PRIZE_EGG_MEGAPINATA.PAM";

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

    /**
     * Announces a MiowPoint gain in real time. If nothing is currently
     * showing, plays the full enter->idle->hit->points sequence from
     * scratch. If an award is already in flight, the new amount is folded
     * into the running total instead of queueing a separate playback —
     * kills can happen more often than the ~5.5s full animation takes, so
     * queueing would just backlog every award until the game paused.
     */
    public void award(int amount) {
        if (state == State.HIDDEN) {
            pendingAmount = amount;
            beginSequence();
            return;
        }

        pendingAmount += amount;
        if (state == State.SHOWING_POINTS && activePointsLabel != null) {
            activePointsLabel.setText("+" + pendingAmount + " MIOWPOINTS!");
            schedulePointsDismiss(); // give the player time to read the updated total
        }
        // else: still in ENTERING/IDLE/HIT — pendingAmount is already
        // updated and will be shown correctly once revealPoints() runs.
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

    /** (Re)starts the visible-then-fade-then-dismiss countdown on the active label. */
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
        state = State.HIDDEN;
        setVisible(false);
    }

    private Actor spawnClip(String clip) {
        if (pamPlayer == null || pamRoot == null) {
            Gdx.app.log("MIOW", "pamPlayer or pamRoot is null");
            return null;
        }
        FileHandle direct = pamRoot.child(PAM_PATH);
        FileHandle images = pamRoot.child("IMAGES").child(PAM_PATH);
        if (!direct.exists() && !images.exists()) {
            Gdx.app.error("MIOW", "PAM NOT FOUND: " + PAM_PATH);
            return null;
        }
        PamEnvironmentActor actor = new PamEnvironmentActor(pamPlayer, PAM_PATH, clip, SCALE, 0f, 0f);
        actor.setBounds(0f, 0f, ACTOR_SIZE, ACTOR_SIZE);
        return actor;
    }
}