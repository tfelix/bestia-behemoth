---
name: worldgen
description: Explains the bestia-behemoth world generator (`libs/worldgen/` Gradle module) — the 29-stage world-tier pipeline (tectonics/climate/hydrology/biomes/history/towns/...), the vector feature system (Ring/AreaFeature/PolylineFeature, blend modes, StationTable), the chunk/voxel tier (ChunkMaterializer, BlockType palette, RleCodec), the store/ caching+versioning tiers, and how it plugs into zone-server (PersistedWorld, boot-time version gate, chunk streaming) and the Godot client. Read this BEFORE touching any file under libs/worldgen/, before adding/reordering a Stage, before changing a params class or a block type, or when investigating "why does this world look like X" / "how does a chunk get from the generator to the client". Triggers on: worldgen, Stage, GenContext, WorldGenPipeline, WorldParams, LayerId, FeatureKind, VectorFeature, Ring, AreaFeature, StationTable, ChunkMaterializer, VoxelChunk, BlockType, RleCodec, ChunkCache, ChunkStore, DerivedStore, PersistedWorld, WorldService, ChunkService, ChunkStreamSystem, pipelineVersion, paramsVersion.
---

# worldgen: the world generator

`libs/worldgen/` is a standalone Gradle module: pure Kotlin stdlib + JDK, **no Spring, no JPA, no I/O**
outside `viewer/` (enforced at build time by the `:worldgen:checkBoundaries` task — compile classpath
must be kotlin-stdlib only, no `java.io`/`java.nio`/`java.awt`/`javax` import outside `viewer/`). It is
a pure function: `(seed, WorldConfig, WorldParams) → GeneratedWorld`. `zone-server` depends on it and
owns the only real I/O (persistence, streaming); the Godot client only decodes what the server sends.

