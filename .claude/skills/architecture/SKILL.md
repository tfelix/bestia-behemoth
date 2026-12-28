---
name: architecture
description: Explains the bestia-behemoth server architecture — protobuf message contracts (libs/protocol), the Envelope wire format, Netty socket handling, message dispatch/handlers, the ECS (entity/component/system) game loop with parallel "wave" scheduling, the login-server↔zone-server JWT handoff, and the AI module. Read this BEFORE investigating "how does message X travel from client to server", "where does system Y live", "how do I add a new message type", or any other cross-cutting networking/ECS question — it gives file:line pointers so the answer doesn't have to be re-derived from scratch. Triggers on: protobuf, .proto, Envelope, CMSG, SMSG, Netty, socket server, zone-server, login-server, ECS, ecs/core, entity component system, message handler, JWT auth, libs/protocol, ChannelRegistry, World tick, gen-protobuf.
---

# bestia-behemoth server architecture

Kotlin/Spring Boot monorepo MMORPG. A Godot/C# client talks to two independent JVM
services over a hand-rolled binary protobuf protocol: **login-server** (stateless REST
auth) and **zone-server** (the actual game world, Netty socket + custom ECS tick loop).
There is no shared database between the two servers — only a signed JWT.

Official game-design docs (not much server-internals depth) live at
https://docs.bestia-game.net/docs/, source at github.com/tfelix/bestia-docs. For
architecture questions, this file and the source are more authoritative than the docs site.

## Repo layout

