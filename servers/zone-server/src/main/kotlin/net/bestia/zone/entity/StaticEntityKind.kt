package net.bestia.zone.entity

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.poi.PoiKind
import net.bestia.worldgen.voxel.HerbKind
import net.bestia.worldgen.voxel.PropKind

/**
 * A kind of entity that is placed once and then stands still.
 *
 * Deliberately wider than worldgen's [PropKind]: that enum names what the *generator* emits, and this one
 * names everything that reaches a client through the static entity channel - which will also carry the walls
 * and structures players build. Those are ordinary persisted entities with nothing generated about them, and
 * they want the same cheap per-chunk delivery, so the delivery mechanism has to be keyed on something broader
 * than "what the generator produced".
 *
 * The buildings a town is made of were the other half of that sentence, and they have now arrived - see
 * [BUILDING_KINDS].
 *
 * The ordinal reaches the wire, so **append only**.
 */
enum class StaticEntityKind {

  TREE,
  BLIGHTED_TREE,
  MANA_CRYSTAL_SMALL,
  MANA_CRYSTAL_LARGE,
  WOUND_SPIRE,
  AETHERITE_SHARD_SMALL,
  AETHERITE_SHARD_LARGE,

  // The POIs, one per entry in worldgen's `PoiKind` and joined to it by name - see [ofPoi]. Entities rather
  // than props, drawn through `EntityVisual(STRUCTURE, ordinal)`. A constant each, so each has its own scene and
  // its own `prop-kinds.yml` row.
  POI_LOST_GRAVE,
  POI_STANDING_STONES,
  POI_BROKEN_OBELISK,
  POI_WAYSTONE,
  POI_PETRIFIED_TREE,
  POI_SUNKEN_IDOL,

  // The buildings a town lays out, one per entry in worldgen's `BuildingFunction` and joined to it by name -
  // see [BUILDING_KINDS]. `FORTIFICATION` is absent on purpose and is the one function with no constant here:
  // a keep and a wall tower are still voxels, because a wall circuit an agent can walk through is not a wall.
  //
  // A constant each rather than one `BUILDING` kind plus a discriminator, for the reason the POI block above
  // gives: a client dispatches a *mesh* on this value, and a barn has nothing in common with a temple. It is
  // also what gives each of them its own `prop-kinds.yml` row, so the interaction a shop eventually needs -
  // a door, an owner, a stock of goods - is not shared with a warehouse's.
  //
  // `MARKET` is the exception to the name join: a town's market hall is its auction house.
  AUCTION_HOUSE,
  BUILDING_TEMPLE,
  BUILDING_CIVIC,
  BUILDING_SHOP,
  BUILDING_CRAFT,
  BUILDING_WAREHOUSE,
  BUILDING_INN,
  BUILDING_RESIDENCE,
  BUILDING_FARM,

  // The crafting stations a player puts up, and the first entries here that no generator produces - which is
  // what the class note above has been describing since it was written. They reach a client through the same
  // per-chunk static entity channel as a tree, and they come from `PlayerStructureSource` rather than from
  // `GeneratedPropSource`, so their `WorldObjectSite.propId` is 0.
  WORKBENCH,
  FURNACE,
  FORGE,

  // The ground cover: worldgen's HERB, SHRUB and REED, each with its blighted twin. Split on `blighted` like
  // the trees and for the trees' reason - a corrupted herb is a different model, not a tint.
  //
  // A blighted *reed* looks like a kind nothing can ask for, since corruption is zero over water. It is not:
  // a reed stands on the shore rather than in the lake, corruption is sampled bilinearly, and a shore in a
  // corrupted province reads a non-zero value. Uniform with the other two is cheaper than an exception whose
  // premise does not hold.
  HERB,
  BLIGHTED_HERB,
  SHRUB,
  BLIGHTED_SHRUB,
  REED,
  BLIGHTED_REED,

  // The ward stone at each home village. An always-present entity the client draws as a structure, so this names
  // its model; it never travels the static channel.
  WARD_STONE,

  // A guild's War Banner, drawn like the ward stone: an ordinary entity, never on the static channel.
  WAR_BANNER,

