package controller;

import model.Result;
import model.events.DomainEventBus;
import model.Store;
import model.enums.MenuName;
import model.inGame.plant.PlantRepository;
import model.inGame.zombie.ZombieRepository;
import model.inGame.zombie.ZombieRegistry;
import repository.JsonUserRepository;
import repository.UserRepository;
import service.PasswordService;
import service.QuestCatalog;
import service.QuestRewardService;
import service.QuestService;
import model.sim.board.DefaultPlantSpecSource;
import model.sim.zombie.DefaultZombieSpecSource;
import model.sim.zombie.ZombieSpecSource;
import service.DomainEventPublisher;
import service.GameConclusionService;
import service.RewardService;
import util.SeededRandomSource;
import model.sim.board.PlantSpecSource;
import network.client.AccountClient;
import network.client.ClientConfig;
import network.client.GameClient;
import network.client.MatchmakingClient;
import network.client.NetworkMatchClient;
import service.GreenhouseBoostService;
import service.LeaderboardService;
import service.NewsService;
import service.SecurityQuestionCatalog;
import service.ScoredGameService;
import service.Sha256PasswordService;
import service.UserService;
import service.online.OnlineAccountService;
import model.inGame.plant.PlantRegistry;
import java.time.Clock;

public class App {
    private final PlantRepository plantRepository;
    private final ZombieRepository zombieRepository;
    private final CollectionMenuController collectionController;
    private final UserService userService;
    private final MenuController menuController;
    private final PasswordService passwordService;
    private final SecurityQuestionCatalog questionCatalog;
    private final RegisterMenuController registerController;
    private final LoginMenuController loginController;
    private final MainMenuController mainController;
    private final GameMenuController gameController;
    private final GreenhouseController greenhouseController;
    private final ShopController shopController;
    private final SettingsMenuController settingsController;
    private final NewsMenuController newsController;
    private final ProfileMenuController profileController;
    private final NewsService newsService;
    private final GreenhouseBoostService greenhouseBoostService;
    private final PlantSelectionController plantSelectionController;
    private final PlantSpecSource plantSpecSource;
    private final ZombieSpecSource zombieSpecSource;
    private final RewardService rewardService;
    private final GameConclusionService conclusionService;
    private final DomainEventBus domainEventBus;
    private final DomainEventPublisher domainEvents;
    private final QuestCatalog questCatalog;
    private final QuestService questService;
    private final TravelMenuController travelController;
    private final MiniGameController miniGameController;
    private final LeaderboardService leaderboardService;
    private final ScoredGameService scoredGameService;
    private final ScoredGameController scoredGameController;
    private final GameClient networkClient;
    private final AccountClient accountClient;
    private final OnlineAccountService onlineAccountService;
    private final MatchmakingClient matchmakingClient;
    private final NetworkMatchClient networkMatchClient;

    public App() {
        this(
                new JsonUserRepository(),
                Clock.systemDefaultZone(),
                new GameClient(ClientConfig.defaults())
        );
    }

    public App(UserRepository userRepository, Clock clock) {
        this(userRepository, clock, new GameClient(ClientConfig.defaults()));
    }