| Module | Role |
|---|---|
| `clients/godot` | Godot game client (C#) |
| `libs/protocol` (`:protocol`) | protobuf message contracts — the wire format shared by client & server |
| `servers/login-server` | Spring Boot REST auth service, issues JWTs |
| `libs/shared` | small Kotlin types shared by both servers: `Role`/`Authority` (`libs/shared/src/main/kotlin/net/bestia/account/`). **Not** shared DB entities — each server defines its own JPA `Account` |
| `servers/zone-server` | Spring Boot game server: Netty TCP socket, message dispatch, ECS game loop, AI |
| `libs/bus` | the Valkey bus between zone and api-server: contract (`net.bestia.bus.contract`), framing, Lettuce transport. Not a Spring app |
| `servers/api-server` | Spring Boot REST (JSON) + WebSocket for the web client; asks the zone over the bus, never reads its DB |
| `clients/web` | SvelteKit PWA (npm, root Gradle tasks `webClientCheck`/`webClientBuild`), not a Gradle subproject |

Gradle multi-module build (`settings.gradle`); each server is its own Spring Boot app
with its own `application.yml`. Folders are grouped (`servers/`, `libs/`, `clients/`), project names stay flat
(`:zone-server`, `:protocol`), mapped in `settings.gradle`.

## Message contracts: libs/protocol

`libs/protocol/src/main/proto/` is the single source of truth for the wire protocol:

- `envelope.proto` defines one `Envelope` message with a big `oneof`, importing every
  leaf message. Field numbers are grouped into manually-maintained ranges per domain
  (`SYSTEM & ACCOUNT 100`, `MAP 200`, `INVENTORY 300`, `MASTER & BESTIA 400`,
  `ENTITY & COMPONENTS 500`) — when adding a message, follow the existing range. Tags 3 and 4
  are `state_batch` and `damage_entity`, the most frequent messages. **Entity component state is
  not an Envelope field**: each component message is a field of `ComponentDelta`
  (`messages/entity/state_batch_smsg.proto`) and has no `entity_id`; one `StateBatchSMSG` per
  account per tick carries `EntityUpdate { entity_id; components; vanish }` for every entity.
- `messages/` is organized by domain: `component/`, `entity/`, `inventory/`, `master/`,
  `system/`, plus loose files (`account.proto`, `entity.proto`, `vec3.proto`).
- Naming convention: client→server messages end `*_cmsg.proto` → generated
  `*CMSG` (e.g. `messages/entity/attack_entity_cmsg.proto` → `AttackEntityCMSG`).
  Server→client messages end `*_smsg.proto` → `*SMSG`. Bidirectional/shared messages
  have no suffix (`messages/master/master.proto` → `Master`, `messages/system/ping.proto` →
  `Ping`/`Pong`).

**Codegen is two separate pipelines that both must run after editing a `.proto`:**
- Kotlin (package `net.bestia.protocol`): automatic via the Gradle `com.google.protobuf`
  plugin — regenerated on build into `libs/protocol/build/generated/source/proto/...`.
- C# (clients/godot, namespace `Protocol`): **manual** — see the [gen-protobuf](../gen-protobuf/SKILL.md) skill.
  Run `./gradlew :protocol:genCSharp`: the same Gradle protoc writes the C# and syncs it into
  `clients/godot/src/Protocol/`. The generated C# is committed to the repo — always
  regenerate and commit it together with the `.proto` change.

## Wire routing: Netty → Envelope → CMSG → handler

zone-server owns a raw TCP socket (not WebSocket) via Netty, listening on
`socket.ip-address`/`socket.port` (`127.0.0.1:8090` in dev,
`servers/zone-server/src/main/resources/application.yml`).

Pipeline, built in `servers/zone-server/src/main/kotlin/net/bestia/zone/socket/SocketServer.kt`
(one `ClientMessageHandler` instance per connection):

```
SlowConsumerGuard                   (drops a client that stops reading)
  → IdleStateHandler                (30 s silence → ClientMessageHandler closes with IDLE_TIMEOUT)
  → SslHandler                      (only with `socket.tls-certificate`/`tls-key`, see `socket/SocketTls.kt`)
  → LengthFieldBasedFrameDecoder (4-byte length prefix, 1 MB max frame)
  → ProtobufDecoder(EnvelopeProto.Envelope)
  → BigEndianLengthFieldPrepender   (outbound: serialises the Envelope straight into the
                                     socket buffer behind its length prefix)
  → ClientMessageHandler
```

Inbound flow:

1. `ClientMessageHandler.channelRead0` (`socket/ClientMessageHandler.kt`) — if the
   channel isn't authenticated yet, routes to `authenticateChannel`; otherwise wraps
   the raw `Envelope` in `MessageEnvelopeReceivedEvent(this, accountId, msg)` and
   publishes it as a Spring `ApplicationEvent`.
2. `BnetMessageProcessorAdapter.handleMessageEnvelopeReceived`
   (`message/BnetMessageProcessorAdapter.kt`), an `@EventListener`, looks up the handler for
   `envelope.messageCase` and reads the raw protobuf into an internal `CMSG` object with the
   handler's `WireDecoder` (`message/WireDecoder.kt`). Unmatched envelopes throw
   `UnknownBnetMessageException`, which closes the connection with `UNKNOWN_MESSAGE`. The adapter
   refuses to start when a case a client sends has no
   handler (`inboundCases()`: every case except `AUTHENTICATION`, those whose message type ends in
   `SMSG`, and a short list the server sends under another name).
3. `InMessageProcessor.submit()` (`message/InMessageProcessor.kt`) finds the one handler for
   `msg::class` among every Spring-injected `IncomingMessageHandler<*>` bean — dispatch is by
   Kotlin class, not a string/int tag — and puts the message into the sender's `AccountInbox`
   (`message/AccountInbox.kt`): one mailbox per account, run strictly in order. A
   `TickMessageHandler` runs on the tick thread and gets the `World` as a parameter; an
   `IoMessageHandler` runs on an IO thread, for handlers that touch the database, and a
   `SlowIoMessageHandler` on a pool of its own, for rare work that may take seconds (a login).
   Netty threads only decode. Connection events go through the same inbox (`onSessionChange`) and
   are never refused. Otherwise a full inbox or a failing handler closes the connection. An account
   with too many unfinished database jobs (`message/AccountBacklog.kt`) starts no further message. See
   `control/net/SelectEntityHandler.kt` for the pattern to follow when
   adding a handler.

Outbound flow: an `SMSG` implementation (`message/SMSG.kt`) provides
`toBnetEnvelope(): EnvelopeProto.Envelope`; `OutMessageProcessor` /
`OutMessageHandler` route it to `ChannelRegistry` (`socket/ChannelRegistry.kt`), which looks up
the Netty `Channel` by `accountId`. A send made on the tick thread is first collected in
`message/TickOutbox.kt` and leaves as one batch (one flush) per account when the tick ends; a
send from any other thread goes out at once. `AsyncJobExecutor` carries database work only.
Entity state is different: an `EntitySMSG` implements
`writeTo(update)` instead, and `ZoneEngine` puts each sync's changes into one `StateBatchSMSG`
per account (`message/StateBatchSMSG.kt`). An `EntityUpdate` shared by many accounts is serialised
once and spliced into each batch (`EnvelopeFraming.frame(alloc, batch)`).

`ChannelRegistry` (accountId → Netty `Channel`) and
`ConnectionInfoService` (`session/ConnectionInfoService.kt`, accountId → `Session`
sealed class tracking the selected master/owned player entities/active entity) are the
two session maps — there is no single unified `Session` object.

## Adding a new message type end-to-end

Every step below, worked through once already for a real feature: `ActivateSkillCMSG`
/ `ActivateSkillHandler` (`servers/zone-server/.../casting/net/`), added for
player-triggered skill activation, plus an SMSG example such as `DamageEntitySMSG`.
Use those files as a template instead of re-deriving the shape from scratch.

1. **Proto**: new file under `libs/protocol/src/main/proto/messages/<domain>/`
   (`*_cmsg.proto` / `*_smsg.proto`), then wire it into `envelope.proto`: an `import`
   line plus a field in the `oneof` inside the correct numbered range (see above).
   Field numbers per range are hand-assigned sequentially — take the highest existing
   number in that block + 1, don't reuse or leave gaps.
2. **Kotlin CMSG** (incoming): `data class XyzCMSG(override val playerId: Long, ...) : CMSG`
   with `companion object fun fromBnet(accountId: Long, proto: XyzCmsgProto.XyzCMSG): XyzCMSG`.
   Template: `battle/net/AttackEntityCMSG.kt`. CMSGs and handlers go into the slice's `net` package.
3. **Handler**: `@Component class XyzHandler(...) : TickMessageHandler<XyzCMSG>` with
   `override val wire = decoder(MessageCase.XYZ) { accountId, envelope -> XyzCMSG.fromBnet(accountId, envelope.xyz) }`
   and `handle(world, msg)` — the decoder is the handler's registration for its envelope case,
   and the handler is auto-discovered by
   `InMessageProcessor` through Spring's injected `List<IncomingMessageHandler<*>>`, no
   manual registry entry needed. Implement `IoMessageHandler<XyzCMSG>` instead as soon as anything
   it calls reaches the database; `TickMessageHandlerTest` and `TickSqlGuard` catch a tick handler
   that does. **Resolve the acting entity via
   `ConnectionInfoService.getActiveEntityId(msg.playerId)`**, never a client-supplied
   entity ID — this is the pattern used by every handler that acts "on behalf of
   whichever entity is currently selected" (`GetSkillsHandler`, `ChatHandler`,
   `UseItemHandler`, `MoveActiveEntityHandler`, ...); it already resolves
   master-vs-owned-bestia and needs no separate ownership check.
