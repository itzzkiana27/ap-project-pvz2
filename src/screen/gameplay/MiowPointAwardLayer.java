package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import pvz.libpvz.pam.PamPlayer;
public final class MiowPointAwardLayer extends Group {

    private static final String PAM_PATH =
            "768/FULL/UI/LEVELOFTHEDAY/PRIZE_EGG_MEGAPINATA/PRIZE_EGG_MEGAPINATA.PAM";

    private static final float ENTER_SECONDS = 1.0f;
    private static final float IDLE_SECONDS = 1.0f;
    private static final float HIT_SECONDS = 0.6f;

    private static final float ACTOR_SIZE = 200f;
    private static final float SCALE = 0.62f;
    private static final float POINTS_VISIBLE_SECONDS = 2.6f;

    private final PamPlayer pamPlayer;
    private final FileHandle pamRoot;
    private final Skin skin;

    private int pendingAmount;

    private enum State {
        HIDDEN,
        ENTERING,
        IDLE,
        HIT,
        SHOWING_POINTS
    }

    private State state = State.HIDDEN;

    public MiowPointAwardLayer(
            PamPlayer pamPlayer,
            FileHandle pamRoot,
            Skin skin
    ) {
        this.pamPlayer = pamPlayer;
        this.pamRoot = pamRoot;
        this.skin = skin;

        setSize(ACTOR_SIZE, ACTOR_SIZE + 60f);
        setTouchable(Touchable.disabled);
        setVisible(false);
    }

    /**
     * Plays:
     *
     * enter -> idle -> hit3 -> MiowPoints
     */
    public void award(int amount) {
        pendingAmount = amount;

        clearChildren();
        clearActions();

        setVisible(true);
        state = State.ENTERING;

        Actor enter = spawnClip("enter");

        if (enter != null) {
            addActor(enter);
        }

        addAction(Actions.sequence(
                Actions.delay(ENTER_SECONDS),
                Actions.run(this::playIdle)
        ));
    }

    private void playIdle() {
        if (state != State.ENTERING) {
            return;
        }

        clearChildren();
        state = State.IDLE;

        Actor idle = spawnClip("idle");

        if (idle != null) {
            addActor(idle);
        }

        addAction(Actions.sequence(
                Actions.delay(IDLE_SECONDS),
                Actions.run(this::playHit)
        ));
    }

    private void playHit() {
        if (state != State.IDLE) {
            return;
        }

        clearChildren();
        state = State.HIT;

        Actor hit = spawnClip("hit3");

        if (hit != null) {
            addActor(hit);
        }

        addAction(Actions.sequence(
                Actions.delay(HIT_SECONDS),
                Actions.run(this::revealPoints)
        ));
    }

    private void revealPoints() {
        if (state != State.HIT) {
            return;
        }

        state = State.SHOWING_POINTS;

        Label pointsLabel = new Label(
                "+" + pendingAmount + " MIOWPOINTS!",
                skin,
                "medium_outline"
        );

        pointsLabel.setAlignment(Align.center);
        pointsLabel.setColor(1f, 0.87f, 0.22f, 1f);

        pointsLabel.setBounds(
                -60f,
                ACTOR_SIZE + 4f,
                ACTOR_SIZE + 120f,
                44f
        );

        pointsLabel.setOrigin(
                (ACTOR_SIZE + 120f) * 0.5f,
                22f
        );

        pointsLabel.getColor().a = 0f;
        pointsLabel.setScale(0.7f);

        pointsLabel.addAction(
                Actions.sequence(
                        Actions.parallel(
                                Actions.fadeIn(0.2f),
                                Actions.scaleTo(1f, 1f, 0.24f)
                        ),
                        Actions.delay(POINTS_VISIBLE_SECONDS),
                        Actions.fadeOut(0.3f),
                        Actions.run(this::dismiss)
                )
        );

        addActor(pointsLabel);
    }

    private void dismiss() {
        clearChildren();
        clearActions();

        state = State.HIDDEN;
        setVisible(false);
    }

    private Actor spawnClip(String clip) {
        if (pamPlayer == null || pamRoot == null) {
            Gdx.app.log(
                    "MIOW",
                    "pamPlayer or pamRoot is null"
            );
            return null;
        }

        FileHandle direct = pamRoot.child(PAM_PATH);
        FileHandle images = pamRoot
                .child("IMAGES")
                .child(PAM_PATH);

        Gdx.app.log(
                "MIOW",
                "PAM = " + PAM_PATH
                        + " | clip = " + clip
                        + " | directExists = " + direct.exists()
                        + " | imagesExists = " + images.exists()
        );

        if (!direct.exists() && !images.exists()) {
            Gdx.app.error(
                    "MIOW",
                    "PAM NOT FOUND: " + PAM_PATH
            );
            return null;
        }

        PamEnvironmentActor actor =
                new PamEnvironmentActor(
                        pamPlayer,
                        PAM_PATH,
                        clip,
                        SCALE,
                        0f,
                        0f
                );

        actor.setBounds(
                0f,
                0f,
                ACTOR_SIZE,
                ACTOR_SIZE
        );

        return actor;
    }
}