  // What lies on the ground: worldgen's BOULDER, LOOSE_STONE and STICK. No blighted split - a stone on corrupted
  // ground is the same stone, and a twin model would be art for nothing.
  BOULDER,
  LOOSE_STONE,
  STICK,

  // What people put up: one per entry in worldgen's `FixtureKind`, joined to it by name - see [FIXTURE_KINDS].
  // A constant each for the POI block's reason: a client draws a pier and a lantern with nothing in common.
  FIXTURE_PIER,
  FIXTURE_BOAT,
  FIXTURE_FENCE,
  FIXTURE_CROP,
  FIXTURE_HAYSTACK,
  FIXTURE_SCARECROW,
  FIXTURE_WINDMILL,
  FIXTURE_WELL,
  FIXTURE_SIGNPOST,
  FIXTURE_MILESTONE,
  FIXTURE_LANTERN,
  FIXTURE_CAIRN,
  FIXTURE_GRAVESTONE,
  FIXTURE_NAMED_GRAVE,
  FIXTURE_OUTCROP,
  FIXTURE_INN,

  // Modular building pieces a player puts up. Unlike a station, each one blocks movement with the cells
  // `structure-pieces.yml` gives it.
  STRUCTURE_WALL,
  STRUCTURE_FLOOR,
  STRUCTURE_STAIRS,

  // The station of Cooking. Unlike the other stations it burns down, see `Campfire`.
  CAMPFIRE,

  // Worldgen's RESIN, under the conifers. With the ground loot above in spirit, appended here for the ordinal.
  RESIN,

  // A ring of Mana Concentrate with a focus stone, where a group holds a ritual. Used up when the ritual ends.
  MANA_CIRCLE,

  // A player's storage: holds items rather than working them. See `ChestKitScript`.
  CHEST,

  // A surveyor's instrument on its tripod: Cartography is cast at it, and its chart is collected from it.
  THEODOLITE,

  // The rare herbs: worldgen's HERB with a `HerbKind` other than WILD on its sub-kind. A wild herb stays HERB (or
  // BLIGHTED_HERB); a ghost herb already grows only on blighted ground, so none of these has a blighted twin.
  MEDICINAL_HERB,
  MANA_HERB,
  FROST_HERB,
  SUN_HERB,
  GHOST_HERB,

  // A Trader's street stall, drawn like the War Banner: an ordinary entity for an hour, never on the static channel.
  STREET_STALL,

  // The sign a player settlement grows around. Drawn like the ward stone: an ordinary entity once it stands, never
  // on the static channel, because its health grows with the town.
  CITY_SIGN,

  // A post office players built in their town. The post runs it, see `PostOffices`.
  POST_OFFICE,

  // Worldgen's FixtureKind.CAMP, appended here for the ordinal rather than beside the other fixtures.
  FIXTURE_CAMP,

  // Breeding: player structures like the stations, but they pair bestias and hatch eggs instead of crafting.
  BREEDING_FARM,
  INCUBATOR,

  // Dug over ore by its owner's bestias. See `MiningShaftKitScript`.
  MINING_SHAFT,

  // A Sage's Warp Portal, one at each end: an ordinary entity for 30 s, never on the static channel.
  WARP_PORTAL,

  // Worldgen's FixtureKind.SEAL_CRYSTAL, appended here for the ordinal. Breaking it wakes the bound world boss.
  FIXTURE_SEAL_CRYSTAL,

  // The hidden eye where a Sage's Scry looks, for as long as it looks. Seen only once Ruwach uncovers it.
  SCRY_EYE,

  // The stations of the material chains: hide to leather, fibre to cloth, sand to glass, glass to bottles and
  // lenses. Player structures like the workbench, put up from a kit. See the crafting chains in the docs.
  TANNING_RACK,
  LOOM,
  GLASS_FURNACE,
  GLASSBLOWING_BENCH,

  // Worldgen's SAND, on the beaches. Ground loot like the stick and the resin, appended here for the ordinal.
  SAND_PILE,

  // What lies on a battlefield: worldgen's battlefield fixtures, appended for the ordinal.
  FIXTURE_BONES,
  FIXTURE_RUSTED_BLADE,
  FIXTURE_BROKEN_SHIELD,
  FIXTURE_BANNER_RAG,
  FIXTURE_GIANT_REMAINS,

