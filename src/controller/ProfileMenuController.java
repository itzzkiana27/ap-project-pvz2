package controller;

import model.Result;
import model.Store;
import model.user.User;
import network.protocol.account.AccountProfile;
import service.PasswordService;
import service.UserService;
import service.online.OnlineAccountService;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The profile menu: changing the account's own fields and showing its info.
 *
 * <p>Field validators are reused from {@link User} (the same rules registration
 * uses). Password checks go through {@link PasswordService}, so hashing stays out
 * of this controller.</p>
 */
public class ProfileMenuController {

    private final UserService userService;
    private final PasswordService passwordService;
    private final OnlineAccountService onlineAccounts;

    public ProfileMenuController(UserService userService, PasswordService passwordService) {
        this(userService, passwordService, null);
    }

    public ProfileMenuController(
            UserService userService,
            PasswordService passwordService,
            OnlineAccountService onlineAccounts
    ) {
        this.userService = userService;
        this.passwordService = passwordService;
        this.onlineAccounts = onlineAccounts;
    }

    /** Handles {@code menu profile change-username -u <username>}. */
    public Result<String> changeUsername(String username) {
        Result<String> result = new Result<>();
        User user = requireUser(result);

        if (user == null) {
            return result;
        }

        if (user.getUsername().equals(username)) {
            result.appendToMessage("this is already your username");
            return result;
        }

        if (!User.isUserNameValid(username)) {
            result.appendToMessage("incorrect username format");
            return result;
        }

        if (userService.findByUsername(username) != null) {
            result.appendToMessage("username already taken");
            return result;
        }

        user.setUsername(username);
        userService.updateUser(user);

        return success(result, username, "username changed");
    }

    /** Handles {@code menu profile change-nickname -u <nickname>}. */
    public Result<String> changeNickname(String nickname) {
        Result<String> result = new Result<>();
        User user = requireUser(result);

        if (user == null) {
            return result;
        }

        if (user.getNickname().equals(nickname)) {
            result.appendToMessage("this is already your nickname");
            return result;
        }

        if (!User.isNickNameValid(nickname)) {
            result.appendToMessage("the nickname must be between 3 and 30 characters");
            return result;
        }

        user.setNickname(nickname);
        userService.updateUser(user);

        return success(result, nickname, "nickname changed");
    }

    /** Handles {@code menu profile change-email -e <email>}. */
    public Result<String> changeEmail(String email) {
        Result<String> result = new Result<>();
        User user = requireUser(result);

        if (user == null) {
            return result;
        }

        if (user.getEmail() != null && user.getEmail().equals(email)) {
            result.appendToMessage("this is already your email");
            return result;
        }

        Result<String> invalidEmail = User.isEmailNameValid(email);

        if (invalidEmail != null) {
            return invalidEmail;
        }

        user.setEmail(email);
        userService.updateUser(user);

        return success(result, email, "email changed");
    }

    /** Handles {@code menu profile change-password -p <new> -o <old>}. */
    public Result<String> changePassword(String newPassword, String oldPassword) {
        Result<String> result = new Result<>();
        User user = requireUser(result);

        if (user == null) {
            return result;
        }

        if (!passwordService.matches(oldPassword, user.getHashOfPassword())) {
            result.appendToMessage("the old password is incorrect");
            return result;
        }

        if (passwordService.matches(newPassword, user.getHashOfPassword())) {
            result.appendToMessage("the new password is the same as the current one");
            return result;
        }

        Result<String> weakPassword = User.isPasswordValid(newPassword);

        if (weakPassword != null) {
            return weakPassword;
        }

        user.setHashOfPassword(passwordService.store(newPassword));
        userService.updateUser(user);

        return success(result, user.getUsername(), "password changed");
    }

    /**
     * Server-authoritative username edit used by Phase 3 clients.
     * The local profile remains untouched until UPDATE_PROFILE succeeds.
     */
    public CompletableFuture<Result<String>> changeUsernameAsync(String username) {
        if (onlineAccounts == null) {
            return CompletableFuture.completedFuture(changeUsername(username));
        }

        Result<String> validation = new Result<>();
        User user = requireUser(validation);
        if (user == null) {
            return CompletableFuture.completedFuture(validation);
        }
        String requested = username == null ? "" : username.trim();
        if (user.getUsername().equals(requested)) {
            validation.appendToMessage("this is already your username");
            return CompletableFuture.completedFuture(validation);
        }
        if (!User.isUserNameValid(requested)) {
            validation.appendToMessage("incorrect username format");
            return CompletableFuture.completedFuture(validation);
        }

        String currentPasswordHash = user.getHashOfPassword();
        return onlineAccounts.updateProfile(
                user,
                requested,
                user.getNickname(),
                user.getEmail(),
                currentPasswordHash
        ).handle((profile, failure) -> completeServerEdit(
                user, profile, currentPasswordHash, failure,
                requested, "username changed"));
    }

