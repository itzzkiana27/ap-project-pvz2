package screen.gameplay;

import com.badlogic.gdx.Screen;
import controller.App;
import screen.PvzGame;

/**
 * Same-device adapter for the complete Network I, Zombie battlefield.
 *
 * <p>Couch play deliberately delegates its entire presentation and input
 * pipeline to {@link NetworkIZombieScreen}. The shared screen swaps only the
 * remote transport for an in-process authoritative match, keeping rendering,
 * animations, projectiles, tools, validation and outcome handling identical
 * to online play.</p>
 */
public final class CouchIZombieScreen implements Screen {
    private final NetworkIZombieScreen delegate;

    public CouchIZombieScreen(PvzGame game, App app, int level) {
        delegate = NetworkIZombieScreen.couch(game, app, level);
    }

    @Override
    public void show() {
        delegate.show();
    }

    @Override
    public void render(float delta) {
        delegate.render(delta);
    }

    @Override
    public void resize(int width, int height) {
        delegate.resize(width, height);
    }

    @Override
    public void pause() {
        delegate.pause();
    }

    @Override
    public void resume() {
        delegate.resume();
    }

    @Override
    public void hide() {
        delegate.hide();
    }

    @Override
    public void dispose() {
        delegate.dispose();
    }
}