  /** A town's quest board, an entity like the city sign so it can carry which quests are open. */
  BLACKBOARD,

  // The Alchemist's and the Miner's stations, appended for the ordinal.
  ALCHEMY_LABORATORY,
  GEM_CUT_STATION,
  TRANSMUTATION_WORKBENCH,

  // A Guild Stronghold's three looks, all ordinary entities: the golden sprout of an awake Empyrite Seed, the site a
  // guild works on after planting, and the Empyrite itself. See the stronghold package.
  EMPYRITE_SEED,
  EMPYRITE_SITE,
  EMPYRITE,

  /** A player town's storage center, where masters keep the bestia they do not take along. */
  BESTIA_CENTER,

  /** Where an Artificer etches a Bestia into a cut gem. */
  CARVING_TABLE,

  // Worldgen's AMETHYST, mostly in the mountains. Ground loot like the stick and the sand, appended for the ordinal.
  AMETHYST_CLUSTER,

  // The scars thick mana leaves on the land, one look per kind of ground. They stay after the mana falls and
  // cannot be broken; see `OmenScars`.
  OMEN_STONE_RING,
  OMEN_FLOATING_STONES,
  OMEN_CRYSTAL_BLOOM,
  OMEN_GLASS_SAND,
  OMEN_TWISTED_TREE,
  OMEN_FUNGUS_RING,

  /** The gate of an open rift, an entity like the Empyrite so it can carry which rift it belongs to. */
  RIFT_GATE,

  /** A player town's inn, where masters set their save point and have their bestias tended. */
  INN,

  /** What a sealed rift leaves: a stone that holds all the mana the rift gathered. */
  SEAL_STONE,

  /** A Scholar's lookout in the wild, where Observation senses the events brewing around. */
  OBSERVATION_OUTPOST,

  /** Where a Trader mints gold bars into coin. */
  MINT,

  /**
   * A forage patch: worldgen's HERB with `HerbKind.FORAGE`. Picked like a herb, but what it yields is rolled from
   * the biome it grows in, see `forage.yml`.
   */
  FORAGE_PATCH,

  /** A Cornerstone a member of an Order put down: the site its Order raises a temple on, see `faction/temple`. */
  TEMPLE_SITE,

  /** An Order's finished temple, raised as an entity with health like the Empyrite, see `faction/temple`. */
  TEMPLE,

  /** A Shrine of Atonement, where a master buys off a heavy honor debt. Nothing can break it, see `atonement`. */
  ATONEMENT_SHRINE,

  /** An Artificer's Mana Harvester: grows mana crystals out of mana dust and the mana in the air, see `artificer`. */
  MANA_HARVESTER,

  /** A Magic Artisan's Enchantment Altar, where an item is bound with a permanent enchantment, see `artificer`. */
  ENCHANTMENT_ALTAR,

  /** The treasury box at a temple door, which holds the artifacts the town keeps, see `reliquary`. */
  RELIQUARY,

  /** The sign in a generated town's centre, where players fund its works. Raised at boot, see `TownSigns`. */
  TOWN_SIGN,

  // Building pieces after the first three, appended for the ordinal; see STRUCTURE_WALL.
  STRUCTURE_DOORWAY,
  STRUCTURE_ROOF,

  /** An Eternity ward pillar: soaks the mana around it into its charge until it is emptied, see `worldevent/ward`. */
  WARD_PILLAR,

  // A god's house, furnished from the temple prefabs' anchors and its door; see `pantheon/TempleFurnishings`. The
  // domain-marked ones carry the town god's `Domain` ordinal as their variant, the statue the sacred `BeastKind`'s.
  TEMPLE_ALTAR,
  TEMPLE_IDOL,
  TEMPLE_BRAZIER,
  TEMPLE_PEW,
  OFFERING_BOWL,
  TEMPLE_BANNER,
  SACRED_STATUE,
  TEMPLE_BELL,

  /** What is left of a ruined town's idol, at its centre. */
  FALLEN_IDOL,