    /** Server-authoritative nickname edit used by Phase 3 clients. */
    public CompletableFuture<Result<String>> changeNicknameAsync(String nickname) {
        if (onlineAccounts == null) {
            return CompletableFuture.completedFuture(changeNickname(nickname));
        }

        Result<String> validation = new Result<>();
        User user = requireUser(validation);
        if (user == null) {
            return CompletableFuture.completedFuture(validation);
        }
        String requested = nickname == null ? "" : nickname.trim();
        if (user.getNickname().equals(requested)) {
            validation.appendToMessage("this is already your nickname");
            return CompletableFuture.completedFuture(validation);
        }
        if (!User.isNickNameValid(requested)) {
            validation.appendToMessage("the nickname must be between 3 and 30 characters");
            return CompletableFuture.completedFuture(validation);
        }

        String currentPasswordHash = user.getHashOfPassword();
        return onlineAccounts.updateProfile(
                user,
                user.getUsername(),
                requested,
                user.getEmail(),
                currentPasswordHash
        ).handle((profile, failure) -> completeServerEdit(
                user, profile, currentPasswordHash, failure,
                requested, "nickname changed"));
    }

    /** Server-authoritative email edit used by Phase 3 clients. */
    public CompletableFuture<Result<String>> changeEmailAsync(String email) {
        if (onlineAccounts == null) {
            return CompletableFuture.completedFuture(changeEmail(email));
        }

        Result<String> validation = new Result<>();
        User user = requireUser(validation);
        if (user == null) {
            return CompletableFuture.completedFuture(validation);
        }
        String requested = email == null ? "" : email.trim();
        if (user.getEmail() != null && user.getEmail().equals(requested)) {
            validation.appendToMessage("this is already your email");
            return CompletableFuture.completedFuture(validation);
        }
        Result<String> invalidEmail = User.isEmailNameValid(requested);
        if (invalidEmail != null) {
            return CompletableFuture.completedFuture(invalidEmail);
        }

        String currentPasswordHash = user.getHashOfPassword();
        return onlineAccounts.updateProfile(
                user,
                user.getUsername(),
                user.getNickname(),
                requested,
                currentPasswordHash
        ).handle((profile, failure) -> completeServerEdit(
                user, profile, currentPasswordHash, failure,
                requested, "email changed"));
    }

    /** Server-authoritative password edit used by Phase 3 clients. */
    public CompletableFuture<Result<String>> changePasswordAsync(
            String newPassword,
            String oldPassword
    ) {
        if (onlineAccounts == null) {
            return CompletableFuture.completedFuture(
                    changePassword(newPassword, oldPassword));
        }

        Result<String> validation = new Result<>();
        User user = requireUser(validation);
        if (user == null) {
            return CompletableFuture.completedFuture(validation);
        }
        if (!passwordService.matches(oldPassword, user.getHashOfPassword())) {
            validation.appendToMessage("the old password is incorrect");
            return CompletableFuture.completedFuture(validation);
        }
        if (passwordService.matches(newPassword, user.getHashOfPassword())) {
            validation.appendToMessage("the new password is the same as the current one");
            return CompletableFuture.completedFuture(validation);
        }
        Result<String> weakPassword = User.isPasswordValid(newPassword);
        if (weakPassword != null) {
            return CompletableFuture.completedFuture(weakPassword);
        }

        String updatedPasswordHash = passwordService.store(newPassword);
        return onlineAccounts.updateProfile(
                user,
                user.getUsername(),
                user.getNickname(),
                user.getEmail(),
                updatedPasswordHash
        ).handle((profile, failure) -> completeServerEdit(
                user, profile, updatedPasswordHash, failure,
                user.getUsername(), "password changed"));
    }

    /** Handles {@code menu profile show-info}. */
    public Result<String> showInfo() {
        Result<String> result = new Result<>();
        User user = requireUser(result);

        if (user == null) {
            return result;
        }

        String info = "username: " + user.getUsername()
                + "\nnickname: " + user.getNickname()
                + "\nplayed games: " + user.getGamesPlayed()
                + "\ncoins: " + user.getCoins()
                + "\ndiamonds: " + user.getGems()
                + "\ncompleted levels: " + user.getCompletedLevelCount()
                + "\nhighest Mew Point: " + user.getHighestMewPoint();

        result.setStatus(true);
        result.setData(info);
        result.appendToMessage(info);

        return result;
    }

    private Result<String> completeServerEdit(
            User user,
            AccountProfile profile,
            String acceptedPasswordHash,
            Throwable failure,
            String data,
            String message
    ) {
        if (failure != null) {
            return failureResult(failure);
        }

        onlineAccounts.applyServerProfile(user, profile, acceptedPasswordHash);
        try {
            // The server has already accepted the edit. Persist the accepted
            // snapshot locally without triggering another UPDATE_PROFILE.
            userService.saveUsers();
        } catch (RuntimeException exception) {
            Result<String> result = success(new Result<>(), data, message);
            result.appendToMessage(" (server saved; local cache could not be written)");
            return result;
        }
        return success(new Result<>(), data, message);
    }

    private Result<String> failureResult(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        Result<String> result = new Result<>();
        String detail = cause == null ? null : cause.getMessage();
        result.appendToMessage(detail == null || detail.isBlank()
                ? "could not update profile on the server" : detail);
        return result;
    }

    private Result<String> success(Result<String> result, String data, String message) {
        result.setStatus(true);
        result.setData(data);
        result.appendToMessage(message);

        return result;
    }

    private User requireUser(Result<String> result) {
        User user = Store.getLoggedInUser();

        if (user == null) {
            result.appendToMessage("no user is logged in");
        }

        return user;
    }
}