    @SuppressWarnings("PMD.ExcessiveMethodLength")
    public App(UserRepository userRepository, Clock clock, GameClient networkClient) {
        plantRepository = PlantRegistry.getDefault();
        zombieRepository = ZombieRegistry.getDefault();

        loadQuietly(plantRepository::load, "plant");
        loadQuietly(zombieRepository::load, "zombie");

        userService = new UserService(userRepository, clock);
        domainEventBus = new DomainEventBus();
        domainEvents = new DomainEventPublisher(domainEventBus, userService);
        questCatalog = QuestCatalog.fromFile(QuestCatalog.DEFAULT_PATH);
        questService = new QuestService(
                questCatalog,
                new QuestRewardService(plantRepository, new SeededRandomSource()),
                userService
        );
        domainEventBus.subscribe(questService);
        collectionController =
                new CollectionMenuController(plantRepository, zombieRepository, userService);
        menuController = new MenuController(userService);
        passwordService = new Sha256PasswordService();
        this.networkClient = networkClient;
        accountClient = new AccountClient(networkClient);
        matchmakingClient = new MatchmakingClient(networkClient, accountClient);
        networkMatchClient = new NetworkMatchClient(networkClient, accountClient);
        onlineAccountService = new OnlineAccountService(accountClient, passwordService);
        userService.setRemoteSynchronizer(user -> onlineAccountService.sync(user)
                .exceptionally(failure -> {
                    System.out.println("server profile sync failed: " + failure.getMessage());
                    return null;
                }));
        questionCatalog = SecurityQuestionCatalog.fromFile(SecurityQuestionCatalog.DEFAULT_PATH);
        registerController =
                new RegisterMenuController(
                        userService,
                        passwordService,
                        questionCatalog,
                        onlineAccountService
                );
        loginController = new LoginMenuController(
                userService, passwordService, onlineAccountService);
        leaderboardService = new LeaderboardService(userService);
        scoredGameService = new ScoredGameService(userService, clock);
        scoredGameController = new ScoredGameController(scoredGameService);
        mainController = new MainMenuController(
                userService, leaderboardService, accountClient);
        gameController = new GameMenuController(userService, leaderboardService);
        newsService = new NewsService(userService);
        miniGameController = new MiniGameController(domainEvents, userService, newsService);
        travelController = new TravelMenuController(questService, miniGameController);
        greenhouseController = new GreenhouseController(
                plantRepository, userService, new SeededRandomSource()
        );
        shopController = new ShopController(
                plantRepository, userService, new SeededRandomSource(), domainEvents
        );
        settingsController = new SettingsMenuController(userService);
        newsController = new NewsMenuController(userService);
        profileController = new ProfileMenuController(
                userService, passwordService, onlineAccountService);
        greenhouseBoostService = new GreenhouseBoostService(userService);
        plantSpecSource = new DefaultPlantSpecSource(plantRepository);
        zombieSpecSource = new DefaultZombieSpecSource(zombieRepository);
        rewardService = new RewardService(userService, new SeededRandomSource());
        conclusionService = new GameConclusionService(userService, newsService);
        plantSelectionController = new PlantSelectionController(
                plantRepository, userService, new SeededRandomSource(), domainEvents);
        plantSelectionController.setZombieSpecSource(zombieSpecSource);
    }

    /**
     * Loads a data source without letting a malformed file abort start-up. A
     * failure leaves the registry empty and the menus usable; the collection
     * detail commands then report no data until the source is corrected.
     */
    private void loadQuietly(Runnable load, String label) {
        try {
            load.run();
        } catch (RuntimeException exception) {
            System.out.println("warning: could not load " + label
                    + " data (" + exception.getMessage() + ")");
        }
    }

    /** Restores saved accounts and arranges for progress to be flushed on exit. */
    public Result<Integer> start() {
        Result<Integer> loaded = userService.loadUsers();

        // Local data is a temporary gameplay cache; authentication belongs to the server.
        Store.setLoggedInUser(null);
        Store.setCurrentMenu(MenuName.REGISTER);
        networkClient.connectAsync().exceptionally(failure -> {
            System.out.println("network server unavailable: " + failure.getMessage());
            return null;
        });

        Runtime.getRuntime().addShutdownHook(new Thread(userService::shutdown));

        return loaded;
    }

    public Result<String> shutdown() {
        networkClient.close();
        return userService.shutdown();
    }

    public UserService getUserService() {
        return userService;
    }

    public MenuController getMenuController() {
        return menuController;
    }

    public RegisterMenuController getRegisterController() {
        return registerController;
    }

    public LoginMenuController getLoginController() {
        return loginController;
    }

    public CollectionMenuController getCollectionController() {
        return collectionController;
    }

    public MainMenuController getMainController() {
        return mainController;
    }

    public GameMenuController getGameController() {
        return gameController;
    }

    public TravelMenuController getTravelController() {
        return travelController;
    }

    public MiniGameController getMiniGameController() {
        return miniGameController;
    }

    public ShopController getShopController() {
        return shopController;
    }

    public GreenhouseController getGreenhouseController() {
        return greenhouseController;
    }

    public SettingsMenuController getSettingsController() {
        return settingsController;
    }

    public NewsMenuController getNewsController() {
        return newsController;
    }

    public ProfileMenuController getProfileController() {
        return profileController;
    }

    public PlantSelectionController getPlantSelectionController() {
        return plantSelectionController;
    }

    public PlantSpecSource getPlantSpecSource() {
        return plantSpecSource;
    }

    public RewardService getRewardService() {
        return rewardService;
    }

    public GameConclusionService getConclusionService() {
        return conclusionService;
    }

    public DomainEventPublisher getDomainEvents() {
        return domainEvents;
    }

    public ScoredGameController getScoredGameController() {
        return scoredGameController;
    }

    public GameClient getNetworkClient() {
        return networkClient;
    }

    public AccountClient getAccountClient() {
        return accountClient;
    }

    public MatchmakingClient getMatchmakingClient() {
        return matchmakingClient;
    }

    public NetworkMatchClient getNetworkMatchClient() {
        return networkMatchClient;
    }

}