  /** One fallen soldier on a battlefield or by a ruin, where a family's heirloom lies, see `heirloom`. */
  FIXTURE_FALLEN_REMAINS,

  /** A big chest by the founder's tomb of an old house, which its heirs open, see `questgen`. */
  HEIR_CHEST,

  /** Worldgen's FixtureKind.STREET_TORCH, appended here for the ordinal rather than beside the other fixtures. */
  FIXTURE_STREET_TORCH,

  /** A bed a body lies down in, see `BedScript`. */
  BED;

  /** A scar the mana left, which nothing may break. */
  val isOmen: Boolean get() = name.startsWith("OMEN_")

  /** Placed at runtime by the mana and kept until something says otherwise: the scars, seal stones and ward pillars. */
  val isLeftByMana: Boolean get() = isOmen || this == SEAL_STONE || this == WARD_PILLAR

  /** A temple's furnishing, which stands for its god and is no target. */
  val isTempleFurnishing: Boolean
    get() {
      return this in TEMPLE_FURNISHINGS
    }

  /** Nothing may break it, so nothing promotes it to a combat entity. */
  val isUnbreakable: Boolean
    get() {
      return isLeftByMana || isTempleFurnishing || this == HEIR_CHEST || this == BED
    }

  /**
   * Whether this is a building, whose walls are voxels rather than something drawn from the prop alone.
   *
   * The distinction matters wherever a prop's fate is decided by the ground under it: undermining a house is
   * not the same event as undermining a tree, because the masonry is still standing and is still terrain.
   */
  val isBuilding: Boolean
    get() {
      return this in BUILDING_KINDS
    }

