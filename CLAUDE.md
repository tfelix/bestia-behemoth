# bestia-behemoth

Kotlin/Spring Boot MMORPG monorepo. Folders are grouped by kind; Gradle project names stay flat
(`:zone-server`, not `:servers:zone-server`), mapped in `settings.gradle`:

- `servers/`: `login-server` (auth), `zone-server` (game world, Netty socket + ECS), `api-server`
- `libs/`: `protocol` (protobuf wire format, `:protocol`), `shared`, `bus`, `worldgen`
- `clients/`: `godot` (Godot/C# game client), `web` (SvelteKit web client)
- `deploy/` (Dockerfile, Compose, Prometheus/Grafana), `tools/` (`loadtest`, asset scripts), `website/`, `assets/`

The servers talk to the Godot client over protobuf (`libs/protocol`). No shared DB between servers.
Shared code between servers, mostly login and inter-server communication related lives in `libs/shared`.
The web client (`clients/web/`, SvelteKit, npm) talks JSON to `api-server`, which also serves the game
client's map and asks the zone over the Valkey bus in `libs/bus` (the zone owns Valkey: `servers/zone-server/compose.yaml`).
The login server kicks players over the same bus. The zone runs no web server: it listens on its game socket and a
loopback metrics port only.

`bestiarium/` is a Rust workspace (crates in `bestiarium/crates/`), the rules engine of a card game idea. It is not
in the Gradle build: run `cargo test --workspace` in that directory. Its README lists the game's own terms. Only
`bestiarium/jvm` (`:bestiarium-jvm`) is a Gradle module: it runs the crate's WebAssembly modules on the JVM.

For message flow, protobuf/envelope routing, the ECS game loop, or the login↔zone
handoff, read `.claude/skills/architecture/SKILL.md` first instead of re-deriving it.

## Content ids

New items, recipes and similar content take the next increasing id, appended at the end of their file. Never
reserve an id block for a feature or a generator. If a block or gap exists, close it and renumber whatever
depends on it, client artwork included (`clients/godot/src/Game/*/DB/<id>_*.tres`, icons named by id). Recipe ids
are stored in the database (known recipes, station queues, etching jobs), so a renumber needs a dev DB prune, not
compat code.

## Running tests

`./gradlew :zone-server:test` runs the zone's whole suite, ~20 minutes. It compiles `worldgen` but does not run its
tests. While iterating, run the classes you touch with `--tests`, or one part of the suite with
`-PtestPart=cluster|scenarios|rest`, the same parts CI runs side by side. Every `@SpringBootTest` class runs in
`scenarios`, wherever it lives, so that one JVM starts the shared zone once. For the whole suite,
`./gradlew --configuration-cache --parallel :zone-server:testInParts` runs the three parts at the same time in
three JVMs: ~8 minutes, but some 12 GB of memory.

Run `./gradlew :worldgen:test` only when the change touches `libs/worldgen/`, a `Stage`, a params class,
or worldgen configuration (`worldgen.*` in an `application.yml`). It takes ~5 minutes and uses most of
the machine: four test classes run at once on a 6 GB heap. Run it as a separate invocation,
never together with `:zone-server:test` in one command, and never while another Gradle command is
running — the worldgen test executor runs out of memory under that load and reports the crash
against unrelated tests. A test that needs a generated world asks `TestWorlds.get(...)` rather than
calling `StandardWorld.build`; `.claude/skills/worldgen/SKILL.md` says why and when not to.

`./gradlew :bus:test` and `:api-server:test` need Docker (Testcontainers runs Valkey and MariaDB).
`./gradlew webClientCheck` type-checks and unit-tests the web client; it needs Node 22+. After
changing a REST DTO, regenerate the app's types: `:api-server:test --tests
net.bestia.api.OpenApiDocumentTest`, then `npm run gen:api` in `clients/web/`.

Anything that fans out to every module (`./gradlew test`, `check`, `build`, or a bare `./gradlew`
task at the root) includes the full worldgen suite. Use it before handing work over, not while
iterating.