Three long-form docs used to sit at the repo root — `worldgen-architecture.md` (the original design
doc), `SUMMARY.md` (a dev-log of one later branch), and `TODO.md` (a phase-by-phase handoff, "worldgen:
what is left") — and all three were narrative history rather than current fact, stale by whole subsystems
(the architecture doc's stage table stopped at twelve stages; the real count reached 22, then 23). This
skill replaced `SUMMARY.md` outright, and later replaced `worldgen-architecture.md` and `TODO.md` too,
once their still-useful design rationale and working habits (the reasoning behind decisions, not the
numbers) had been folded in here and into `bestia-docs`' server-side world-generation page; all three
files were then deleted rather than left to drift further. Treat `pipeline/StandardWorld.kt` and the
actual `Stage` subclasses as ground truth for anything this skill might itself fall behind on — the
current stage count, layer/feature lists, and version numbers above all.

## Two tiers

- **World tier** — immutable rasters (`FloatLayer`/`IntLayer`, addressed by `LayerId`) and vector
  features (`VectorFeature` subclasses, addressed by `FeatureKind`), built once per world by a DAG of
  `Stage`s. Everything here is kilometre-scale.
- **Chunk tier** — stateless samplers over the world tier (`ChunkHeightSampler`, `ChunkMaterializer`)
  that turn a world position into a voxel chunk on demand. Nothing here is stored per-world; it's
  regenerated from the world tier every time, and cached by the `store/` tier keyed on version.

Package layers, each usable only by the ones below it (never sideways between stage packages —
they communicate only through declared `Stage.dependencies`, never by calling into each other):

```
vector/     geometry: Ring, AreaFeature, PolylineFeature, PointFeature, MarkerFeature, FootprintFeature,
            StationTable, Profiles, FeatureIndex, FeatureEvaluator, blend modes
core/       Stage, GenContext, GenRng, LayerStore/FeatureStore, WorldGenPipeline, Chronicle, WorldWrap
fields/     Noise, Grid, Points (Poisson disk), DistanceTransform, DoubleIntHeap

geo/ climate/ hydro/ coast/ bio/ resource/ civ/ history/ pop/ mana/ karst/ spawn/ poi/ dress/
treasure/ stronghold/ atonement/   ← the 29 Stages, see below
place/      PlaceRegions: named 5-10 km areas covering the whole world; Provinces group them. NOT stages - see below

voxel/      BlockType palette, Stratigraphy, ChunkMaterializer, RleCodec, CaveNetwork, VegetationScatter
derived/    ChunkDelta (player edits), ColumnSummary, OpacityGrid, WalkableTile, DerivedStore
store/      ChunkCache -> ChunkStore -> DeflatedBlobStore, VersionGate
pipeline/   StandardWorld (assembles stages into a GeneratedWorld), Invariants (regression sweep)
viewer/     Swing tooling + CLI entry points; the only package allowed I/O
```

## The stage pipeline

`StandardWorld.stages()` (`pipeline/StandardWorld.kt:205-270`) constructs **29 stages** in one order,
but that construction order is cosmetic — its own KDoc says so directly: *"in declaration order; the
pipeline sorts them itself"* (`:198`). `WorldGenPipeline`'s constructor topologically sorts every
stage by its declared `dependencies`, breaking ties **alphabetically by `StageId.name`**
(`core/WorldGenPipeline.kt:122, 315-344`). This tie-break bit the module for real once already —
see [the orphaned glacial stage](#the-glacial-lesson).

Declared construction order, with the load-bearing reason from each stage's own KDoc:

| # | Stage | Package | Raster `LayerId`s | Vector `FeatureKind`s | Why here |
|---|---|---|---|---|---|
| 1 | `TectonicsStage` | `geo/` | `BEDROCK_ELEVATION`, `PLATE_ID`, `ROCK_HARDNESS`, `CRUST_AGE`, `UPLIFT` | `FAULT`, `HOTSPOT` | root, no deps |
| 2 | `ClimateStage` | `climate/` | `TEMPERATURE(_RANGE)`, `PRECIPITATION` + 4 seasonal, `DISTANCE_TO_OCEAN` | — | reads tectonic elevation for the orographic sweep |
| 3 | `ErosionStage` | `geo/` | `ERODED_ELEVATION`, `SEDIMENT` | `TECTONIC_BASIN` | stream-power needs precipitation |
| 4 | `HydrologyStage` | `hydro/` | `FLOW_DIRECTION`, `FLOW_ACCUMULATION`, `DISCHARGE`, `WATER_LEVEL`, `LAKE_ID` | `RIVER_CHANNEL`, `RIVER_CONFLUENCE` | routes flow over the **final** surface — depends on `GlacialStage`, see below |
| 5 | `VolcanismStage` | `geo/` | `VOLCANISM` | `VOLCANIC_VENT`, `LAVA_POOL` | craters must exist before biomes read distance-to-crater; own stage because `Stage.version` reaches the RNG and retuning vent spacing must not reseed every mountain |
| 6 | `BiomeStage` | `bio/` | `BIOME`, `BIOME_SECONDARY`, `BIOME_CONFIDENCE`, `SOIL_FERTILITY`, `SOIL_DEPTH` | — | classifies on volcanism + climate + hydrology |
| 7 | `GlacialStage` | `geo/` | `ELEVATION` (final), `ICE_THICKNESS` | `GLACIAL_TROUGH`, `FJORD`, `CIRQUE`, `MORAINE` | sole producer of `ELEVATION`; carves the fluvial surface last |
| 8 | `PondStage` | `hydro/` | — | `LAKE`, `OXBOW_LAKE` | a moraine dam only exists once the ice that left it is gone; specifically the water priority-flood in hydrology *cannot* find |
| 9 | `AlluviumStage` | `hydro/` | — | `ALLUVIAL_FAN`, `DELTA` | sub-kilometre floodplain shapes the raster can't hold, fed from erosion's own sediment budget |
| 10 | `CoastStage` | `coast/` | — | `COASTLINE` | after alluvium: a delta is the one shore whose kind a feature decides, not a threshold. Nothing in the pipeline reads it back (`BiomeStage` still classifies BEACH by its own kilometre rule); only the chunk tier does |
| 11 | `VegetationStage` | `bio/` | `CANOPY_COVER` | — | kilometre summary of the same density function the chunk-tier scatter uses, so raster and voxels can't disagree |
| 12 | `ResourceStage` | `resource/` | `RESOURCE_VALUE` | `ORE_DEPOSIT` | geology-driven deposit placement |
| 13 | `CaveStage` | `karst/` | — | `CAVE_SYSTEM`, `CAVE_PASSAGE`, `CAVE_ENTRANCE` | reads the chunk tier's own rock tuning (`StrataParams`), not a copy of it |
| 14 | `ManaStage` | `mana/` | `MANA_POTENTIAL` | — | must precede history (history reacts to it); corruption must *follow* history, which is why mana/corruption are two stages, not one |
| 15 | `HabitabilityStage` | `civ/` | `HABITABILITY`, `MOVEMENT_COST` | — | scores settleability |
| 16 | `SettlementStage` | `civ/` | — | `SETTLEMENT`, `SETTLEMENT_GRADING`, `ROAD`, `BRIDGE`, `SEA_LANE` | places settlements/roads before history judges them. Only cities and towns join the trunk network; `buildTracks` then gives each village one spur ending exactly on the nearest trunk, which is what `TownStage` lays it along. Each road stores its `RoadClass` (`road_class` channel: TRAIL spurs, DIRT_ROAD trunks, the busiest fifth of trunk length COBBLED) and is `meandered` off the routed line |
| 17 | `HistoryStage` | `history/` | — | `SETTLEMENT_HISTORY`, `RUIN`, `ASH_RUIN`, `BATTLEFIELD`, `TOMB`, `MONUMENT`, `MINE`, `MONASTERY`, `FORT`, `LIGHTHOUSE`, `CAVE_HOARD`, `WOUND`, `SHRINE` | dates/holds/burns settlements already placed — **does not place them** |
| 18 | `CorruptionStage` | `mana/` | `CORRUPTION`, `CIVILISATION_DISTANCE` | — | the settlements it suppresses by are the ones history left standing |
| 19 | `SpawnerStage` | `spawn/` | — | `BESTIA_SPAWN` | last in dependency terms: reads corruption + settlements + what history left standing |
| 20 | `VegetationStandStage` | `spawn/` | — | `VEGETATION_STAND` | lives in `spawn/`, not `bio/`, specifically because it reads `CORRUPTION`, which doesn't exist yet when `bio/VegetationStage` runs |
| 21 | `TownStage` | `civ/` | — | `STREET`, `BUILDING`, `DISTRICT`, `TOWN_WALL`, `GATE`, `FIELD` | street/building/district layout, plus the fields the settlement works |
| 22 | `EconomyStage` | `pop/` | — | `SETTLEMENT_ECONOMY`, `BUSINESS`, `ROADSIDE_INN` | businesses/households |
| 23 | `PoiStage` | `poi/` | — | `POI` | the only stage whose output is coin tosses (`count` rolls at `chance` per `PoiKind`) rather than derived from the land; a required kind (`chance = 1.0`) with no place throws `PoiPlacementException`; reads settlements/sites/cave mouths to stay clear of them |
| 24 | `KnollStage` | `geo/` | — | `KNOLL` | hills (ADD smoothstep cones in wandering clusters) laid **after** every way, building, field and site, so they go round the ways: a hill reaching a road corridor is slid away, else lowered until the road's REPLACE cuts a climbable bank. The map hillshade reads the km raster and shows none |
| 25 | `DressingStage` | `dress/` | — | `FIXTURE`, `CEMETERY` | set dressing: piers+boats, wells, windmills, walled cemeteries with the chronicle's named graves, signposts at spur junctions, milestones, lantern lines out of each settlement, cairns at trail crests, inn houses, hilltop outcrops. After knolls (windmills want the highest hill). See "Set dressing" below |
| 26 | `TreasureStage` | `treasure/` | — | `TREASURE_CACHE` | buried caches at the sites history left: hoards, tombs, ruins, battlefields, forts, monasteries. Reads only history; nothing reads a cache back |
| 27 | `EmpyriteSeedStage` | `stronghold/` | — | `EMPYRITE_SEED` | a ranked pool of Guild Stronghold sites beside valuable ore, the zone wakes them in rank order. No ore body reaches into a seed's 500 m grounds, so the owners can still mine it. Keeps clear of settlements, home ward fields, sites, cave mouths, roads and POIs, so it runs after `poi` |
| 28 | `AtonementShrineStage` | `atonement/` | — | `ATONEMENT_SHRINE` | the four Shrines of Atonement, on the reachable land furthest from every settlement (a distance transform over the settlement cells), spaced 20 km apart and closer only where the world has no room. Keeps clear of home ward fields, sites, cave mouths, roads, POIs and Empyrite Seeds, so it runs after `empyrite_seeds`. The chunk tier builds a platform with four obsidian pillars |
| 29 | `NavGraphStage` | `civ/` | — | — (`StageOutput.Navigation`) | last in construction: routes are read off roads/bridges/gates/cave mouths everything above placed; nothing reads it back |

`history` is the only stage declaring `StageOutput.History`; the pipeline requires there be at most one
(`core/WorldGenPipeline.kt:106-108`) — two stages writing one world's history isn't resolvable.

**The real execution order differs from the table above** because several stages declare dependencies
that outrank their construction position:

```
tectonics -> climate -> erosion -> glacial -> hydrology -> { alluvium, volcanism }
  -> { biomes, coast, pond } -> { caves, mana, vegetation } -> resources -> habitability
  -> settlements -> history -> { corruption, poi, towns, treasure }
  -> { economy, empyrite_seeds, nav_graph, spawners, vegetation_stands } -> { atonement_shrines, knolls } -> dressing
```

Each `{ }` is one round of the scheduler: every stage whose dependencies are done, run in name order.
`StandardWorldTest` pins the resulting order.

`PoiStage.dependencies` is `{glacial, hydrology, biomes, caves, settlements, history}` — no dependency on
`corruption`, `towns`, or anything after, so it runs any time after `history`, alongside `corruption`
rather than behind it.

Concretely: `HydrologyStage.dependencies` includes `GlacialStage.ID` (`hydro/HydrologyStage.kt:313-314`)
because it needs the *final* `ELEVATION`, dragging `VolcanismStage` and `BiomeStage` behind glacial too
even though they're constructed before it. `PondStage` depends on `AlluviumStage` even though
`AlluviumStage` is constructed right *after* it. `TownStage` runs before `SpawnerStage` although
`"spawners" < "towns"`: the scheduler advances a whole round at a time, and spawners only became ready once
corruption had finished, by which point towns was already in the round being run. **Reordering the list in
`StandardWorld.stages()` changes nothing; only editing a `dependencies` list moves a stage.**

### How a settlement is laid out (`civ/`)

Three layouts, and which one a settlement gets is decided before its `TownFrame` exists, because the layout
decides the frame's own boundary:

- **`RoadsideVillage`** — villages and hamlets. The high street is a *way that already existed*: a `ROAD`
  passing near, else the track `SettlementStage.buildTracks` routed to it. `VillageForm` picks LINEAR,
  CROSSROADS or GREEN, the ways outranking the culture. The built edge is the offset hull of the streets, not
  a circle. It **returns null** for a settlement it cannot house — above about seventy buildings — and that
  falls back to the grown layout.
- **`StreetPlanner.organic` / `.grid`** — towns and cities, chosen by `Culture.layout`, plus every village too
  big for the roadside model. A `TownPatches` core is added at `TOWN` and above. `organic` is a
  Parish-Müller expansion: a priority queue of proposals, each aimed by a `Suitability` field and then
  cut, snapped or refused by the three local constraints. Roads into the town are laid first as rank-0 streets along
  their own line (`roadStreets`) and arterials are grown only where no road runs, so the road *is* the high street;
  `WorldGround.Roadside` refuses any building on a road. **The cut and the snap are what close a block** —
  a growth that only branches is a tree and encloses nothing.

Two things are decided *after* the whole graph exists, because neither is knowable to the producer that drew a
street: `StreetTraffic.ranked` re-derives every rank from through traffic (so a rank is not "when was this
drawn"), and `LotPlanner.subdivide` lays plots along the chains. `TownFields` then cuts the worked ground
outside the built edge from the same Voronoi the core uses.

Two measured dead ends are recorded in the code rather than left to be rediscovered: extending the patched
core to villages **loses** buildings (their grown streets cross the patches, so `blockedByStreet` drops the
core's plots), and raising `segmentLength` to widen blocks improves plots-per-metre while collapsing total
street length — net worse.

### The macro nav graph (`civ/NavGraphStage`)

One `NavGraph` per world: settlements, gates, bridge abutments and cave mouths, joined by road, bridge and
sea-lane edges read off the features that already exist, plus an open-country lattice whose hops are the only
thing this stage routes. The zone walks the ground itself for a day's march and uses this graph as the corridor
beyond that, so what the lattice has to get right is *which valley*.

- **The lattice is 4 km** (`NavParams.wildernessSpacingMetres`; it was 8). Not 2: hops are routed on kilometre
  cells, and a two-cell hop learns nothing. Remote thinning and `maxWildernessNodes` still bound large worlds.
  Genesis carries 547 lattice nodes (was 101), the 160-cell test world 779 (was 164); the nav stage still runs in
  well under a second.
- **Each lattice point moves to the best cell within `siteReachFactor` (a quarter spacing)** before the
  separation test. Three rules in order: walkable ground beats anything steeper than `walkableSlopeDegrees`,
  anything beats a summit (higher than all eight neighbours), then the lowest half-cell `MOVEMENT_COST` plus
  `climbCostPerMetre` x elevation. The summit rule is there because `MOVEMENT_COST` reads slope as a central
  difference, which is **zero on a summit**: choosing by cost alone left seven genesis nodes on peaks (three unmoved).
  At kilometre cells and a 1 km reach this is a choice among four cells, so it gets nodes off peaks and slopes
  rather than down into the valley; a node standing 150 m above its lowest neighbour is still the norm.
- **A hop's `baseCost` adds `climbCostPerMetre` (4) per metre climbed or descended along its cells.** Summed both
  ways because one direction's ascent is the other's descent, so the sum is twice the direction-averaged ascent,
  and 4 is Naismith's 8.3 m per metre of ascent halved. The larger of the two ascents would score a pass and a
  ramp of the same height alike. The term charges the found route; it does not steer the search.

**The measured residual: hop costs are on a cart's scale.** A hop's base is `RouteFinder`'s cost over
`MOVEMENT_COST`, the field roads were planned on: slope x14 plus a bare-rock x4, forest x1.7, a river cell x8. Open
country averages about 7 per metre against a road's 0.5, so a course will walk up to fourteen times as far to stay on a road,
and courses go round a gorge on the plateau above it. Over 300 random 30-60 km genesis journeys (nearest-node
entry) course length over straight distance has a median of 2.35 at 8 km, and 2.20 with the 4 km lattice and the
climb term. Charging a hop `length + climb x 4` instead brought it to **1.46** (p90 4.4 -> 2.3); keeping the biome
factors but not the river's, 1.56. Those were measured and not landed: they change what `baseCost` means to the
zone's `MacroPathfinder`.

### How a river finds its way

Steepest descent on the kilometre raster gave straight, unbranched rivers: 90% of reaches were a shortest path over
the grid. Three things bend and branch them now, and removing any one brings the ruler lines back:

- **`ErosionStage.bend`** displaces the surface by noise (`valleyBend`, `valleyBendWavelength`) while
  `valleyRegradeSteps` timesteps are left, so the water cuts the bent valleys back to an even fall. Bending after the
  loop instead leaves hollows along every valley floor, and lakes break the rivers into pieces.
- **`HydrologyStage` traces the network on a finer grid** (`routingRefinement`, 250 m) over the ground a chunk builds,
  with a random weight per direction (`routingWander`, Rho8). The kilometre rasters (`DISCHARGE`, `FLOW_*`,
  `WATER_LEVEL`, `LAKE_ID`) still come from the coarse solve, so a river line and the raster can lie a cell apart.
- **`Meander`** on top, with a wavelength from the channel width and at least ten stations to a wave: its second
  octave runs at 0.41 of that and zigzags on fewer.

`channelCatchmentArea` and `minHeadwaterLength` set how many brooks there are, `minSeaMouthWidth` drops whole systems
too small to reach the sea as a river, and `widthScaleExponent` widens channels on worlds under the reference size.

### How a river gets its bed, and the three things that made it look wrong

A `RIVER_CHANNEL` is a `PolylineFeature` blended `MIN`, cut by `Profiles.riverChannel`. Two of its inputs
were wrong for a long time in ways that no test could see, and both are worth knowing before touching
`hydro/`.

**The bed is probed, not read.** It used to be a running minimum of `network.filled`, the depression-filled
**kilometre** raster. The chunk tier lifts that raster *plus* `WorldHeightField`'s analytic detail — 15 m of
broad noise and 24 m of ridge noise — against a channel two metres deep. Wherever the detail put the real
ground below the coarse bed there was nothing holding the water in, and the river materialised as a slab of
water standing above its own banks with sheer sides. `HydrologyStage.corridorFloor` now samples the *detailed*
surface across the channel corridor and takes the lower envelope, so the bed is cut into ground that is
actually there. Two traps inside that:

- it must sample **through a `FeatureEvaluator` over `ctx.features`**, not the bare `BaseHeightField`. By the
  time hydrology runs, glacial has cut troughs and fjords tens of metres into the base field, and probing the
  bare surface reproduces the same defect from the other side. `ctx.features` is scoped to the stage's
  dependency closure, so what it returns is exactly what hydrology is allowed to see;
- a plain running minimum satisfies "the bed descends" and **holds flat across every rise**, which put 38% of
  all channel length under 0.01 m/km — what `ProbeMain` calls *reads as a canal*. `descendingBed` keeps the
  envelope and interpolates between the stations where it genuinely touches the floor.

**Meander amplitude is a fraction of the wavelength, not a multiple of the width.** `ChannelGauge`'s floor
pins most of the network to exactly three voxels wide, so an amplitude tied to width gave every river the
same gentle wiggle whatever its size — and the wavelength floor beside it gave them all an identical 360 m.
Measured sinuosity was **1.023**, which is a drawn line.

The measurement is the point here. Bend tightness is `curvature * width` and is **not** a proxy for sinuosity:
lengthening the wavelength lowers tightness while making the river visibly more sinuous, so a model change
that fixed nothing could look fine on it. `ProbeMain --channels` now prints sinuosity per reach and the share
of reaches under 1.05. Note also that `Meander.offset` blends two octaves of *gradient* noise, which realises
only about **0.17** of the stated amplitude — `meanderAmplitudeRatio` is a scale factor on a noise field, not
a literal ratio, and the only honest way to set it is to move it and read the probe back.

**Deep cuts**: `--channels` also prints incision, the depth of the bed below the ground the river was routed over. On
the default world 2.0% of stations sit more than 25 m down, the worst at 116 m. It was 14.3% while flow was routed on
the kilometre raster, which has none of the vector moraines and trough rims, so a reach crossed ground standing a
hundred metres over its own path. Two other fixes were tried then and reverted: holding the meander belt to the valley
floor cost a fifth of the sinuosity for 1.2 points, and clamping the bed to within 45 m of the coarse surface missed the
deep cases and put the bed *above* the ground in others.

**A river's two ends (`hydro/RiverEnds.kt`).** A headwater - a reach nothing flows into - holds the gauge floor for
its first `sourceTaperLength` (3 km): the pool-riffle widening fades in from nothing and the floodplain starts at
`sourceShoulderShare` of its width, so a river reads as starting small. It cannot start *narrower* than the 3-voxel
floor, for `ChannelGauge`'s flicker reason - do not try. Every sea-ending reach draws its own estuary from a
hashed per-reach stream (flare 1.3-3x skewed low, length 15-45x the mouth width, curve exponent), leaned towards a
wide funnel by a steep run to the sea and a large discharge and away from one where a delta forms; the bed and
water surface are untouched, so `AlluviumStage`'s delta predicate is unaffected. Over six 128 km worlds a
sea river is 18 m wide above its estuary at the median; `ProbeMain --channels` prints the
spread and `checkRiversWidenToTheirMouths` holds it.

**Where a sea mouth is cut (`HydrologyStage.shoreCrossing`).** The mouth is cut where the *chunk-tier* ground
(the hydrology stage's own detailed `ground` plus every feature already stamped) meets the sea, not where the
bicubic kilometre surface does: the real coast lies a median 100 m (up to 410 m) further out, and a mouth cut at
the kilometre shore stopped on dry land in 21 of 34 sea mouths of the default world. A reach still dry at its end
walks on downhill (`reachingTheSea`, 60 m steps, at most 1 km) until it is wet. A delta (`AlluviumStage.deltaAt`)
is two lobes either side of the channel, never at a confluence and never over the run-out of any river's mouth.
`RiverMouthTest` holds every sea mouth of the default world within 25 m of open water.

**Where a raster lake ends (`SurfaceSampler.standingWaterAt`).** `WATER_LEVEL` and `LAKE_ID` are kilometre cells, so a
lake's level is asked for at every point whose four surrounding cells hold a lake cell, and the ground decides where
the water stops. Reading the point's own cell instead ends the lake in a wall of water along the cell edge, and a lake
one cell wide holds none. The water therefore reaches up to a cell past its raster cells: anything built near a lake
compares its **ground** with `standingWaterAt` (`Shoreline`, `DressingStage.isDry`, `SettlementStage.wetness`,
`SpecialSiteCandidates.freeboardAt`) and never asks whether its cell is a lake. `LakeShoreTest` holds it.

**How far the sea is (`fields/SeaDistance`).** `DISTANCE_TO_OCEAN` belongs to the climate: it is measured on the
tectonic surface, before erosion and ice move the coast by up to twenty kilometres. Anything decided later, such as
what counts as a coastal town or where a lighthouse stands, asks `SeaDistance.of(WATER_LEVEL, LAKE_ID)`.

**Which axis a bridge deck takes (`BridgeLine.acrossFor`).** Decks run along the grid. A river within
`SettlementParams.bridgeDiagonal` of the diagonal can be crossed along either axis, so the deck takes the one nearest
the road, and always leads to the bank the road crosses to. Decks that still lie well off their road mostly stand at
a road's end inside a town.

**A town's grading cut the banks out from under the water.** `SETTLEMENT_GRADING` is a `REPLACE` terrace
stamped after the river (priority 600 against 200), aimed at `Site.elevation` - the *kilometre* raster at the
centre cell, which routinely sits below the detailed ground a river crossing the disc was cut into. Its KDoc only
guarded the opposite case (the 2.5 m fill limit, so a town above its river cannot dam it); a town *below* its
river had both banks cut by up to 9 m, and the river stood over it as a slab with sheer sides - Grimhold's by
8.4 m, right at the server world's spawn town, and 9 of 25 sweep worlds had one. `RadialProfiles.terrace` now
takes a `cutFloor` (highest river water inside the disc + `SettlementParams.riverFreeboard`) below which the cut
never lowers ground. Two traps: the floor must be `max(cut, min(base, cutFloor))`, not "apply when `base >=
cutFloor`" - the river's own shoulder leaves the bank top centimetres under the floor and the first attempt let
exactly that fall through to the full cut; and `RiverWaterSampler` deliberately over-reaches past the wetted
edge on the premise that ground there stands at or above the bank, so anything that lowers ground beside a river
after hydrology breaks it the same way.

`Invariants.checkRiverBanksHoldTheirWater` is what now holds the first and third of these. It used to skip every
probe inside a `SETTLEMENT_GRADING` disc (as "later earthworks"), which is why the town slab was invisible to it;
it now uses `RECUTS_A_RIVER_BANK` (roads, streets, bridges) rather than `RESHAPES_THE_GROUND`. It probes just outside the
wetted edge against the **finished** heightfield, and skips ground that belongs to something else: later
earthworks, post-hydrology features (oxbows, deltas, fans) the stage could not have seen, other channels'
corridors — at a confluence the ground beside one river is inside another, which is a junction rather than a
wall — and stations where a moraine has stood the ground up under the channel.

Writing that check was most of the work, and every one of its skips was bought by a false positive it found
first. Worth knowing before adding one: a bbox test is useless for a long linear feature (a road's box spans
the world, and using one silently skipped **every** probe on every river while the check stayed green — the
habit-6 counter beside it caught that, not a test); the corridor probe has to be at least as wide as the
invariant's, which a flat 4 m was not once channels passed 30 m on a 600 km world; and the probe has to be
outside the profile's own bank wobble or it samples the carved bed and calls it bank.

Its tolerance is **6 m, not the half-metre the construction guarantees**, and the gap is a named residual:
on `WorldSizeSanityTest`'s 600 km world a reach still steps about five metres down within two metres of its
edge, because the probe reads the carved surface and something stands the ground up under that channel and
not beside it. Tighten the constant to 1 m and the sweep goes red there. It is recorded in the constant's
own KDoc rather than left for the next reader to rediscover.

### The glacial lesson

For most of this module's life `GlacialStage` was an undeclared sibling of `HydrologyStage`, and the two
only ever ran in the right order because the topo-sort's alphabetical tie-break happened to put
`"glacial"` before `"hydrology"`. A trough carves the raster absolutely, so every stage below hydrology
was quietly reading a coarse surface a chunk would later carve out from under it — a town built on a
2463 m ridge got a 525 m plinth because the ground moved 525 m after the town's foundation was decided.
Declaring the dependency turned an alphabetical accident into a guarantee, and also gave the world its
first lakes: `hydro/Lakes.kt`'s priority-flood had never once received a closed basin, because erosion's
incision step clamps every cell to its receiver's height, and a carved trough floor is the one thing that
routinely violates that. The general lesson: **the scheduler enforcing "a stage may read only what it
declares" is half a guarantee — it cannot catch something you *should* have declared and didn't.** The
other half is putting a layer in the hands of the last stage that changes it, so skipping the dependency
fails loudly (an undeclared-read exception) instead of quietly returning a non-final surface.

## Cross-cutting mechanisms (`core/`, `pipeline/`)

**`Stage` contract** (`core/Stage.kt:81-135`): declares `dependencies: List<StageId>`, `outputs:
List<StageOutput>` (`Raster`/`Vector`/`History`/`Navigation`), a hand-written `version: Int`, and an
**abstract `paramsVersion: Long` with no default** — a new stage that forgets to fold its tunables into
a digest has no meaningful version, and `ParamsVersionTest` asserts every stage's digest is non-zero.
`LayerStore`/`FeatureStore` hand each stage a view scoped to its transitive dependency closure
(`core/WorldGenPipeline.kt:260-272`); reading an undeclared layer throws immediately
(`core/LayerStore.kt:92-105`). After every stage runs, `WorldGenPipeline.execute` diffs its *declared*
outputs against what it actually wrote (`core/WorldGenPipeline.kt:274-310`) — an undeclared layer or
feature kind is a hard failure, not a silent pass-through.

**RNG** (`core/GenRng.kt`): counter-based/SplitMix64, every stream *derived* by hashing
`(seed, stageId, stageVersion, coordinates...)` (`GenRng.derive`, `:75-83`) — there is no shared mutable
RNG anywhere, so a coordinate gets the same stream regardless of execution order or thread count.
**Params never reach the RNG** — `ParamsDigest`'s KDoc says so directly (`core/ParamsDigest.kt:39-43`):
params decide *what* the arithmetic computes, never *which* random numbers it consumes. This is the
module's core debugging habit: change a tunable and get the same world, just reshaped. `Stage.version`
*does* reach the RNG — bumping it reseeds that stage and everything downstream, so it's reserved for
code changes, never for retuning a constant.

**Versioning — three numbers, three questions.** What follows is the generator's half. The server's half —
what the boot gate does with these, the three failure modes, and **how to reset a world in development** —
is the `world-versioning` skill; read that one before bumping any of these numbers or when a boot fails
with `WORLD_PIPELINE_MISMATCH`.

| Number | Answers | Where |
|---|---|---|
| `Stage.version` / `Stage.paramsVersion` | did this stage's code / tunables change? | folded per-stage, transitively, into `WorldGenPipeline.versionVector` (`core/WorldGenPipeline.kt:124-139`) |
| `pipelineVersion` | did the *world tier* change at all? | the chunk cache key (`WorldGenPipeline.chunkCacheKey`, `:149-150`); becomes `PersistedWorld.pipelineVersion` server-side |
| `WorldParams.chunkTierVersion` | did anything **after** the stage graph change (detail noise, `Stratigraphy`, droplets, `ChunkMaterializer.VERSION`)? | folded into `pipelineVersion` at construction (`core/WorldGenPipeline.kt:64`) — it decides terrain but isn't a stage |

`ParamsDigest` (`core/ParamsDigest.kt:81-181`) hashes fields **by name, sorted by name** — reordering a
constructor is free, swapping two fields' values is not. Deliberately not `hashCode()` (`DoubleArray`'s
is identity-based — every JVM process would get a different digest) and not `toString()`
(locale/runtime-dependent float rendering).

**`WorldParams`** (`pipeline/WorldParams.kt:64-178`) is one object naming every stage's params type
— roughly 220 tunables across ~20 classes. `.resolved` (`:186-209`) forwards values one stage owns but
another must agree with (erosion's ocean margin, settlement's habitability weights, town's grading
limits, nav's habitability threshold) so two independently-defaulted copies of the same number can't
silently diverge.

Any of them can be overridden from a **params file** (`core/ParamsText.kt`, passed as `-Pparams=file`
to the viewer tasks): a flat list of dotted keys, `params-format = 1` first, where the schema is
*derived* from what readers ask for — so a key nobody reads is an error with a line number and a
nearest-key suggestion. `resource/OreTuning.kt` is the per-resource corner of it, and the one most
often wanted:

```
resource.ore.diamond.spacing   = 1.3   # candidate spacing: smaller looks in more places -> more deposits
resource.ore.diamond.abundance = 0.06  # tonnes per 1000 km², the world's total -> richer deposits
resource.ore.diamond.floor     = 2     # deposits EVERY world gets, however badly it suits diamond
```

The first two answer different halves of "how much is there": spacing decides how many finds exist,
abundance decides how rich each one is. `resource.tonnageScale` is the global version of the second
and `resource.candidateSpacing` of the first. Defaults for all three live on the `MinableOre` enum;
an unset key reads back the enum's number, so nothing is duplicated.

**Every world holds every mineable ore**, and `floor` is the promise. `ResourceStage.guarantee` tops a
short ore up from the best ground the world has, and it can only place where suitability is **above
zero** — so it cannot invent a volcano, and the deposit stands where the causal model said it should
have. Two things follow that are easy to get wrong:

- The floors are per ore (3 for the staples, 1 for the luxuries) because each one blocks
  `oreSeparation` of ground around itself, and thirteen ores at three each over-subscribes a 128 km
  world — measured, mithrandium fell from three deposits to one.
- When the full 12 km dispersal distance leaves an ore nowhere, the top-up falls back to
  `resource.guaranteeSeparation` (2.5 km) rather than leave it out. **Coverage outranks dispersal.**
  It never fires at 192 km, touches at most four deposits on a 128 km world, and is what makes 64 km
  worlds work at all.

**Gold is sized by the economy, not by `sized`.** Gold backs the coin, so `GoldEndowment` (shared with the zone's
`WorldSizing`) fixes the total and `GoldParams` splits it: the guaranteed gold deposits are three motherlodes with
75% of the lode, a late vein pass adds small veins (0.2 t floor) only 3 km from other deposits, and placer bars share
one budget of 0.45 × lode (it stays in the lodes where no river carries gold). `MinableOre.keepApart` exempts gold from
the 12 km dispersal target - other ores' discs cover nearly all land on a 128 km world, so veins only fit between
mines. `Invariants.checkGoldHoldsItsEndowment` holds the placed total to the model.

`OreCoverageTest` asserts the promise on the shipped tuning, per world. `GemDepositTest` and
`VolcanicResourceTest` deliberately build with the floors **off** (`RawGeology.PARAMS`) — on the real
defaults the floor would answer their question for them and hide an unreachable suitability arm.

**`Invariants`** (`pipeline/Invariants.kt`, ~48 named checks) is the regression harness: `sweep()`
builds N worlds in parallel and runs every check over each — physics (discharge never decreases
downstream, lakes stand above their beds), history/chronicle self-consistency, civil structure (nothing
built in water, walled settlements have a gate), mana/corruption targeting, and existence checks for
every newer subsystem (`checkTheWorldHasSpawners`, `checkDistrictsHoldTheirBuildings`, ...). Several are
explicitly framed as tripwires against a subsystem that runs and silently produces nothing — the failure
mode this module has shipped more than once.

**How `:worldgen:test` stays near five minutes** (it was seventeen). Nearly all of its time is generating worlds,
so the suite is shaped around not doing that twice, and a new test should follow the same conventions:

- **A test that reads a world asks `TestWorlds.get(config, params)`** (`src/testFixtures/.../pipeline/TestWorlds.kt`,
  which zone-server's tests use too), not `StandardWorld.build`. A world is a pure function of its config and params and is never mutated, so ten classes
  that all wanted seed 7 at 128 cells were generating it ten times. `getAll` builds a seed list side by side and
  `sweep` reduces each world to a summary without keeping it, and `sweepUpTo` does that for a test that reads nothing
  after one stage. **The exception is a test whose claim is that two builds
  agree** (`the world is reproducible from its seed`, `ParallelDeterminismTest`): given a cached world it would
  compare a world with itself and pass whatever the generator did. Call `getAll` and `sweep` from a `by lazy` or a
  test method, never from an eager companion `val` - the pool's threads deadlock on the class being initialised.
- **`Invariants.check(world, PropScan.SAMPLED)` in tests, exhaustive in sweeps.** Two of its sixty-two checks
  (`checkVegetationStandsAdvertiseFillableCapacity`, `checkNoTreeStandsInAYard`) build the props of every chunk a
  stand disc or a town's core covers - about 75 s on a 160-cell world, whatever the world size - and were nearly all
  of what `check` cost. `SAMPLED` reads a fixed number of chunks instead; the default and the `invariants` task stay
  exhaustive, and `StandardWorldTest` runs the exhaustive form on a 128-cell world so it cannot rot.
- **Classes run four at a time, longest first** (`junit-platform.properties`: parallel classes, and a `ClassOrderer`
  that reads `@Order`). Discovery is alphabetical, so without the order the two longest classes started last and the
  run waited for them. Give a class that takes more than ~30 s an `@Order`; `WorldSizeSanityTest` is `@Order(1)` and
  also runs its methods concurrently. JUnit is pinned to 5.11.4 by a BOM in `libs/worldgen/build.gradle` for the orderer.
- **`testTiming` cannot see class-initialisation time.** Gradle starts a class's clock at its first test, so a world
  built by an eager companion initialiser is charged to nothing - `PoiStageTest` hid 77 s that way. Look at the gaps
  between consecutive `<testsuite timestamp>` values in a *serial* run.

What is left is the 600-cell world in `WorldSizeSanityTest`, about 150 s alone, of which the `pond` and `coast` stages
are most (113 s of a 161 s build on seed 105; much less on other seeds). Both read like linear scans over the whole
feature list - `PondStage` filters `visible` per trough and per river, `CoastStage` builds one evaluator over every
height-affecting feature - but neither has been profiled inside, so treat that as a lead and not a finding.

**An open question, not a settled one**: river counts going 512 → 1024 km gave 7.2×, 3.5× and 6.1× for 4×
the area across three seeds — channel initiation is a threshold on catchment *area*, which should make the
network scale-free in principle, and the measurement is consistent with that but does not confirm it
(against a 44–207 spread at a single size, three samples can't separate mild superlinearity from noise). If
it matters, it wants a dozen seeds per size, not three - nothing in this cleanup pass re-measured it.

**A subsystem that is complete, tested and never *reached* looks exactly like one that works.** Cited
throughout this module's own comments (and a few in `zone-server`) as "habit 6" - a shorthand for a pattern
that shipped dead three times over: sea lanes that produced none on forty worlds because the port search
looked 3 km for a harbour, four built site kinds that produced none on any world because `year -
Int.MIN_VALUE` overflowed the interval gate, and seasonal precipitation fields that had been summed and
discarded for a year. Every test was green in all three cases. **Count the output before believing the
tests.** Where existence can't be asserted per seed - most worlds legitimately have none of a given rare
thing - pin the check to a seed that does have one, rather than writing a conditional that passes vacuously
on every seed that doesn't.

## Place names (`place/`) - the not-a-stage tier

`place/PlaceRegions.of(world)` divides the world into ~180 named areas on a 128 km world (7.5 km across at
the median) so `zone-server` can tell a player where they are without coordinates. It is **not a `Stage`**,
for `climate/WeatherRegions`' reason: nothing in the pipeline consumes it, so a stage would buy a
`paramsVersion` and a `pipelineVersion` move - invalidating every stored world - in exchange for nothing.
`civ/SettlementSpawnPoints` is the second precedent. The cost is that it reads layers off `World` directly
and so loses `LayerStore`'s undeclared-read exception; what replaces it is structural, since it runs after
the pipeline has frozen.

Three things about it are worth knowing before touching it:

- **It rasterises, against `WeatherRegions`' explicit advice.** That advice is about a categorical boundary
  being *drawn*, and a place-name boundary is not: the only observable is the metre at which a label
  changes, quantised to a kilometre. The rule that keeps it true is that **borders are never rendered to a
  player** - `viewer/RegionOverlay` (the `R` key, and one PNG from `viewerExport`) is the only renderer
  with them, deliberately, because judging the cost field needs them visible.
- **Coverage is the promise, and the seeding does not provide it.** A cost-weighted Dijkstra refuses to
  cross the coastline, so an island smaller than the seed spacing is unreachable. `RegionGrowth.assign`
  closes that itself by flooding every unclaimed component as its own region; `Invariants` asserts it per
  seed.
- **`Names.region` adds no word pool**, which is why this whole tier moves no version number: it draws on
  the existing `STYLES` pools with new salts, and `Names.catalogueDigest()` hashes pools, not salts.
  `PlaceRegionsTest` pins the digest, so that claim is asserted rather than assumed.

`RegionCalibrationTest` is `@Disabled` and holds the measurements every constant here came from - relief
percentiles, region widths per spacing. Read it before changing `RegionParams.spacing` or
`RegionKind`'s thresholds; the first guesses at both were wrong (nine regions in ten came back as fells).

`place/Provinces.of(world, regions)` groups the regions around capitals (towns, cities and the home
settlements) plus wild seats where land is over 30 km from any capital. It is not a stage either, so a change
to its rules or to `RegionParams`/`ProvinceParams` moves `Provinces.partitionVersion` instead of
`pipelineVersion`. Any zone row stored per region or province carries that version.

## The vector feature system (`vector/`)

Five geometry primitives implement `VectorFeature` (`vector/VectorFeature.kt:335-384`), each evaluated
column-by-column via `evaluateColumn`:

- **`PolylineFeature`** (`vector/PolylineFeature.kt:35`) — the workhorse: a centerline + per-vertex
  `StationTable` + a height profile. Rivers, glacial troughs, roads, moraines, fjord axes are all this
  with a different profile.
- **`AreaFeature`** (`vector/AreaFeature.kt:69`) — a closed `Ring` + optional profile, for lakes, fans,
  deltas, coastlines. `Ring.MAX_EXTENT` (100 km — where the fixed-point cross product would overflow) and
  the much tighter `AreaFeature.MAX_AREA_EXTENT` (8 km — measured from `FeatureIndex`'s real overflow
  threshold) are two separate caps for two separate reasons.
- **`PointFeature`** (`vector/PointFeature.kt:32`) — a radial disc, mainly to smooth river confluences
  where two `MIN`-blended cuts would otherwise leave a hard crease along the bisector.
- **`MarkerFeature`**/**`PointMarker`** — geometry + attributes only, `affectsHeight = false`: plate
  boundaries, ore deposits, cave systems, every history site.
- **`FootprintFeature`** (`vector/FootprintFeature.kt:38`) — an oriented rectangle (two dot products),
  cheap, for buildings.

**`Ring`** (`vector/Ring.kt:85`) is deliberately not "a `Polyline` with a repeated endpoint" — its KDoc
lists six ways that breaks. `contains()` is a crossing-number test done **entirely in fixed-point
integers** (`vector/Quantize.kt`), so two chunks straddling a shoreline can never disagree about it by a
rounding difference.

**`StationTable`** (`vector/StationTable.kt:28`) holds per-vertex attributes (width, depth, floor
elevation, ...) with Catmull-Rom interpolation over arc-length. Two flavors: **open** (clamped ends, for
a `Polyline`) and **periodic** (wrapped neighbours, for a `Ring` — continuous *slope*, not just value, at
the seam). Every `Profiles`/`AreaProfiles` cross-section is a pure function of
`(distance, u, station, base)` with **no captured constructor state**, specifically so a future export
codec needs only a profile name plus a table it already has.

**Blend modes** (`vector/VectorFeature.kt:18-30`): `MIN` (carve — rivers, troughs, fjords), `MAX` (raise
— levees), `REPLACE` (overwrite — grading, road surface), `ADD` (pile on — moraines, alluvial fans).
`FeatureEvaluator` (`vector/FeatureEvaluator.kt:17`) applies every feature touching a column in
`(priority, id)` order, so a road follows the valley floor a river already cut.

**`FeatureIndex`** (`vector/FeatureIndex.kt:51`) is a uniform grid of feature-ID buckets, not an R-tree
— features are broadly uniform density and everything fits in RAM. Rebuilt after each vector-producing
stage, frozen once the world tier finishes. The measured hot spot is a town bucket holding up to 37% of a
world's features; the "overflow" list this was originally sized around is essentially always empty.

**Connection to the chunk tier**: `world.features.query(bounds)` is the only read path.
`GeneratedWorld.contentSlabsOf` (`pipeline/StandardWorld.kt:120-154`) and `ChunkMaterializer` both go
through it, and `FeatureEvaluator` is built fresh per chunk from the query result — so a viewer drawing
`outline()` can never diverge from what actually generates.

## The chunk tier (`voxel/`)

`ChunkMaterializer.materialize()` (`voxel/ChunkMaterializer.kt:165`) per chunk: one `features.query(...)`
(`:172`), builds per-chunk samplers (river/pond water, lava, ore veins, bridge decks, town structures,
cave network, `:173-181`), then `fillColumn` (`:470-717`) per column in fixed order (class KDoc
`:58-72`): water-surface contest → bare-rock/soil/blight → **basement fill** → **sedimentary beds**
(`Stratigraphy`) → **soil** → **surface cap** → **fluid/ice** → **ore substitution in place** (never eats
soil/cap) → **bridge decks** → **structures + caves**, additions written first, **removals (carving)
applied last**.

**Carving is subtraction, and it runs last.** `StructureSpans.remove()` (`voxel/TownStructures.kt:96`)
spells removal as `BlockType.AIR` — the same vocabulary `ChunkDelta.set(..., AIR)` uses for a player
breaking a block — so generation and player digging share one representation. Carving after every
addition is the only order with correct semantics: a mine shaft has to be able to pierce its own
masonry collar. The asymmetry to remember: a void's **floor** rounds by the fill rule (fractional,
matches how ground's own top voxel is treated) and its **ceiling** rounds by the centre rule (whole
voxel) — a fractional ceiling would read as a standable floor *inside solid rock* to `WalkableTile` and
`ColumnSummary`, so the cost (up to one voxel of head height) is the right trade.

Trees, crystals, and aetherite are **not written into the voxel grid** — `VegetationScatter`/
`CrystalScatter`/`AetheriteScatter` only feed `ChunkMaterializer.propsIn()` (`:250-273`), returning
`PropInstances` for a runtime to turn into entities. A billion trees per world costs nothing because
there's no per-tree storage anywhere; `trunkSite` still vetoes placement against streets/bridges/
buildings/caves so nothing spawns inside a wall.

`ChunkMaterializer.VERSION` is a hand-incremented tier version — separate from any
`Stage.version` — folded into `WorldParams.chunkTierVersion`. It climbed to 10 across the branch that
built subtraction, vegetation, blighted cover, wounds, bare rock, lava, props and points of interest, and
was reset to 1 in this cleanup pass alongside every `Stage.version` (see Cross-cutting mechanisms above)
for the same reason: still pre-release, so none of those ten bumps had a real counterparty yet. The git
history holds the old changelog. Expect this number to climb again the moment a materialisation change
actually ships to a client — it is not a promise that the tier will never change again, only that nothing
has shipped to make the bumps so far mean anything.

### Ground loot and set dressing (`voxel/LootScatter`, `dress/`, `voxel/FixtureProps`)

**Ground loot** is six more scatters on their own lattices: `BOULDER` (by stoniness - thin soil, a rocky biome,
glacial ground near a `MORAINE`/`GLACIAL_TROUGH` - broken in the zone for quarried stone and flint), `LOOSE_STONE`
(the same stoniness with a high floor, so a new player always finds one), `STICK` (by `Biome.canopy`), `RESIN`
(canopy times a conifer share of the biome - taiga, temperate rainforest, a little temperate forest - as there are no
tree species), `SAND` (beaches, a little desert) and `AMETHYST` (alpine land, half as much on thin soil, a small floor
elsewhere). Nothing
lies in a `FIELD`, a `SETTLEMENT_GRADING` disc or a `CEMETERY`. Seed 7: 3.1 / 8.4 / 6.2 per hectare.

**Set dressing** is one `PropKind.FIXTURE` with `dress/FixtureKind`'s ordinal as sub-kind (the `POI` pattern - four
kind bits are nearly spent: 15 of 16) and the style (`FenceStyle`, `CropStyle`, a model) in `PropFlags.fixture`'s
bits, which the zone sends as the variant instead of a roll. The split that matters:

- **Sparse things that need the whole world are `FIXTURE` markers** from `DressingStage`: piers (deck elevation on
  the marker, the only fixtures standing on water) and their boats, wells, windmills, signposts and milestones
  (settlement indices, distances and compass bearings per arm on the marker - the zone renders the text), lantern
  lines (settlement + order, which the zone's lamplighter walks), cairns, inn houses, outcrops, and the
  `NAMED_GRAVE`s of chronicle figures who died at home with no tomb.
- **Dense things are derived per chunk** by `FixtureProps`: a fence run per `FIELD`/`CEMETERY` ring edge (gate gap on
  one edge), 32 m crop tiles along the field's `bearing`, haystacks and scarecrows, and plain headstones on the
  `dress/Plots` grid the named graves left free. Never stored, like trees.

Two traps: `PropSite` answers only for its own chunk's columns, so ground is asked only after ownership is
settled (a fence run's far end in the next chunk is that chunk's business); and a fixture's own clearance test
(`DressingStage.World.isClear`) counts road treads, so a fixture placed *beside* a road must sit further out than
`tread + ROAD_MARGIN` or it vetoes itself - milestones did, and came out zero on every world until counted.
Settlements in this generator rarely stand on the shore, so most seeds have no pier; `DressingStageTest` pins
piers to seed 3.


### Encoding & storage (`voxel/`, `store/`)

- **`BlockType`** — 64 declared types, `id` explicit (never ordinal-derived) and **dense, 0-63**: fluids
  0-3, rock 4-8 (`GRANITE`, `BASALT`, `OBSIDIAN`, `STONE`, `LIMESTONE`), unconsolidated 9-12
  (incl. `MUD`), surface cover 13-15, blighted twins 16-18, worked stone 19-20 (`MASONRY`,
  `COBBLESTONE`), ore/gem 21-62 in fourteen contiguous grade-triples, then `PACKED_EARTH` 63 (a road's tread,
  laid by `voxel/RoadSurfaces`). The ids were sparse in bands of
  ten until the palette cleanup, which deleted the building materials (a building is a
  `PropKind.BUILDING` now, not voxels), folded four sedimentary rocks into `STONE` + `LIMESTONE`
  (limestone kept *only* because `Stratigraphy.SOLUBLE` gates every cave on it), folded `PEAT`/`CLAY`
  into `MUD`, and added four gems. **Every id now fits in six bits**, which `RleCodec`'s declined
  merged-run format was measured against back when it did not — worth re-measuring, and the headroom is
  two ids, not thirty.
- **`RleCodec`** (`voxel/RleCodec.kt`) — `VERSION = 2` (`:78`), the **one** version number that survived
  the stage-version reset, because it's a wire-protocol byte named `CHUNK_ENCODING_RLE_V2` in
  `chunk.proto`. Two separate run-length streams (blocks, then occupancy), not interleaved. A tighter
  merged-run format was measured (−24.5% bytes) and **declined** — the KDoc records the numbers rather
  than the aspiration.
- **`store/ChunkCache`** (`store/ChunkCache.kt:63`) — in-process LRU (`hot`, default 512) → chained
  `ChunkBlobStore` tiers → `generate` fallback. `ChunkKey` folds `(seed, pipelineVersion, chunk)`. Encodes
  a fresh chunk only when it has tiers to write it to. `peek` never generates; `adopt` takes a base
  generated on another thread, which is how zone-server's chunk workers fill it. zone-server passes no
  tiers: its `generate` is `ChunkService.loadBase`, which first decodes the chunk's revision-0 wire payload
  from `EncodedChunkCache` (bounded by `chunk-stream.encoded-cache-size`) and only generates without one.
- **`store/ChunkStore`** (`store/ChunkStore.kt:51`) — `merged()` (base ⊕ delta, or a baked blob) is the
  *only* read path, enforcing server-authoritative geometry. `carve()` is batch-only and enforces
  occupancy-never-rises. **`bakedKeyOf` (`:288-289`) now folds in `pipelineVersion`** — a reversal of an
  earlier "deliberately omit it" decision, made because omitting it let a stale build's baked chunk read
  back indistinguishable from a fresh one. Any doc claiming otherwise is describing the prior state.
  `editOf()`/`restore()` hand an edited chunk out and take it back (`store/ChunkEdit.kt`: removals, or the
  baked blob); `restore` fires no `onChanged`. This is how zone-server keeps edits across a restart.
- **`store/VersionGate`** (`store/VersionGate.kt:73`) — three independently-diagnosable versions
  (`pipelineVersion`, `blockPaletteVersion`, `chunkFormatVersion = RleCodec.VERSION`); `check()` returns
  `Compatible` / `Incompatible(reason)` / `ServerAuthoritativeOnly`.

### Derived structures (`derived/`)

`ChunkDelta` (player edits, sparse), `ColumnSummary` (surface/water/shelter/void-ceiling heights),
`OpacityGrid` (4×-downsampled line-of-sight), `WalkableTile` (CSR standable-height spans), all owned by
`DerivedStore` with a rate-limited rebuild budget. **Only `WalkableTile` has a real gameplay reader
today** — `zone-server`'s local pathfinding queries it directly for 45°-rule walkability.
`OpacityGrid`/`ColumnSummary` remain unread outside `worldgen` itself; don't assume line-of-sight or
shelter logic exists just because the derived layer does.

**And that one reader fired for the first time only recently — habit 6, in this module's own store.**
Every accessor built on demand, `invalidate` early-returned when there was no entry, and the only
production callers guarded themselves on `isTracked` first: so `entries` stayed empty forever, the queue
`rebuild` drains was never filled, and `surfaceAt`/`canStep`/`isResident` answered null-or-false for the
whole life of every server process. Movement silently trusted the client's own z instead. `track(chunk)`
exists so residency can be *pushed in* by whoever knows which chunks matter — `zone-server` drives it off
`ChunkSubscriptionService.onFirstSubscriber`/`onLastSubscriber` — and a queued chunk with no entry is now a
first build rather than a skipped one. Count the output before believing the tests: all thirty passed.

## zone-server integration

The world tier is **regenerated at boot, never persisted** — rasters/features are a pure function of
`(seed, dimensions)`, so persisting them would only be persisting a cache. What players change (voxel
edits) is stored over that regenerated base: one `chunk_edit` row per edited chunk
(`world/persistence/PersistedChunkEdit.kt`), written by `ChunkEditJournal` every
`chunk-stream.edit-flush-seconds` and at shutdown, restored by `ChunkEditBootRunner` (`@Order(8)`).

- **`PersistedWorld`** (real JPA entity, `servers/zone-server/.../world/persistence/PersistedWorld.kt`) — name, seed,
  dimensions, `wrapX`/`wrapY`, and the three version columns from `VersionGate` above, plus a
  `shapeVersion` hash over every `WorldConfig` field that decides terrain shape.
- **`WorldGenerationBootRunner`** — `@Order(1) CommandLineRunner`, runs before entity loading, the ECS
  loop, or the socket server, so nothing can observe a world that doesn't exist yet.
- **On-mismatch policy** (`servers/zone-server/.../world/WorldService.kt`, `WorldGenConfig.OnMismatch`) — three
  distinct failure modes, not one check: the row can't rebuild its own config (**always fatal** — a
  `WorldConfig` field with no column means the row describes a *different* world silently), the pipeline
  moved (`REFUSE` default / `REGENERATE` / `IGNORE`), or the requested settings changed (warned always,
  acted on only by `REGENERATE`, since a running world quietly keeping its own dimensions is correct
  behaviour, not a bug).
- **Chunk streaming is fully wired** — `servers/zone-server/.../world/stream/` (`ChunkService`,
  `ChunkStreamSystem`) runs `ChunkCache → ChunkStore → DerivedStore` on the tick thread, except that an
  unedited chunk's materialise + RLE + deflate runs on `ChunkWorkers` threads (`chunk-stream.encode-workers`,
  0 = inline, which tests use) under a global `encodes-per-tick` budget. Protocol is
  announce-then-serve: `ChunkManifestSMSG` lists `(position, revision)` pairs for the view volume, the
  client requests only what it's missing (`ChunkRequestCMSG` → `ChunkDataSMSG`), edits fan out as
  `ChunkPatchSMSG`. `ChunkStaticEntitiesSMSG` streams the props from `propsIn()` above (trees, crystals,
  wound spires) to a dedicated client renderer.
- **Which vertical slabs get streamed is answered in two halves, and only one of them lives here.**
  `GeneratedWorld.contentSlabsOf` (`pipeline/StandardWorld.kt:121-155`) covers the generated half — the
  terrain heightfield span unioned with intersecting cave passages — and `ChunkService.computeSurfaceSlabs`
  unions it in alongside its own terrain span and the sea-surface pair. (An earlier version of this note
  said it did *not*, which was true and cost a player walking into a cave the ground in front of them; it
  is fixed.) The other half cannot live here at all: **`contentSlabsOf` is generation-only and knows
  nothing about `ChunkDelta`**, so a shaft a player carves through the floor of the lowest slab their
  column's ground reaches is content in a slab this function will never name. `ChunkService` keeps its own
  `editedSlabs` index for that, fed from the one funnel every content change passes through, and unions it
  over the cached generated set on read — which is why that cache still needs no invalidation path. The
  heightfield genuinely cannot express a hole; do not re-derive the offered set from it alone.
- **Master spawn points** — `civ/SettlementSpawnPoints.kt` (pure function, not a stage — it produces
  nothing the pipeline consumes) offers `MAX_HOME_CANDIDATES = 3` settlements, the 2nd/3rd/4th largest
  standing ones, never the obvious capital; `SpawnerStage` reads the same constant for its home safety
  ring, so the number lives in exactly one place. `zone-server`'s `MasterSpawnPointService` computes and
  **caches the rows in the DB once per world** — changing the count does not re-offer on an existing
  world until `WorldProvisioning.recreate` clears the table.

The client (`clients/godot/src/Game/World/ChunkEngine.cs`) mirrors the server's decode/palette/patch
version as `ChunkEngine.Version` — **3** on the client against `ChunkMaterializer.VERSION`'s **6** on the
server. They were both reset to 1 together and have since diverged, exactly as this paragraph used to
predict they would: one is wire/decode compatibility and the other terrain-generation compatibility, so a
change to what a column materialises into moves the server's and leaves the client's alone. Do not read
them as a pair that should match. `Mesh/BlockAppearance.cs` mirrors the block palette by hand (not transmitted over the
wire) and meshes via surface-nets, sampling `Occupancy` at cell corners for exact partial-voxel
reconstruction. `StaticEntityRenderer.cs` renders `ChunkStaticEntitiesSMSG` batches with placeholder
meshes — functional, no art yet.

## Viewer / CLI tooling (`viewer/`, Gradle tasks)

| Task | Entry point | Purpose |
|---|---|---|
| `:worldgen:viewer` / `:worldgen:viewerExport` | `ViewerMain` | interactive Swing layer/feature/voxel inspector; export mode renders every layer to PNG (CI-safe) |
| `:worldgen:probe` | `ProbeMain` | prints a small window as text, one char per voxel column — fine enough to see individual river channels; `-Pedges` measures how straight every biome, snow, shore, ice and blight boundary in the world is at player scale |
| `:worldgen:diff` | `DiffMain` | two worlds (two seeds *or* two params files, never both) → table of mean/worst difference per layer, loudest first |
| `:worldgen:bench` | `BenchMain` | serial vs. parallel world-tier build timing |
| `:worldgen:chronicle` | `ChronicleMain` | prints generated history: events, figures, artifacts, sites, `-Pyear` scrubbing |
| `:worldgen:town` | `TownMain` | inspects one settlement: layout, economy, history, `-Pwhy` precondition trace |
| `:worldgen:invariants` | `InvariantsMain` | seed-sweep regression: builds N worlds, runs every `Invariants` check, reports violations |
| `:worldgen:checkBoundaries` | — | build-time purity check (wired into `check`): no I/O import outside `viewer/` |

## The history log is a third world-tier product

`core/Chronicle.kt` is an append-only event store, and it genuinely is a different kind of thing from the
other two: a raster is addressed by position, a feature by position and kind, and an event by **year and
actor** — "what happened to this town", "who held this sword before it was buried", "which war produced
this ruin". None of those is a spatial query, and forcing them into the feature store would mean either a
marker per event (hundreds of thousands of zero-extent points no chunk will ever want) or losing the
causal links between them, which are the entire product. What *does* go in the feature store is the
physical residue — `RUIN`, `BATTLEFIELD`, `TOMB`, `MONUMENT` and the rest of `HistoryStage`'s output above
— because those are places with extent, and chunk generation has to know about them. `StageResult` carries
a `chronicle`, `StageOutput.History` exists as its own kind, and `GenContext.chronicle()` is scoped the
same way layers and features are: a stage that reads the log without declaring `HistoryStage` throws,
rather than quietly seeing an empty history and laying out a town with no walls.

**Names are seeds, not strings.** A station channel is a `Double`, so a `RUIN` marker can't hold the name
of the town it used to be — but it can hold a 48-bit integer, and that integer plus `history/Names.kt` *is*
the name. A settlement, its ruin, its tomb and every event about it all carry the name for eight bytes
rather than four copies of a string, and any tool can print any name with no lookup table. The cost: the
seed is derived from the entity and the world seed rather than from a counter, specifically so that
changing the naming logic is a cosmetic diff rather than a silent rewrite of every name in every existing
world — and it is still a change nobody should make once a world has shipped.

## Ground truth

`pipeline/StandardWorld.kt`, the `Stage` subclasses' own `dependencies`/`outputs`, and
`pipeline/Invariants.kt` are ground truth for anything this skill and this skill alone does not settle.
The module previously carried two long-form docs at the repo root that drifted out of sync with the code
by whole subsystems before being folded into this skill and into `bestia-docs`' server-side
world-generation page, then deleted — see the note at the top of this file. Don't recreate that failure
mode: a fact here that's wrong is worse than no fact, so when this skill and the source disagree, the
source wins, and the skill should be corrected in the same change that made it wrong.
