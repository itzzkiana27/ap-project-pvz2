package service;

import model.Result;
import model.Store;
import model.enums.MenuName;
import model.inGame.PlantSelection;
import model.scored.ScorePattern;
import model.scored.ScoredGameBoardSnapshot;
import model.scored.ScoredGameSession;
import model.sim.MiniGameSimulation;
import model.sim.board.PlantInstance;
import model.sim.zombie.ZombieInstance;
import model.user.User;
import util.SeededRandomSource;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/** Owns the current scored-game attempt and persists only the user's best result. */
public final class ScoredGameService {
    private final UserService users;
    private final Clock clock;
    private final Map<ScoredGameSession, Integer> lastAwardedScore = new IdentityHashMap<>();
    private final Map<ScoredGameSession, Map<ScorePattern, Integer>> lastAwardedPoints = new IdentityHashMap<>();


    public ScoredGameService(UserService users, Clock clock) {
        if (users == null || clock == null) {
            throw new IllegalArgumentException("User service and clock are required.");
        }
        this.users = users;
        this.clock = clock;
    }

    public Result<String> start(User user) {
        return start(user, null);
    }

    public Result<String> start(User user, PlantSelection chosenSelection) {
        Result<String> result = new Result<>();
        if (user == null) {
            result.appendToMessage("no user is logged in");
            return result;
        }
        ScoredGameSession active = Store.getActiveScoredGameSession();
        if (active != null && active.getState() == ScoredGameSession.State.RUNNING) {
            result.appendToMessage("finish the running scored game first");
            return result;
        }
        LocalDate today = LocalDate.now(clock);
        ScoredGameSession session = new ScoredGameSession(
                user, today, new SeededRandomSource(seedForAttempt(today)), chosenSelection);
        Store.setActiveScoredGameSession(session);
        return session.start();
    }

    public Result<String> open(User user) {
        Result<String> result = new Result<>();
        if (user == null) {
            result.appendToMessage("no user is logged in");
            return result;
        }
        Store.setCurrentMenu(MenuName.SCORED_GAME);
        result.setStatus(true);
        result.setData("scored-game");
        result.appendToMessage("entered scored-game menu; use scored game start");
        return result;
    }

    public Result<String> cheatAddSuns(User user, int count) {
        Result<String> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        return session.cheatAddSun(count);
    }

    public Result<List<String>> cheatReleaseNuke(User user) {
        Result<List<String>> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        Result<List<String>> nuked = session.cheatReleaseNuke();
        if (nuked.getStatus()) {
            Result<List<String>> advanced = session.advance(1);
            List<String> combined = new ArrayList<>(nuked.getData());
            if (advanced.getStatus()) {
                combined.addAll(advanced.getData());
            }
            nuked.setData(combined);
            checkAndAppendPointsAward(session, nuked);
            settleIfTerminal(user, session);
        }
        return nuked;
    }

    public Result<List<String>> advance(User user, int ticks) {
        Result<List<String>> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        Result<List<String>> advanced = session.advance(ticks);
        if (advanced.getStatus()) {
            checkAndAppendPointsAward(session, advanced);
            settleIfTerminal(user, session); // still persists a new all-time best, no longer gates the notification
        }
        return advanced;
    }

    public Result<String> plant(User user, String type, int x, int y) {
        Result<String> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        Result<String> planted = session.plant(type, x, y);
        if (planted.getStatus()) {
            checkAndAppendPointsAward(session, planted);
            settleIfTerminal(user, session);
        }
        return planted;
    }

    public Result<String> collectSun(User user, int x, int y) {
        Result<String> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        return session.collectSun(x, y);
    }

    public Result<String> status(User user) {
        Result<String> result = new Result<>();
        ScoredGameSession session = ownedAny(user, result);
        if (session == null) return result;
        result.setStatus(true);
        result.setData(session.status());
        result.appendToMessage(session.status());
        return result;
    }

    public Result<String> forfeit(User user) {
        Result<String> result = new Result<>();
        ScoredGameSession session = ownedRunning(user, result);
        if (session == null) return result;
        Result<String> forfeited = session.forfeit();
        checkAndAppendPointsAward(session, forfeited);
        settleIfTerminal(user, session);
        return forfeited;
    }