4. **Kotlin SMSG** (outgoing), if a reply/broadcast is needed: `data class XyzSMSG(...) : SMSG`
   implementing `toBnetEnvelope()`. Two templates depending on shape: a one-off
   broadcast event (`battle/damage/DamageEntitySMSG.kt`, sent via
   `OutMessageProcessor.sendToObserversOf(world, entityId, msg)` to the same audience as the
   entity's component state, `aoi/EntityAudience.kt`), or persistent entity-state
   sync (`battle/ecs/status/SkillPointsComponentSMSG.kt`'s owning component implements `Dirtyable` +
   `toEntityMessage()` and is auto-pushed on change — only use this shape for actual
   entity state, not one-off events). A state message is an `EntitySMSG` that implements
   `writeTo(update)` and gets a field in `ComponentDelta`, not in `Envelope`.
5. **C# client wrappers**: outgoing message is an `ICMSG` subclass under
   `clients/godot/src/Bnet/Message/<Domain>/XyzCMSG.cs` (template:
   `Message/Entity/AttackEntityCMSG.cs`) implementing `ToEnvelope()`. Incoming message
   is an `EntitySMSG`/`ISMSG` subclass (template: `Message/Entity/DamageEntitySMSG.cs`)
   with a static `FromProto(...)`, plus one entry in `Bnet/Message/EnvelopeDecoder.cs`.
   `EnvelopeDecoderTest` fails for a server case with no entry; one the client deliberately
   ignores goes into `EnvelopeCases.NotUsedYet`. A component wrapper instead takes
   `FromProto(entityId, proto)` and gets a `case` in `Message/Entity/StateBatchMessages.cs`.
   Give a new CMSG `[Godot.GlobalClass]` so GDScript can name it, and a static sender in the
   requests class of its area (`Game/UI/Guild/guild_requests.gd`, `Game/Item/item_requests.gd`, ...)
   that builds it and calls `ConnectionManager.send(msg)`. A window receives a message with
   `ConnectionManager.on(XyzSMSG).connect(...)`; subscribing to a base class (`EntitySMSG`,
   `PartySMSG`) receives every subclass, so a new message needs no change in the ConnectionManager.
6. **Regenerate + build**: run `./gradlew :protocol:genCSharp` to regenerate the C# proto classes and
   commit them with the `.proto` change. The Kotlin side
   regenerates automatically on the next Gradle build, no manual step.

## zone-server code layout: slices

One top-level package per feature (`battle`, `item`, `party`, ...) or piece of shared machinery
(`message`, `persistence`, `engine`, ...). Inside a slice, `<slice>.ecs` holds components and systems,
`<slice>.net` the CMSGs, handlers and chat commands, and `<slice>.persistence` the JPA entities,
repositories and persisters. The slices form a stack: a slice may only depend on slices below it.
`FeatureSliceRulesTest` holds the order and fails on any dependency that points up. When a lower slice
needs a higher one, add a port: an interface in the lower slice that the higher one implements. The
order and the reasons are in bestia-docs, `server/architecture.md`, section "Code layout".

## zone-server ECS (game loop)

The hand-rolled ECS (no external ECS library) is the kernel in `servers/zone-server/.../ecs/core/`; components
and systems live in each slice's `ecs` package:

- **`ecs/core/`** — the engine itself. Gameplay code sees the `World` interface (`ecs/core/World.kt`:
  entities, components, queries); `EcsWorld` implements it and adds the engine side (tick, thread
  binding, listeners) for `ZoneEngine`, boot runners and tests. Around it: `ComponentStore`
  (sparse set, one per concrete component class — there are no archetypes), `SystemScheduler`
  ("wave" scheduling from declared read/write component sets), `EntityRegistry`. Spring wiring is `engine/EcsConfiguration.kt`, which builds the
  `World` empty and registers every `System` bean once all singletons exist, so any service may inject
  the `World` or `WorldView`; `engine/ZoneEngine.kt` runs the tick (thread `zone-tick`).
- Game logic implements `ecs/core/System.kt` — `update(world, deltaTime)` plus a `schedule`
  (`EveryTick` / `EveryTicks(n)` / `EverySeconds(s)`) and `reads`/`writes` sets — and registers
  as a Spring `@Component` with a `phase` (`ecs/core/Phase.kt`) and, for systems of the same phase that
  touch the same components, an `after` set, or a `before` set when the other system sits in a lower
  slice. `TickOrder` resolves the order and refuses to boot when two conflicting systems of one phase
  are not ordered. `TickOrderSnapshotTest` pins the resolved order in `architecture/tick-order.txt`.
- `place/` names positions: `Place` (owner-only, where a player is in words) and `AreaName` (public,
  the label on a town or claim). `PlaceNameService` owns the one rule that resolves a position to a single
  name - narrowest area wins, region otherwise - against `AreaNameRegistry` plus the world's region
  partition. `PlaceSystem` re-resolves only where `Position` is dirty. Generated settlements and
  player-founded areas share the one registry deliberately, so there is a single resolver.

Three things that bite:

- **`reads`/`writes` are the whole contract.** `TickOrder` and `SystemScheduler` look at nothing
  else. Declare honestly, including components your helpers touch on *other* entities; a shared
  helper exposes its own set (`EntityWriteBehind.reads`, `AttackExecutionService.READS`/`WRITES`).
  In tests `world.undeclared-access: fail` (and every `testWorld()`) fails a system that touches a
  component it did not declare.
- **The tick thread owns the world; there is no lock.** `ecs/core/WorldOwnership.kt`: the tick
  thread (bound by `ZoneEngine`) and a parallel wave's `WaveWorker` threads touch the world inline;
  any other thread gets it on a *lease* between two tasks of the tick thread, its block running on
  its own thread while the tick waits; before binding (boot, unit tests) everyone shares a monitor.
  Only a scope takes a lease: a `World` accessor called from any other thread throws.
  `parallel-systems` stays off by default, but no longer deadlocks.
- **Structural changes are deferred.** `add`/`remove`/`destroy` inside `update()` queue until the
  end of the tick, so a component added mid-tick is not visible later in the same tick. Use
  `World.defer { }` when it must apply immediately.

Off-tick code must go through `WorldView` (a `read`/`modify`/`createEntity` scope, which leases the
world, or `post {}`, which runs a block on the tick thread), never `World` directly. Do the whole
check-then-act inside one scope, and return values, not components, from it. Never wait for another thread
inside a scope: the tick thread is waiting for you. Never block on I/O on the tick thread: snapshot
the entity and hand the write to `EntityWriteBehind` (`persistence/`), which queues it on
`AsyncJobExecutor` under the owner's key, and read static content from the in-memory catalogues
(`ItemTemplateRegistry`, `BestiaCatalogue`, `CommodityItems`). `TickSqlGuard` reports any SQL that
runs on the tick thread or inside a lease, and fails it in tests (`zone.sql-on-tick: fail`).

Do not start threads or executors: `ThreadingRulesTest` lists the classes that may. A timer is a
`@Scheduled` sweep that hands due work to a DB job, an account's inbox or `world.post` (trade request
expiry), or state that expires when it is next touched (party invitations).

