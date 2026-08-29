package server.account;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import network.protocol.account.AccountProfile;
import persistence.AtomicFileWriter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Thread-safe, atomic JSON persistence owned exclusively by the server. */
public final class ServerAccountStore {
    public enum UpdateStatus {
        SUCCESS,
        ACCOUNT_NOT_FOUND,
        USERNAME_TAKEN
    }

    private final Path filePath;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final AtomicFileWriter writer = new AtomicFileWriter();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, ServerAccountRecord> accounts = new LinkedHashMap<>();

    public ServerAccountStore(Path filePath) {
        if (filePath == null) {
            throw new IllegalArgumentException("Server account file path is required.");
        }
        this.filePath = filePath;
        load();
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    public boolean register(
            String username,
            String passwordHash,
            String nickname,
            String email,
            String gender,
            String securityQuestion,
            String securityAnswerHash
    ) {
        lock.writeLock().lock();
        try {
            if (accounts.containsKey(username)) {
                return false;
            }
            ServerAccountRecord record = new ServerAccountRecord(
                    username,
                    passwordHash,
                    nickname,
                    email,
                    gender,
                    securityQuestion,
                    securityAnswerHash
            );
            accounts.put(username, record);
            try {
                saveLocked();
            } catch (RuntimeException exception) {
                accounts.remove(username);
                throw exception;
            }
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public AccountProfile authenticate(String username, String passwordHash) {
        lock.readLock().lock();
        try {
            ServerAccountRecord record = accounts.get(username);
            if (record == null || !record.passwordMatches(passwordHash)) {
                return null;
            }
            return record.toProfile();
        } finally {
            lock.readLock().unlock();
        }
    }

    public AccountProfile findProfile(String username) {
        lock.readLock().lock();
        try {
            ServerAccountRecord record = accounts.get(username);
            return record == null ? null : record.toProfile();
        } finally {
            lock.readLock().unlock();
        }
    }

    public java.util.List<AccountProfile> allProfiles() {
        lock.readLock().lock();
        try {
            return accounts.values().stream()
                    .map(ServerAccountRecord::toProfile)
                    .toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Atomically replaces the server-owned profile and supports username changes. */
    public UpdateStatus updateProfile(
            String currentUsername,
            AccountProfile profile,
            String passwordHash
    ) {
        if (profile == null) {
            throw new IllegalArgumentException("Updated account profile is required.");
        }
        lock.writeLock().lock();
        try {
            ServerAccountRecord previous = accounts.get(currentUsername);
            if (previous == null) {
                return UpdateStatus.ACCOUNT_NOT_FOUND;
            }
            String updatedUsername = profile.getUsername();
            if (!currentUsername.equals(updatedUsername)
                    && accounts.containsKey(updatedUsername)) {
                return UpdateStatus.USERNAME_TAKEN;
            }

            ServerAccountRecord replacement = previous.withProfile(
                    profile, passwordHash);
            accounts.remove(currentUsername);
            accounts.put(updatedUsername, replacement);
            try {
                saveLocked();
            } catch (RuntimeException exception) {
                accounts.remove(updatedUsername);
                accounts.put(currentUsername, previous);
                throw exception;
            }
            return UpdateStatus.SUCCESS;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public UpdateStatus submitScoredGameResult(String username, int score) {
        if (score < 0) {
            throw new IllegalArgumentException("Scored-game result cannot be negative.");
        }
        lock.writeLock().lock();
        try {
            ServerAccountRecord previous = accounts.get(username);
            if (previous == null) {
                return UpdateStatus.ACCOUNT_NOT_FOUND;
            }
            ServerAccountRecord updated = previous.withScoredGameResult(score);
            accounts.put(username, updated);
            try {
                saveLocked();
            } catch (RuntimeException exception) {
                accounts.put(username, previous);
                throw exception;
            }
            return UpdateStatus.SUCCESS;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public int size() {
        lock.readLock().lock();
        try {
            return accounts.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Path getFilePath() {
        return filePath;
    }

    private void load() {
        lock.writeLock().lock();
        try {
            accounts.clear();
            if (!Files.exists(filePath)) {
                return;
            }
            String json = Files.readString(filePath, StandardCharsets.UTF_8);
            ServerAccountFile data = gson.fromJson(json, ServerAccountFile.class);
            if (data == null || data.getSchemaVersion() != 1) {
                throw new IllegalStateException("Unsupported server account schema.");
            }
            for (ServerAccountRecord record : data.getAccounts()) {
                if (record == null || record.getUsername() == null
                        || record.getUsername().isBlank()) {
                    continue;
                }
                if (accounts.putIfAbsent(record.getUsername(), record) != null) {
                    throw new IllegalStateException(
                            "Duplicate username in server account file: "
                                    + record.getUsername()
                    );
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not read server account file: " + filePath,
                    exception
            );
        } catch (JsonParseException exception) {
            throw new IllegalStateException(
                    "Server account file is not valid JSON: " + filePath,
                    exception
            );
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void saveLocked() {
        ServerAccountFile data = new ServerAccountFile();
        data.setAccounts(new ArrayList<>(accounts.values()));
        try {
            writer.write(filePath, gson.toJson(data));
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not write server account file: " + filePath,
                    exception
            );
        }
    }
}