    private <T> ScoredGameSession ownedRunning(User user, Result<T> result) {
        ScoredGameSession session = ownedAny(user, result);
        if (session != null && session.getState() != ScoredGameSession.State.RUNNING) {
            result.appendToMessage("no scored game is running");
            return null;
        }
        return session;
    }

    private <T> ScoredGameSession ownedAny(User user, Result<T> result) {
        if (user == null) {
            result.appendToMessage("no user is logged in");
            return null;
        }
        ScoredGameSession session = Store.getActiveScoredGameSession();
        if (session == null) {
            result.appendToMessage("no scored game has been started");
            return null;
        }
        if (!user.getUsername().equals(session.getOwnerUsername())) {
            result.appendToMessage("the scored game belongs to another user");
            return null;
        }
        return session;
    }

    public boolean recordHighestScore(User user, int finalScore) {
        if (user == null || finalScore < 0 || finalScore <= user.getHighestMewPoint()) {
            return false;
        }
        user.setHighestMewPoint(finalScore);
        users.updateUser(user);
        return true;
    }

    private boolean settleIfTerminal(User user, ScoredGameSession session) {
        if (!session.isTerminal() || !session.markSettled()) {
            return false;
        }
        lastAwardedPoints.remove(session);
        return recordHighestScore(user, session.getScore().total());
    }

    private long seedForAttempt(LocalDate date) {
        return 31L * date.toEpochDay() + 0x5C0EEDL;
    }

    public Result<ScoredGameBoardSnapshot> boardSnapshot(User user) {
        Result<ScoredGameBoardSnapshot> result = new Result<>();
        ScoredGameSession session = ownedAny(user, result);
        if (session == null) {
            return result;
        }

        List<ScoredGameBoardSnapshot.PlacedPlant> plants = new ArrayList<>();
        for (var damageable : session.getSimulation().getWorld().getPlants()) {
            if (damageable instanceof PlantInstance plant && !plant.isDead()) {
                plants.add(new ScoredGameBoardSnapshot.PlacedPlant(
                        plant.getType(), plant.getTileY(), plant.getTileX()));
            }
        }

        List<ScoredGameBoardSnapshot.PlacedZombie> zombies = new ArrayList<>();
        for (ZombieInstance zombie : session.getSimulation().getWorld().getZombieInstances()) {
            if (!zombie.isDead()) {
                zombies.add(new ScoredGameBoardSnapshot.PlacedZombie(
                        zombie.getId(), zombie.getType(), zombie.getRow(), zombie.getX()));
            }
        }

        result.setStatus(true);
        result.setData(new ScoredGameBoardSnapshot(
                session.getState(),
                session.getSimulation().getSunAmount(),
                session.getScore().total(),
                session.getSelection().getChosen(),
                plants,
                zombies));
        return result;
    }
    // ScoredGameService.java — add alongside boardSnapshot(...)
    public Result<MiniGameSimulation> boardSimulation(User user) {
        Result<MiniGameSimulation> result = new Result<>();
        ScoredGameSession session = ownedAny(user, result);
        if (session == null) {
            return result;
        }
        result.setStatus(true);
        result.setData(session.getSimulation());
        return result;
    }

    private void checkAndAppendPointsAward(ScoredGameSession session, Result<?> result) {
        Map<ScorePattern, Integer> previous =
                lastAwardedPoints.computeIfAbsent(session, s -> new EnumMap<>(ScorePattern.class));
        for (ScorePattern pattern : ScorePattern.values()) {
            int current = session.getScore().getPoints(pattern);
            int before = previous.getOrDefault(pattern, 0);
            if (current > before) {
                previous.put(pattern, current);
                result.appendToMessage(
                        ScoredGameAward.MIOWPOINTS_AWARDED_MARKER + pattern.name() + ":" + (current - before));
            }
        }
    }
    // add alongside boardSimulation(...)
    public Result<model.GameEngine> combatEngine(User user) {
        Result<model.GameEngine> result = new Result<>();
        ScoredGameSession session = ownedAny(user, result);
        if (session == null) {
            return result;
        }
        result.setStatus(true);
        result.setData(session.getCombatEngine());
        return result;
    }
}