**Metrics.** Prometheus text on `127.0.0.1:8092/metrics`, health on `/-/ticking`: 503 while no tick runs (`metrics.*` in
`application.yml`). The zone runs no Spring web server (`web-application-type: none`): `metrics/PrometheusEndpoint`
is the Prometheus client's own JDK HTTP server over the actuator-built `PrometheusMeterRegistry`. A source keeps plain counters (`SystemScheduler`'s per-system totals,
`AsyncJobExecutor`, `AccountInbox`); `zone/metrics/` binds them to Micrometer when scraped, so
`ecs/core` never imports Micrometer and the tick never pays for a meter. Tags stay bounded: never an
account or entity id. A dev Prometheus + Grafana (compose profile `observability`, dashboards in
`deploy/observability/`) draws these together with login-server's and api-service's; `.claude/skills/observability/SKILL.md`
says how to start it and query it.

## AI module

`net.bestia.zone.ai`, built on `ecs/core/`: **GOAP chooses and sequences goals, behaviour trees carry
each step out.** Layered so the bottom is domain-agnostic:

| Package | Contents |
|---|---|
| `ai/core/state` | `StateKey<T>` (typed, carries a `MemoryScope` and an `observed` flag), immutable `WorldState`, live `Blackboard` with per-fact TTL |
| `ai/core/behavior` | The execution contract: `BtNode`, `Status`, `BtContext`, `ImmediateSuccess` |
| `ai/core/{action,precondition,effect,goal}` | Grounded `Action` (pre/effects/cost, `behavior` **and** `Posture`), `ActionTemplate`, `Precondition(s)`, `Effect(s)`, `Goal` (availability vs desired state), `Priority`/`Curve` DSL |
| `ai/core/planner` | Forward-A\* `Planner`, `Plan`, `EffectWriteBack` (scope-aware), `PlanExecutor` (simulation harness for domain tests only) |
| `ai/core/agent` | `Agent` interface + `SimpleAgent` for tests |
| `ai/bt` | The tree library: `SequenceNode`/`SelectorNode`/`ParallelNode`, `Inverter`/`Succeeder`/`Repeat`/`Cooldown`, the `sequence { } / selector { }` DSL, `Locomotion`, parameterised leaves (`MoveTo`, `Wander`, `UseSkill`, `Wait`, `Sleep`) |
| `ai/perception` | `PerceptionSystem` — the **only** writer of observation keys; `SenseSystem` + `Sense`/`SenseContext` — the agents' eyes and ears, a periodic sweep hosting pluggable senses; `ForageSense` + `ForageGround`/`BiomeForageGround` — writer of `KNOWN_VEGETATION` (each grazer's own few nearest spots) from the world's biome raster; owned bestias' orders add `BagSense` (stamina, food in the bag), `GatherSense` (props to gather in `GATHER_AREA`), `JobChestSense` (the master's nearest chest) and `StationSense` (stations in `CRAFT_AREA` that wait for a free crafter, shafts in `MINE_AREA` that wait for a miner); `GatherAreaResidencySystem` (`ai/ecs`) keeps generated props loaded over a gatherer's area |
| `ai/ecs` | `AiAgent` component, `AiDriveSystem`, `AiThinkSystem`, `AiActSystem`, `AiAgentFactory`, `SharedMemoryService`, `PlayerControlled` |
| `ai/domain/bestia` | `BestiaDomain`: the keys, goals and action templates for mobs; `ActivityCycle` (diurnal/nocturnal/cathemeral) |
| `ai/profile` | `AiProfileDto`/`AiProfile`/`AiProfileRegistry` + `AiConfig`/`BestiaJob`/`Courage` (a bestia's orders), from `resources/ai/*.yml` |
| `ai/message` | `SetBestiaAiConfigCMSG`, `BestiaAiConfigSMSG`, `AiConfigErrorSMSG` and the handler |

Five ECS systems, each in its **own scheduler wave** (they conflict by declaring `AiAgent` as
written — that is deliberate and `AiSchedulingTest` enforces it):

```
PerceptionSystem  @Order(10)  EverySeconds(0.5) -> writes observation keys into agent.memory,
                                                   including IS_NIGHT from BestiaClock
SenseSystem       @Order(11)  EverySeconds(0.5) -> runs each registered Sense over every agent, each on
                                                   its own Sense.intervalSeconds (ForageSense: 2s)
AiDriveSystem     @Order(15)  EverySeconds(1)   -> moves hunger/tiredness/restlessness, ticks TTLs;
                                                   tiredness runs *backwards* while asleep
AiThinkSystem     @Order(20)  EveryTick         -> selects a goal; replans only if it changed, the
                                                   plan is spent or a fact in the goal's
                                                   `replanOn` changed; staggered per entity by tickCount
AiActSystem       @Order(30)  EveryTick         -> ticks the current step's tree; on SUCCESS applies
                                                   that action's effects, then advances the plan.
                                                   Also derives the `Animation` component from the
                                                   current step's `Posture` alone - walking is not on
                                                   the wire, the client derives it from the path
```

Four rules worth knowing before touching any of it:

1. **Perception owns observations; effects own beliefs.** A key created with `observed = true`
   (position, health, target, aggro, night) may be *simulated* during A\* — a walk action has to be
   able to imagine arriving — but `EffectWriteBack` refuses to persist it. Only perception writes
   those. This is what stops an agent believing what it merely planned. Perception may *clear* a
   belief its observations contradict (`SAFE`, `RESTED`); it never asserts one.
2. **Effects apply on observed success**, one action at a time, from `AiActSystem` — not for a whole
   plan at plan time.
3. **Nothing plans before it has perceived** (`AiAgent.hasPerceived`). An empty blackboard is not a
   neutral start: the search will otherwise resolve unknowns by assuming an action's effects.
4. **A goal whose desired state already holds is skipped**, so a behaviour that should persist while
   some condition lasts needs a belief key that stays unsatisfied throughout it. `RESTED` is that key
   for sleeping through the night; a bare tiredness ceiling is met by a rested creature, so without it
   a diurnal animal would have ambled about in the dark.

To add a **sense** (something creatures notice): implement `Sense` as a `@Component`, give it an
`intervalSeconds` and declare any components it reads. `SenseSystem` collects every such bean, folds
their `reads` into its own, and runs each on its own cadence; write facts through
`SenseContext.remember`, which routes to the individual/pack/world board by the key's `MemoryScope`.
No new ECS system, no new scheduler wave. `PerceptionSystem` is the obvious candidate to fold in here
as a `SightSense` and has not been yet.

To add a behaviour: add a `StateKey`, a `Goal` (priority formula in the Kotlin
`priority { consider(...) }` DSL), and an `ActionTemplate` that grounds concrete actions *with their
behaviour trees*; then name the goal and action ids in a `resources/ai/*.yml` profile. YAML selects
and tunes numbers only — it cannot express behaviour, and the registry fails the boot on an unknown
id. Mobs get their profile from `mob/*.yml`'s `ai:` key via `BestiaEntitySpawner`; player-owned
bestias get one from `PlayerBestiaEntitySpawner` narrowed by the owner's persisted `AiConfig`.

Profiles today: `aggressive-melee` (hunts on sight), `passive-wanderer` (grazer that fights back),
`passive-day-active` (diurnal grazer with a long grudge). **No wild mob flees** (an owned bestia retreats home
when its orders' courage gives out: `Retreat`, added by `AiProfile.underOrders`, never by a profile). There was a `Flee` goal, a
`flee` action, a `FleeFrom` leaf and a per-archetype `flee_threshold_pct`; all of it is gone, because a mob
that bolted the moment its health dipped could not be fought at all. Two consequences worth knowing:
`KillEnemy`'s availability is now the bare sighting (it used to also require *not* being wounded, paired
against `Flee` on the same threshold — leaving that gate in place would have given a hurt hunter no combat
goal at all), and `KillAttacker`'s base of 95 is what keeps a creature under attack from wandering off to
graze (80) or sleep (90), so do not tune it down per-profile.

A fight is one `attack` action for one target: `AttackActionTemplate`'s tree runs until the target is dead, uses the
skill it needs most (`SkillByNeed`, 2 s between two of them) and strikes with the default attack in between. A heal
comes first when it is below 50 % health, then a buff or debuff that is not up, then the hardest hit. The kind of a
skill is its `archetype` in the catalogue; its `SkillStrategy` says whether a cast would change anything (`isUseful`)
and how hard it hits (`strengthOf`). Heals and buffs are cast on the creature itself.

The kill goals name `TARGET_ID` in `replanOn`, so a taunt or another change of target makes a new plan.
`PerceptionSystem` keeps the target it has until another foe of the same rank is clearly nearer (`TargetChoice`), or it
would replan with every step of two players.

Who is an enemy is `ai/perception/Hostility`, filtered by `DamageGate`. A guard (`GUARD_AREA`) asks
`Hostility.isIntruder` instead: wild creatures whose profile has `KillEnemy`, and other players' masters and bestias
except its own master's party and guild, all only inside its area; it walks back to the middle after a fight
(`ReturnToMiddle`). An owned bestia's courage gates `KillEnemy` against a foe `STRONGER_FOE_LEVEL_LEAD` levels above it
(`TARGET_LEVEL_LEAD`); `KillAttacker` is never gated.

A miner works a mining shaft like a crafter works a station (`StationWorkers`). `crafting/station/ShaftWorkSystem`
digs through `item/mining/ShaftOre`, which queues real carves on `ChunkStreamInbox` with `yieldTo` the miner, so the
ore leaves the world's finite supply exactly once. `OreHandOut` pays it like any other carve.

## login-server & the login↔zone handoff

login-server is a plain Spring Boot REST service (`spring-boot-starter-web`, no
sockets) — authentication only, it never touches the game world. Key packages under
`servers/login-server/src/main/kotlin/net/bestia/login/`: `account/loginmethod`
(`WebAuthnCredential`, with an OWNER or GUEST role), `account/security` (the account security page and its event
log), `webauthn` (passkeys), `gamelogin` (browser-mediated login sessions), `recovery` (one recovery code; a recovery
waits `account.recovery-wait` in `PendingRecoveryService` before it replaces the other passkeys), `jwt`, `admin` (GM
bans and kicks), `zone` (which zones to call, and the kick call).

`account.sign-up-role` (`AccountConfig`) is the role every passkey registration is
created with — `USER` in `application.yml`, raised to `SUPER_GM` by
`application-dev.yml`, which is how a dev host gets a GM account. `LoginDeploymentGuard` refuses that, the dev
secret and relaxed WebAuthn origins outside the `dev` and `test` profiles.

Storage is MariaDB (`servers/login-server/compose.yaml`, port 3307). Hibernate generates the schema from the
entities, see "Database" below.
The socket's `Authentication` message also carries `protocol_version`. `ClientMessageHandler`
refuses any value other than `ProtocolVersion.PROTOCOL_VERSION_CURRENT` (`authentication.proto`)
with `PROTOCOL_MISMATCH`, before it looks at the token. **Raise that value with every wire change
an older client would read wrongly.**

`GameLoginController` (`/api/v1/auth/game/exchange` and `/refresh`) returns a signed JWT from
`JwtService.createLoginToken(accountId, role)` — `issuer("login")`,
`audience("zone")`, `claim("role", role.name)`. The client sends that token as the
socket's `Authentication` message payload; zone-server independently re-validates it
in `LoginTokenValidator.validateLoginToken`
(`servers/zone-server/src/main/kotlin/net/bestia/zone/account/authentication/LoginTokenValidator.kt`), checking
issuer/audience against a **shared secret string** configured separately in each
server (`jwt.secret` in login-server, `zone.jwt-auth-secret-key` in zone-server). The shipped
`application.yml`s carry no value; the public placeholder `"your-secret-key-here-change-in-production"` lives in
each server's `application-dev.yml`. `dev` is the default profile (`spring.profiles.default`), so a start without a
profile runs on it. Any other profile drops it, and then a deployment without its own secret does not boot, and a
startup guard refuses the placeholder. The shared HMAC secret is meant to move to an asymmetric key pair before
production.
There is no DB call between the two servers; trust is entirely in the JWT signature.

The login answer also names the servers to use: `zone_endpoint` and `api_url` (`game-login.api-base-url`). The login
server's address is therefore the only one a player changes to play elsewhere; the client's `LoginServer`
(`clients/godot/src/Settings/login_server.gd`) holds what follows from it, and turns bug and crash reports off on any
server but the one the build ships with. Never send a stored token or a ticket to an address from the client's own
settings while another login server is in use.

Three tokens, each with an audience matched exactly so none stands in for another; all but the web client token are signed with that one secret:

| Token | Audience | Lifetime | Used for |
|---|---|---|---|
| zone login token | `zone` | `jwt.login-token-minutes` (2) | the socket handshake, once (`jti`) |
| refresh token | - (opaque, stored as a digest) | `game-login.refresh-token-days` | `/refresh`, rotated on every use |
| web client token | `web-client` | `jwt.web-client-token-minutes` (15) | the web client's calls to api-server; signed with `jwt.web-client-secret`, not the zone secret |

Login sessions and refresh tokens carry a `client` (`GAME`/`WEB_CLIENT`); `LoginGrants` refuses a grant for the other
client, so nothing from a web client login opens a zone. The web client refresh token is an httpOnly cookie on
`/api/v1/auth/web-client` (`WebClientLoginController`), and its redirect must be one of `web-client-login.redirect-uris`.

Kicks go login → zone, over the zone's Valkey. `AccountSessionTerminator` ends
every way into an account (refresh tokens, signed-in login sessions, open codes, passkey enrolments) on a recovery,
a ban or a GM kick, and after the commit `ZoneKickListener` appends a `KickOrder` (account, reason, kick time) to the
`kicks` stream as the `login` Valkey user, which may do nothing else; best effort, 2 s timeout
(`bus.command-timeout-millis`). Every zone node reads the stream in a consumer group of its own (`kicks-<nodeId>`),
so each sees every kick and catches up after a restart: `account/authentication/KickOrderListener` calls
`KickedAccounts.remember` (refuses login tokens issued before the kick time, which is the login server's clock like
the token's) and, for a kick newer than the node's start, `ConnectionTerminator.disconnect`.
The api-server follows the same stream (`auth/KickOrderListener`, a tail that replays
`web-client.kick-memory-minutes` on start): `KickedAccounts` makes `WebClientTokenVerifier` refuse web client tokens
issued before the kick, and `LiveSessions.closeOpenedBefore` closes the account's open sockets.

A GM action comes from the web client: `POST /v1/web-client/gm/accounts/{id}/ban|kick` on the api-server
(`GmController`), which sends it to the login server as a `LoginCommand` (see "GM actions" below). `GmCommandHandler`
hands it to `GmActionService`, which re-reads the actor on every call, needs the action's `Authority`, needs the actor
to outrank the target (`Role.outranks`), and writes a `gm_action` row. A new GM action is a new `Authority`, a new
`LoginCommand` and a new endpoint in `GmController`; if it acts inside the game, also a contract in
`libs/bus/.../contract/` that the zone reads, as `KickOrder` is.

Passkeys / WebAuthn are the only login method, and they never touch the game client. The client calls
`POST /api/v1/auth/game/start` with a loopback `redirect_uri` and a PKCE challenge,
opens the returned URL with `OS.ShellOpen`, and waits on a `TcpListener` bound to
`127.0.0.1:0` (`clients/godot/src/Auth/`). The system browser runs the ceremony
against `/api/v1/webauthn/**`, `POST /api/v1/auth/session/complete` mints a 60-second
single-use code, and the game trades it at `POST /api/v1/auth/game/exchange` for the
zone JWT. WebAuthn itself is entirely the browser's problem — there is no native
passkey code on any platform, and no `bestia://` URI scheme (RFC 8252 §7.3; Safari and
Firefox refuse custom-scheme redirects anyway).

`LoginSessionService` holds the session itself; `BrowserLoginService` holds the browser half shared by every login
method. A new method runs its own ceremony in the browser between `BrowserLoginService.requireUsable` and
`BrowserLoginService.authenticate`, which takes the account it proved. Binding cookie, account checks and code stay shared.

An account may hold any number of `WebAuthn Credential` rows. They are joined to it by
one `webauthn_user.user_handle`, which is what makes a synced passkey created on one
machine resolve to the same account on another — the backend has no concept of a device.

Auth success on the socket triggers `AccountConnectedEvent` →
`AccountEntityControlService.handleAccountConnected`, which registers authorities into
`ConnectionInfoService` but does **not** spawn a game entity yet — that happens later
once the client picks a master (`SelectMasterCMSG` → `ConnectionInfoService.activateSession`).
On disconnect, the master's entity gets a `PersistAndRemove` component
(`persistence/PersistAndRemoveSystem.kt`) for async persist-then-remove, rather
than being removed synchronously - unless it is `InCombat`: then it gets `DisconnectProtection` and stays in the
world for `world.logout-protection-seconds`, so disconnecting is no escape from a fight. Selecting the master
again in that time re-attaches to the live entity. `master/MasterEntry.kt` looks into the world first and only then
waits for the master's queued writes and reads the row: before the look, the last save may not be queued yet.

On disconnect the account's session is removed. Player bestias stay in the
world; their `OwnedBestia` component (`identity/ecs/`) is the source of truth for ownership, and
`activateSession` rebuilds the session's owned entities from it. A restart loses them: selecting the
master respawns the missing ones from their `player_bestia` rows
(`PlayerBestiaEntitySpawner.respawnMissing`), which `PlayerBestiaEntityPersister` keeps current.

## The web client: api-server ↔ bus ↔ zone

Design and reasons: bestia-docs `server/api-server.md`. Where things are:

- **Valkey is the zone's.** `servers/zone-server/compose.yaml` runs it with `servers/zone-server/valkey/users.acl` (users `zone`,
  `api`, `login`); `ValkeyAclTest` proves each user can do its part. Keys and channels are all in
  `libs/bus/.../BusKeys.kt`. Streams are written by `ValkeyStreamAppender` and read by `ValkeyStreamReader` (tail,
  replay, consumer group); `ValkeyEventPublisher` puts a non-blocking outbox in front of the appender for the tick.
  The zone's bus beans are in `zone/bus/` (`BusConfiguration`, or `NoBusConfiguration` under `bus.enabled: false`).
- **Request/reply.** api-server `ZoneClient` → `ValkeyNodeBus.ask` (directory lookup, `zone:{node}:requests`,
  reply on `api:{instance}:replies`, 5 s timeout) → zone `BusRequestServer` (starts on `ApplicationReadyEvent`) →
  `ValkeyRequestServer` (virtual threads, 64 in flight, idempotency keys) → `WebClientRequestDispatcher` →
  `webclient/query/*`. Every query checks ownership through `OwnedMasters`. Bus answers map to HTTP in
  `servers/api-server/.../rest/ZoneReplies.kt`.
- **GM actions.** api-server `ValkeyLoginBus.send` → `login:commands` → login `ValkeyLoginCommandServer` (subscribes
  in the background, one login server claims each command) → reply on `login:replies:{instance}`. The login server
  owns accounts, so it checks the GM and carries out kicks and bans.
- **Events.** Slices publish Spring events (`OwnedBestiaDiedEvent` from `PlayerDeathSystem` on the tick,
  `StructureCompletedEvent`, `HomeFellEvent`, `BestiaAiConfigChangedEvent`, `ChartsChangedEvent`);
  `webclient/ZoneEventRelay` turns them into `ZoneEvent`s on the `ValkeyEventPublisher` outbox (never blocks; DB
  lookups go to a DB job first). `PresenceHeartbeat` writes the directory every 10 s and emits `Presence`.
  api-server reads the stream in `EventFanOut` (WebSocket + cache eviction) and `PushNotifier` (consumer group).
- **The game client's map** comes from the api-server too, on the same `/v1/web-client/masters/{id}/map/...`
  routes: the client sends `Authorization: Ticket <http_ticket>` from its socket handshake, `WebClientAuthFilter`
  accepts a ticket on map routes only, and `TicketOwners` asks the zone whose it is (`ZoneQuery.WhoseTicket`,
  cached 30 s, dropped on `Presence(inWorld=false)`). The zone serves no HTTP.
- **Orders.** `master/bestia/BestiaAiConfigService` is the one place a bestia's orders are applied, for the socket
  handler and the bus alike; it finds the live entity by `player_bestia.entity_id`, not by session.
- **Party and guild chat.** `chat/GroupChat.deliver` is the one place a group line goes out, for `ChatHandler` (game)
  and `webclient/query/ChatCommand` (`ZoneQuery.SendChat`, app) alike: a `ChatSMSG` to every member being played,
  and a `ZoneEvent.ChatLine` per member account (offline ones and the sender included) for the app's socket.
  `PartyAudience`/`GuildAudience` return all members (`identity.GroupMember`, kept below both for the tier rule);
  `ofMaster` reads the DB for a master nobody plays, and `ChatCommand` reads that master's stored Basic Skill rank
  (`skill` sits below `account`, so `BasicSkillGate` cannot). Chat is never pushed and never evicts the answer cache.
- **Game log and recap.** `gamelog/GameLog` is where a slice reports what happened (`record`: queued, safe on the tick;
  `recordWithin`: in the caller's transaction, used by `InventoryService` for every item). `gamelog/Derivation` says
  what counts for which tally or highlight, `recap/WorldRecap` turns those into `ZoneAnswer.Fact`s, and the web client
  words them (`src/lib/tales.ts`). Never log chat, addresses or anything about the player as a person: the privacy
  notice promises it. Design: bestia-docs `server/services/game-log.md`.
- **Tests without Docker.** zone tests run with `bus.enabled: false` (`NoBusConfiguration`: no-op directory and
  publisher, no request server); `WebClientRequestDispatcherTest` drives the dispatcher directly.
- **Jackson trap on the bus.** A Kotlin property like `xMetres` serializes as `xmetres` and silently read back as
  0.0; `BusJson` now fails on missing primitives, and `BusFrameTest` round-trips every answer type.

## Database

Every server has its own MariaDB, and Hibernate generates the schema from the entities (`ddl-auto: update`):

- **zone-server** (`jdbc:mariadb://localhost:3306/bestia_zone`).
  `./gradlew :zone-server:bootRun` starts the container from `servers/zone-server/compose.yaml` via
  spring-boot-docker-compose. Because the schema is *updated* rather than recreated, **game data
  survives a restart**: adding a column to a JPA entity is applied automatically, but existing rows
  keep their old values, so a new field needs a default that reads sensibly for rows written before
  it existed.
- **login-server** (`jdbc:mariadb://localhost:3307/bestia_login`).
- **api-server** (`jdbc:mariadb://localhost:3308/bestia_api`).

No server has migrations. An index or a unique key exists only if the entity declares it. `update` never drops,
renames or retypes a column: do that by hand, or wipe the dev database.

ORM is Spring Data JPA/Hibernate. Each server defines its own `Account` JPA entity independently
(`servers/login-server/.../account/Account.kt` vs `servers/zone-server/.../account/persistence/Account.kt`), linked
only by convention (`loginAccountId: Long`), not a shared entity class.
