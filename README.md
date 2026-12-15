<p align="center">
  <img alt="Bestia Behemoth" src=".github/logo.png" width="600">
</p>

<p align="center"><b>An open-source fantasy MMORPG built with Kotlin and Godot.</b></p>

<p align="center">
  <a href="LICENSE"><img alt="License: GPL v3" src="https://img.shields.io/github/license/tfelix/bestia-behemoth?style=flat-square"></a>
  <a href="https://kotlinlang.org"><img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-1.9-7F52FF?style=flat-square&logo=kotlin&logoColor=white"></a>
  <a href="https://spring.io/projects/spring-boot"><img alt="Spring Boot" src="https://img.shields.io/badge/Spring_Boot-3.4-6DB33F?style=flat-square&logo=springboot&logoColor=white"></a>
  <a href="https://godotengine.org"><img alt="Godot 4.7 (C#)" src="https://img.shields.io/badge/Godot-4.7_C%23-478CBF?style=flat-square&logo=godotengine&logoColor=white"></a>
  <a href="https://docs.bestia-game.net"><img alt="Documentation" src="https://img.shields.io/badge/docs-bestia--game.net-informational?style=flat-square"></a>
  <a href="https://github.com/tfelix/bestia-behemoth/commits/main"><img alt="Last commit" src="https://img.shields.io/github/last-commit/tfelix/bestia-behemoth?style=flat-square"></a>
  <a href="https://github.com/KotlinBy/awesome-kotlin"><img alt="Awesome Kotlin" src="https://kotlin.link/awesome-kotlin.svg"></a>
</p>

<p align="center">
  <a href="https://docs.bestia-game.net">Documentation</a> ·
  <a href="#getting-started">Getting started</a> ·
  <a href="#contributing">Contributing</a> ·
  <a href="https://discord.gg/CJu9xjWy27">Discord</a> ·
  <a href="THIRD-PARTY.md">Credits</a>
</p>

<p align="center">
  <img alt="Concept art: adventurers before a wandering behemoth, a Rift warden in a violet storm, and a map of the world" src=".github/artwork/banner.jpg" width="100%">
</p>

> [!NOTE]
> **Pre-alpha.** The server and client are under heavy development, there is no public server and no stable
> build yet. This repository is for people who want to read, run or help build it.

<!-- TODO: add an in-game screenshot or short GIF here, e.g. <p align="center"><img src=".github/screenshot.png" width="800"></p> -->

## 🌍 A world torn apart

In the aftermath of the **Rift**, a cataclysmic event that merged realities and unleashed uncontrolled magic,
survivors emerge into a harsh new world. **Bestia** is a living ecosystem where your choices ripple across vast
procedurally generated landscapes spanning thousands of square kilometers. Inspired by
[Ragnarök Online](https://en.wikipedia.org/wiki/Ragnarok_Online) and
[Pokémon](https://en.wikipedia.org/wiki/Pok%C3%A9mon).

Bestia embraces emergent gameplay where player actions shape the world's destiny. Choose your path:

- **Builders** who reconstruct civilization from the ruins
- **Adventurers** exploring dangerous, magic-warped territories
- **Survivors** forging alliances in a world where cooperation means survival
- **Faction leaders** deciding whether to hasten the world's transformation or preserve what remains

The world evolves with the collective decisions of its players.

<p align="center">
  <img alt="Concept art: a market street at dusk" src=".github/artwork/town-market.jpg" width="32%">
  <img alt="Concept art: a bestia compendium on parchment" src=".github/artwork/compendium.jpg" width="32%">
  <img alt="Concept art: a silver stag in moonlight" src=".github/artwork/silver-stag.jpg" width="32%">
</p>

## 🧱 What is in this repository

A monorepo with everything the game needs, from server to client to world generator:

| Part | What it is |
|---|---|
| [`servers/zone-server`](servers/zone-server) | The game world: Netty socket, ECS game loop, owns the Valkey bus |
| [`servers/login-server`](servers/login-server) | Accounts, authentication and the handoff to a zone |
| [`servers/api-server`](servers/api-server) | JSON API for the web client; serves the map to the client |
| [`libs/protocol`](libs/protocol) | The protobuf wire protocol between client and servers |
| [`libs/bus`](libs/bus), [`libs/shared`](libs/shared) | Inter-server communication and code shared by the servers |
| [`libs/worldgen`](libs/worldgen) | Procedural world generator |
| [`clients/godot`](clients/godot) | The game client, built with Godot (.NET) |
| [`clients/web`](clients/web) | Installable web app (SvelteKit) to look in on your characters |
| [`website`](website) | The public website and blog |
| [`bestiarium`](bestiarium) | Rules engine of the Bestiarium card game (Rust) |
| [`deploy`](deploy) | Dockerfile, Compose files and the Prometheus/Grafana setup |
| [`tools`](tools) | Load test and asset scripts |

**Built with:** Kotlin, Spring Boot, Netty, Protocol Buffers, Valkey, MariaDB, Godot (C#), SvelteKit.

## 🚀 Getting started

The [Quickstart guide](https://docs.bestia-game.net/docs/quickstart/) walks through the whole local setup step by
step: prerequisites, signing in the first time, the web client, ports, resetting the world and the usual
problems. The short version follows.

You need JDK 25, Docker, and for the client the [Godot 4.7 .NET build](https://godotengine.org/download) with the
matching .NET SDK. Start the servers in this order, each in its own terminal (every `bootRun` brings up its own
MariaDB through Docker Compose, and the zone's also brings up Valkey, which the other two need):

```bash
./gradlew :zone-server:bootRun
./gradlew :login-server:bootRun
./gradlew :api-server:bootRun
```

Your own settings and secrets for the `api-server` go into `~/.bestia/api-server.yml`, which only the dev profile
reads. For example, to turn bug reports into issues of a private repo:

```yaml
bug-reports:
  github:
    repo: owner/name
    token: github_pat_...
```

Then build the client once and open it in Godot:

```bash
dotnet build "clients/godot/src/Bestia Behemoth Client.csproj"
```

Open `clients/godot/src/project.godot` in the editor. Setup details are in the
[client README](clients/godot/README.md), the web app is described in the
[web client README](clients/web/README.md), and tests are covered in [CONTRIBUTING.md](CONTRIBUTING.md).

## 📚 Documentation

Game mechanics, server architecture and API references live at [docs.bestia-game.net](https://docs.bestia-game.net).

## 🤝 Contributing

Contributions of every size are welcome:

- **🧪 Tests**: a lot of the codebase needs more coverage, which makes a good first contribution
- **🔧 Bug fixes**: help us squash issues and improve stability
- **✨ Features**: new gameplay mechanics and systems
- **📖 Documentation**: help others understand the architecture

Read [CONTRIBUTING.md](CONTRIBUTING.md) first, and the design guidelines in the
[documentation](https://docs.bestia-game.net) before changing gameplay, so that new features fit the game's
philosophy.

## 📜 License

Everything in this repository (server, client, world generator and tooling) is licensed under the
[GNU General Public License v3.0](LICENSE). Third-party work this project builds on, and the licences it arrives
under, is listed in [THIRD-PARTY.md](THIRD-PARTY.md).

---

> *"In a world remade by chaos, only the bold will write the next chapter."*
