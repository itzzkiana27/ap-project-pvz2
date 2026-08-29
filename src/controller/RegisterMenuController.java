package controller;

import model.Result;
import model.Store;
import model.enums.Gender;
import model.enums.MenuName;
import model.config.ChapterCatalog;
import model.enums.PlantType;
import model.miniGame.GreenHouse;
import model.user.Collection;
import model.user.Settings;
import model.user.User;
import service.PasswordService;
import service.SecurityQuestionCatalog;
import service.UserService;
import service.online.OnlineAccountService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The registration flow: a validated {@code register} command produces a pending
 * account, which becomes a stored account only once its security question is
 * answered.
 */
public class RegisterMenuController {

    private final UserService userService;
    private final PasswordService passwordService;
    private final SecurityQuestionCatalog questionCatalog;
    private final OnlineAccountService onlineAccounts;

    public RegisterMenuController(
            UserService userService,
            PasswordService passwordService,
            SecurityQuestionCatalog questionCatalog
    ) {
        this(userService, passwordService, questionCatalog, null);
    }

    public RegisterMenuController(
            UserService userService,
            PasswordService passwordService,
            SecurityQuestionCatalog questionCatalog,
            OnlineAccountService onlineAccounts
    ) {
        this.userService = userService;
        this.passwordService = passwordService;
        this.questionCatalog = questionCatalog;
        this.onlineAccounts = onlineAccounts;
    }

    /** Handles the {@code register} command. Nothing is stored yet. */
    public Result<String> register(
            String username,
            String password,
            String repeatPassword,
            String nickname,
            String email,
            String gender
    ) {
        Result<String> invalid =
                validate(username, password, repeatPassword, nickname, email, gender);

        if (invalid != null) {
            return invalid;
        }

        Result<String> result = new Result<>();

        if (questionCatalog.isEmpty()) {
            result.appendToMessage("no security questions are configured");
            return result;
        }

        Store.getAuthFlow().setPendingRegistration(
                buildPendingUser(username, password, nickname, email, gender)
        );

        result.setStatus(true);
        result.setData(username);
        result.appendToMessage("pick one of these security questions:" + System.lineSeparator());
        result.appendToMessage(questionCatalog.render());

        return result;
    }

    /** Validates the first page and checks server-side username uniqueness. */
    public CompletableFuture<Result<String>> registerAsync(
            String username,
            String password,
            String repeatPassword,
            String nickname,
            String email,
            String gender
    ) {
        Result<String> prepared = register(
                username, password, repeatPassword, nickname, email, gender);
        if (!prepared.getStatus() || onlineAccounts == null) {
            return CompletableFuture.completedFuture(prepared);
        }
        return onlineAccounts.checkUsername(username).thenApply(availability -> {
            if (!availability.getStatus()) {
                Store.getAuthFlow().setPendingRegistration(null);
                return availability;
            }
            return prepared;
        });
    }

    /** Handles {@code pick question -q <n> -a <answer> -c <answer_confirm>}. */
    public Result<String> pickQuestion(int questionNumber, String answer, String answerConfirm) {
        Result<String> prepared = prepareQuestion(
                questionNumber, answer, answerConfirm);
        if (!prepared.getStatus()) {
            return prepared;
        }
        User pending = Store.getAuthFlow().getPendingRegistration();

        Result<String> stored = userService.addUser(pending);

        if (!stored.getStatus()) {
            return stored;
        }

        Store.getAuthFlow().setPendingRegistration(null);
        Store.setCurrentMenu(MenuName.LOGIN);

        Result<String> result = new Result<>();
        result.setStatus(true);
        result.setData(pending.getUsername());
        result.appendToMessage("your account has been created; you are now in the login menu");

        return result;
    }

    /** Server-backed version used by the LibGDX registration screen. */
    public CompletableFuture<Result<String>> pickQuestionAsync(
            int questionNumber,
            String answer,
            String answerConfirm
    ) {
        if (onlineAccounts == null) {
            return CompletableFuture.completedFuture(
                    pickQuestion(questionNumber, answer, answerConfirm));
        }
        Result<String> prepared = prepareQuestion(
                questionNumber, answer, answerConfirm);
        if (!prepared.getStatus()) {
            return CompletableFuture.completedFuture(prepared);
        }
        User pending = Store.getAuthFlow().getPendingRegistration();
        return onlineAccounts.register(pending).thenApply(result -> {
            if (result.getStatus()) {
                Store.getAuthFlow().setPendingRegistration(null);
                Store.setCurrentMenu(MenuName.LOGIN);
            }
            return result;
        });
    }

    private Result<String> prepareQuestion(
            int questionNumber,
            String answer,
            String answerConfirm
    ) {
        Result<String> result = new Result<>();
        User pending = Store.getAuthFlow().getPendingRegistration();
        if (pending == null) {
            result.appendToMessage(
                    "there is no registration waiting for a security question");
            return result;
        }
        if (!questionCatalog.isValidNumber(questionNumber)) {
            result.appendToMessage("choose one of the given questions");
            return result;
        }
        if (answer == null || answer.trim().isEmpty()) {
            result.appendToMessage("the answer should at least have 1 character");
            return result;
        }
        if (!answer.equals(answerConfirm)) {
            result.appendToMessage("the answer and its confirmation do not match");
            return result;
        }
        pending.setQuestion(questionCatalog.getQuestion(questionNumber));
        pending.setAnswerToQuestion(answer);
        ChapterCatalog.applyDefaultUnlocks(pending);
        result.setStatus(true);
        result.setData(pending.getUsername());
        return result;
    }

    /** @return a failed result describing the broken rule, or null when everything is valid */
    private Result<String> validate(
            String username,
            String password,
            String repeatPassword,
            String nickname,
            String email,
            String gender
    ) {
        Result<String> result = new Result<>();

        if (!User.isUserNameValid(username)) {
            result.appendToMessage("incorrect username format");
            return result;
        }

        Result<String> weakPassword = User.isPasswordValid(password);

        if (weakPassword != null) {
            return weakPassword;
        }

        if (!password.equals(repeatPassword)) {
            result.appendToMessage("the password and its confirmation do not match");
            return result;
        }

        if (!User.isNickNameValid(nickname)) {
            result.appendToMessage("the nickname must be between 3 and 30 characters");
            return result;
        }

        Result<String> invalidEmail = User.isEmailNameValid(email);

        if (invalidEmail != null) {
            return invalidEmail;
        }

        if (Gender.fromToken(gender) == null) {
            result.appendToMessage("gender must be male or female");
            return result;
        }

        return null;
    }

    private User buildPendingUser(
            String username,
            String password,
            String nickname,
            String email,
            String gender
    ) {
        Collection collection = new Collection();
        collection.purchasePlant(PlantType.SUNFLOWER);
        collection.purchasePlant(PlantType.PEASHOOTER);
        collection.purchasePlant(PlantType.WALL_NUT);
        return new User(
                username,
                passwordService.store(password),
                nickname,
                email,
                Gender.fromToken(gender).getToken(),
                0,
                0,
                collection,
                new ArrayList<PlantType>(),
                new Settings(),
                0,
                0,
                0,
                new GreenHouse(),
                null,
                null
        );
    }
    // in RegisterMenuController
    public List<String> getSecurityQuestions() {
        return questionCatalog.getQuestions();
    }
}