  companion object {

    /**
     * The runtime kind for a generated prop.
     *
     * Splits a generator kind into several constants wherever its *flags* are a visual: a blighted tree and a
     * green one are different models, and the two crystal sizes are different meshes. Keeping that split here
     * rather than sending the flags means a client dispatches on one value instead of decoding a bitfield, and
     * one more variant costs one enum constant.
     *
     * The counts deliberately go unstated. This said "three kinds into five" while the generator had four and
     * this had seven, because a number in a comment is a number nobody updates.
     */
    fun of(kind: PropKind, blighted: Boolean, large: Boolean, subKind: Int = 0): StaticEntityKind = when (kind) {
      PropKind.TREE -> if (blighted) BLIGHTED_TREE else TREE
      PropKind.MANA_CRYSTAL -> if (large) MANA_CRYSTAL_LARGE else MANA_CRYSTAL_SMALL
      PropKind.WOUND_SPIRE -> WOUND_SPIRE
      // Split on size like the crystals and **not** on `blighted`, which is always true for a shard: the
      // generator sets that flag by construction because corrupted rock is what makes a body yield aetherite
      // at all, so a clean variant would be a mesh nothing can ever ask for.
      PropKind.AETHERITE_SHARD -> if (large) AETHERITE_SHARD_LARGE else AETHERITE_SHARD_SMALL
      // `BuildingFunction`'s ordinal, on `subKind`: sixteen `PropKind`s do not stretch to ten building
      // functions - see `PropInstances.subKindAt`.
      //
      // The null is `FORTIFICATION`, and it is a hard failure rather than a fallback. A fortification is
      // voxels, so `BuildingProps` filters it out before it can ever become a prop; one arriving here means
      // that filter and this table have drifted apart, and quietly drawing it as a residence would put a
      // farmhouse where a gate tower should be and tell nobody.
      PropKind.BUILDING -> requireNotNull(BUILDING_KINDS[subKind]) {
        "BuildingFunction.${BuildingFunction.entries[subKind]} has no StaticEntityKind; it should never " +
            "have been emitted as a prop - see BuildingProps"
      }
      // No table for these three, unlike the building block above, and the difference is that those
      // dispatch on a *different* enum's ordinal - which a `when` cannot see, so they need a name join checked
      // at class load. `PropKind` is this `when`'s own subject, so a kind appended in worldgen without an arm
      // here is a compile error, which is the stronger guard.
      PropKind.HERB -> when (HerbKind.entries[subKind]) {
        HerbKind.WILD -> if (blighted) BLIGHTED_HERB else HERB
        HerbKind.MEDICINAL -> MEDICINAL_HERB
        HerbKind.MANA -> MANA_HERB
        HerbKind.FROST -> FROST_HERB
        HerbKind.SUN -> SUN_HERB
        HerbKind.GHOST -> GHOST_HERB
        HerbKind.FORAGE -> FORAGE_PATCH
      }
      PropKind.SHRUB -> if (blighted) BLIGHTED_SHRUB else SHRUB
      PropKind.REED -> if (blighted) BLIGHTED_REED else REED
      PropKind.BOULDER -> BOULDER
      PropKind.LOOSE_STONE -> LOOSE_STONE
      PropKind.STICK -> STICK
      PropKind.RESIN -> RESIN
      PropKind.SAND -> SAND_PILE
      PropKind.AMETHYST -> AMETHYST_CLUSTER
      // `FixtureKind`'s ordinal, on `subKind` for the building arm's reason.
      PropKind.FIXTURE -> FIXTURE_KINDS[subKind]
    }

    /**
     * The runtime kind for each entry in worldgen's `PoiKind`, indexed by its ordinal.
     *
     * **Joined by name, checked at class load.** A POI added to the catalogue with no constant here would
     * otherwise be an `IndexOutOfBounds` on whichever world first rolled it - one seed in three, discovered by a
     * player rather than by a build - and the name join means the constant cannot be silently mismatched either.
     * `PropKindRegistry.load` fails the boot on a missing `prop-kinds.yml` row for the same reason.
     */
    /**
     * The runtime kind for each entry in worldgen's `FixtureKind`, indexed by its ordinal. Joined by name and
     * checked at class load, as [POI_KINDS] is.
     */
    private val FIXTURE_KINDS: List<StaticEntityKind> = FixtureKind.entries.map { fixture ->
      val name = "FIXTURE_${fixture.name}"
      requireNotNull(entries.firstOrNull { it.name == name }) {
        "worldgen's FixtureKind.${fixture.name} has no StaticEntityKind.$name; append one and give it a prop-kinds.yml row"
      }
    }

    /** Whether this kind is one of the fixtures, whose style travels as its model variant. */
    fun isFixture(kind: StaticEntityKind) = kind in FIXTURE_KINDS

    /** The kind a POI entity of [poi] is drawn and configured as. */
    fun ofPoi(poi: PoiKind): StaticEntityKind {
      return POI_KINDS[poi.ordinal]
    }

    private val TEMPLE_FURNISHINGS = setOf(
      TEMPLE_ALTAR, TEMPLE_IDOL, TEMPLE_BRAZIER, TEMPLE_PEW, OFFERING_BOWL, TEMPLE_BANNER, SACRED_STATUE, TEMPLE_BELL,
      FALLEN_IDOL,
    )

    private val POI_KINDS: List<StaticEntityKind> = PoiKind.entries.map { poi ->
      val name = "POI_${poi.name}"
      requireNotNull(entries.firstOrNull { it.name == name }) {
        "worldgen's PoiKind.${poi.name} has no StaticEntityKind.$name; append one and give it a prop-kinds.yml row"
      }
    }

    /**
     * The runtime kind for each entry in worldgen's `BuildingFunction`, indexed by its ordinal.
     *
     * Joined by name and checked at class load, exactly as [POI_KINDS] is, and **nullable where that one is
     * not**: `FORTIFICATION` is a building the generator never turns into a prop, so a missing constant is the
     * correct answer for it rather than a gap to fail on. Every *other* function must have one, and a new
     * function added to worldgen with no constant here fails the boot rather than a player's chunk.
     */
    private val BUILDING_KINDS: List<StaticEntityKind?> = BuildingFunction.entries.map { function ->
      val name = if (function == BuildingFunction.MARKET) AUCTION_HOUSE.name else "BUILDING_${function.name}"
      val kind = entries.firstOrNull { it.name == name }
      require(kind != null || function == BuildingFunction.FORTIFICATION) {
        "worldgen's BuildingFunction.${function.name} has no StaticEntityKind.$name; append one and give it " +
            "a prop-kinds.yml row, or exclude it in BuildingProps the way FORTIFICATION is"
      }
      kind
    }
  }
}
