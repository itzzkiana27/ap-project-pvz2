# Plants vs. Zombies 2

A graphical, Java-based desktop game inspired by **Plants vs. Zombies 2**, developed as a team project for the Advanced Programming course at Sharif University of Technology.

The project recreates the core gameplay experience and expands it with several game systems, plant and zombie variants, and minigames.

## Features

- **Adventure mode** with the core plant-versus-zombie gameplay loop
- **Plant collection** and **greenhouse** systems
- **In-game shop** for purchasing items and upgrades
- **Quests** and a **leaderboard**
- **Three minigames** included in the Phase 1 scope
- Additional plant and zombie implementations, including the canonical blue-row content

Boss fights are outside the current Phase 1 scope.

## Screenshots

### Account Registration
![Registration screen](registration.png)

### Adventure Gameplay — Big Wave Beach
![Big Wave Beach gameplay showing the battlefield, plant selection, and wave progress](platform.png)

### News and Updates
![In-game news and newly unlocked zombie notifications](news-updates.png)

### Mini-Game Vault
![Travel Log mini-game vault showing available and locked mini-games](minigame.png)


## Tech stack

- **Java 21**
- **LibGDX 1.14.2** for the game framework and desktop graphics
- **Gradle** for build and dependency management
- **Gson** for JSON handling
- **JUnit 5** for testing
- **Checkstyle** and **PMD** for code-quality checks

## Getting started

### Prerequisites

- JDK 21
- Git

The project includes the Gradle wrapper, so a separate Gradle installation is not required.

### Clone the repository

```bash
git clone https://github.com/itzzkiana27/ap-project-pvz2.git
cd ap-project-pvz2
```

### Run the game

On macOS, Linux, or Windows:

```bash
./gradlew run
```

On Windows Command Prompt, use:

```bat
gradlew.bat run
```

### Build and run checks

```bash
./gradlew clean test checkstyleMain checkstyleTest pmdMain pmdTest build
```

## Project documentation

- [Phase 1 reviewer guide](docs/phase1-audit/reviewer-guide.md)
- [Bonus feature scope](docs/phase1-audit/bonus-scope.md)
- [UML source](UML.puml)
- [UML diagram](docs/uml/final.png)

## Team and contribution

This was an officially collaborative course project developed by:

- Amirreza SeyedHossaini
- Setareh Frozan
- **Kiana Amani**

I contributed the majority of the codebase while collaborating with the rest of the team. The project involved implementing and integrating the game's systems into a single graphical application.

## Notes

This repository is a personal portfolio mirror of the team project. The original course project was developed collaboratively; contributions are described here to make individual work clear without presenting the project as a solo effort.
