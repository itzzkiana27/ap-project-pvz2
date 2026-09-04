package service.audio;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Button;
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.math.MathUtils;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One owner for music, sound effects, volumes and audio resource disposal.
 * Assets are loaded lazily so a missing optional sound cannot stop the game.
 */
public final class AudioManager {
    private static final String PREFERENCES_NAME = "pvz-audio";
    private static final String MUSIC_VOLUME_KEY = "music-volume";
    private static final String SFX_VOLUME_KEY = "sfx-volume";
    private static final float DEFAULT_VOLUME = 0.80f;

    private final Map<AudioCue, Sound> sounds = new EnumMap<>(AudioCue.class);
    private final Map<AudioCue, Long> lastPlayedAt = new EnumMap<>(AudioCue.class);
    private final Preferences preferences;

    private Music music;
    private MusicTrack currentTrack;
    private float musicVolume;
    private float sfxVolume;

    public AudioManager() {
        preferences = Gdx.app == null ? null : Gdx.app.getPreferences(PREFERENCES_NAME);
        musicVolume = readVolume(MUSIC_VOLUME_KEY);
        sfxVolume = readVolume(SFX_VOLUME_KEY);
    }

    public float getMusicVolume() {
        return musicVolume;
    }

    public float getSfxVolume() {
        return sfxVolume;
    }

    public void setMusicVolume(float volume) {
        musicVolume = MathUtils.clamp(volume, 0f, 1f);
        if (music != null) {
            music.setVolume(musicVolume);
        }
        persist(MUSIC_VOLUME_KEY, musicVolume);
    }

    public void setSfxVolume(float volume) {
        sfxVolume = MathUtils.clamp(volume, 0f, 1f);
        persist(SFX_VOLUME_KEY, sfxVolume);
    }

    public void playMusic(MusicTrack track) {
        if (track == null) {
            stopMusic();
            return;
        }
        if (track == currentTrack && music != null) {
            music.setVolume(musicVolume);
            if (!music.isPlaying()) {
                music.play();
            }
            return;
        }

        disposeMusic();
        FileHandle file = internal(track.assetPath());
        if (file == null) {
            return;
        }
        try {
            music = Gdx.audio.newMusic(file);
            currentTrack = track;
            music.setLooping(true);
            music.setVolume(musicVolume);
            music.play();
        } catch (RuntimeException exception) {
            log("Could not load music " + track.assetPath(), exception);
            disposeMusic();
        }
    }

    public void stopMusic() {
        if (music != null) {
            music.stop();
        }
    }

    public void play(AudioCue cue) {
        if (cue == null || sfxVolume <= 0f) {
            return;
        }
        long now = System.currentTimeMillis();
        long previous = lastPlayedAt.getOrDefault(cue, Long.MIN_VALUE);
        if (previous != Long.MIN_VALUE && now - previous < cue.cooldownMillis()) {
            return;
        }

        Sound sound = sounds.get(cue);
        if (sound == null) {
            FileHandle file = internal(cue.assetPath());
            if (file == null) {
                return;
            }
            try {
                sound = Gdx.audio.newSound(file);
                sounds.put(cue, sound);
            } catch (RuntimeException exception) {
                log("Could not load sound " + cue.assetPath(), exception);
                return;
            }
        }
        lastPlayedAt.put(cue, now);
        sound.play(MathUtils.clamp(sfxVolume * cue.gain(), 0f, 1f));
    }

    /** Maps model messages to a compact set of non-spammy gameplay sounds. */
    public void playEventMessages(List<String> messages) {
        if (messages == null) {
            return;
        }
        for (String message : messages) {
            playEventMessage(message);
        }
    }

    public void playEventMessage(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        String text = message.toLowerCase(Locale.ROOT);
        if (text.contains("plant food") && (text.contains("dropped")
                || text.contains("granted") || text.contains("spawn"))) {
            play(AudioCue.PLANT_FOOD_SPAWN);
        } else if (text.contains("lawn mower") || text.contains("mower")) {
            play(AudioCue.MOWER);
        } else if (text.contains("exploded") || text.contains("explosion")) {
            play(AudioCue.EXPLOSION);
        } else if (text.contains("broke vase") || text.contains("vase broke")) {
            play(AudioCue.VASE_BREAK);
        } else if (text.contains("projectile hit") || text.contains(" pea hit ")
                || text.contains(" hit ")) {
            play(AudioCue.PROJECTILE_HIT);
        } else if (text.contains("wave") && (text.contains("started")
                || text.contains("final wave"))) {
            play(AudioCue.WAVE_START);
        } else if (text.contains("ate the brain") || text.contains("ate your brain")) {
            play(AudioCue.ZOMBIE_BITE);
        } else if (text.contains("killed") || text.contains("defeated")
                || text.contains(" died")) {
            play(AudioCue.ZOMBIE_DEFEAT);
        } else if (text.startsWith("planted ") || text.startsWith("plant ")
                && text.contains(" at (")) {
            play(AudioCue.PLANT_PLACE);
        }
    }

    /** Adds one capture listener so every Scene2D button has audible feedback. */
    public void attachUiClickSounds(Stage stage) {
        if (stage == null) {
            return;
        }
        stage.getRoot().addCaptureListener(new ClickListener(Input.Buttons.LEFT) {
            @Override
            public boolean touchDown(InputEvent event, float x, float y,
                                     int pointer, int button) {
                if (isInteractive(event.getTarget())) {
                    play(AudioCue.UI_CLICK);
                }
                return super.touchDown(event, x, y, pointer, button);
            }
        });
    }

    public void dispose() {
        disposeMusic();
        for (Sound sound : sounds.values()) {
            sound.dispose();
        }
        sounds.clear();
        lastPlayedAt.clear();
    }

    private boolean isInteractive(Actor target) {
        Actor actor = target;
        while (actor != null && actor.getParent() != null) {
            if (actor instanceof Button || actor instanceof Slider
                    || actor instanceof SelectBox<?> || actor.getListeners().size > 0) {
                return true;
            }
            actor = actor.getParent();
        }
        return false;
    }

    private float readVolume(String key) {
        if (preferences == null || !preferences.contains(key)) {
            return DEFAULT_VOLUME;
        }
        return MathUtils.clamp(preferences.getFloat(key, DEFAULT_VOLUME), 0f, 1f);
    }

    private void persist(String key, float value) {
        if (preferences != null) {
            preferences.putFloat(key, value);
            preferences.flush();
        }
    }

    private FileHandle internal(String path) {
        if (Gdx.files == null || Gdx.audio == null) {
            return null;
        }
        FileHandle file = Gdx.files.internal(path);
        if (!file.exists()) {
            log("Missing optional audio asset " + path, null);
            return null;
        }
        return file;
    }

    private void disposeMusic() {
        if (music != null) {
            music.stop();
            music.dispose();
            music = null;
        }
        currentTrack = null;
    }

    private void log(String message, Throwable failure) {
        if (Gdx.app == null) {
            return;
        }
        if (failure == null) {
            Gdx.app.log("AudioManager", message);
        } else {
            Gdx.app.error("AudioManager", message, failure);
        }
    }
}
