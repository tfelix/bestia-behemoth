package net.bestia.zone.bestia.persistence

import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.util.requireValidIdentifier
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.item.essence.EssenceDefinition
import net.bestia.zone.movement.ecs.Speed

@Entity
@Table(
  name = "bestia",
  indexes = [
    Index(columnList = "identifier", unique = true)
  ]
)
class Bestia(
  @Id
  var id: Long = 0,

  val identifier: String,

  /**
   * The levels a wild individual of this species is rolled between, both inclusive. Equal for a species that is
   * always one level - a boss, a townsperson, an event creature.
   */
  var levelMin: Int,
  var levelMax: Int,
  var experienceReward: Int,
  var health: Int,
  var mana: Int,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  var kind: BestiaKind = BestiaKind.BEAST,

  /** The element and its level every hit on this species is weighed against, see `ElementModifier`. */
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  var element: Element = Element.NORMAL,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  var size: Size = Size.MEDIUM,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  var defaultAttack: DefaultAttack = DefaultAttack.MELEE,

  /** How fast its default attack is before AGI and DEX, see `AttackSpeed.baseMotionMs`. */
  @Column(nullable = false)
  var aspd: Int = AttackSpeed.DEFAULT_SPECIES_ASPD,

  /** How fast it walks without buffs, wild or owned, in tiles a second. */
  @Column(nullable = false)
  var moveSpeed: Float = Speed.MASTER_SPEED,

  /** See `Nature.attackPower`. */
  @Column(nullable = false)
  var attackPower: Float = 1f,

  /** Body weight in kilograms, see `Nature.weight`. 0 when the mob YML names none; see [bodyWeightKg]. */
  @Column(nullable = false)
  @ColumnDefault("0")
  var weight: Int = 0,

  /** `StatusEffectId` names this species is immune to, comma-separated. See `Nature.statusImmunities`. */
  @Column(name = "status_immunities", nullable = false)
  @ColumnDefault("''")
  var statusImmunities: String = "",

  /**
   * The species' primary attributes - the mob counterpart of a master's six, seeded into
   * [net.bestia.zone.battle.status.CombatValues.base] by `BestiaEntitySpawner` and from there into every
   * derived combat value (`DerivedStatusValues`, `DefenseValues`), shared by every creature of the species.
   *
   * [health] and [mana] stay authored beside them rather than being derived from `vitality`/`intelligence`:
   * a mob carries no `FormulaDrivenVitals` marker, which is what keeps `StatusValueRecalcSystem` from
   * recomputing its pools. So these six decide how hard a creature hits and how much of a hit it shrugs
   * off, and nothing else.
   *
   * The default of 10 is the flat placeholder every mob shared before this table existed, kept so that a
   * species which says nothing keeps behaving exactly as it did.
   */
  var strength: Int = 10,
  var intelligence: Int = 10,
  var vitality: Int = 10,
  var dexterity: Int = 10,
  var willpower: Int = 10,
  var agility: Int = 10,

  /**
   * Identifier of the AI archetype (`resources/ai/<name>.yml`) that drives this mob, or null for a
   * mob without AI.
   */
  var aiProfile: String? = null,

  /**
   * Identifier of the movement profile (`resources/movement/<name>.yml`) this species plans routes with, or
   * null for the default ground walker.
   *
   * Separate from [aiProfile] because the two answer different questions and species mix them freely: what a
   * creature *wants* is its AI archetype, and how it gets there - whether it swims, whether it avoids roads,
   * whether it fits over a footbridge - is this. A wolf and a bandit can share every goal and disagree about
   * rivers.
   */
  var movementProfile: String? = null,

  /**
   * Which [net.bestia.zone.item.equip.EquipmentSlot]s this species has at all, as a bitmask over
   * `EquipmentSlot.bit`. Authored per mob under `resources/mob/` and mirrored into the client's
   * static bestia DB by the `syncBestiaDb` Gradle task - it is static content, so the client reads
   * it from its own DB instead of receiving it online.
   */
  @Column(name = "equip_slot_mask", nullable = false)
  var equipSlotMask: Int = 0,

  /**
   * Which [net.bestia.zone.battle.gear.ArmorType]s this species can wear, as a bitmask over `ArmorType.bit`.
   * Authored and mirrored into the client like [equipSlotMask].
   */
  @Column(name = "armor_type_mask", nullable = false)
  var armorTypeMask: Int = 0,

  /**
   * Biomes a wild spawner may place this species in, as a comma-separated list of
   * `net.bestia.worldgen.bio.Biome` **names**, or empty for "any biome the den's own rules allow".
   *
   * Names rather than ordinals because ordinals are the on-disk form of the `BIOME` raster and this is
   * authored content - a reordered enum must not silently re-home every mob in the game.
   *
   * **The one constraint the wild spawner never relaxes.** When no species fits a den's level band, the
   * selection falls back to one that does not - but never to one whose habitat excludes the den's biome,
   * because a blob in a volcanic field is not a compromise, it is nonsense. See `WildSpawnerService`.
   */
  @Column(name = "habitat", nullable = false)
  var habitat: String = "",

  /**
   * The jobs an owned bestia of this species may take under orders, as comma-separated `BestiaJob` names, or empty
   * when the mob YML names none. See `SpeciesJobs`, which reads it.
   */
  @Column(name = "jobs", nullable = false)
  @ColumnDefault("''")
  var jobs: String = "",

  /** True when this species may only be placed by a den standing on corrupted ground. */
  @Column(name = "corrupted_only", nullable = false)
  var corruptedOnly: Boolean = false,

  /**
   * True when this species is a boss: placed only by a den whose `BOSS` channel is set, and one at a time.
   *
   * Separate from a level of 100, because a level-100 species that is *not* a boss is a legitimate thing to
   * author - a pack of them - and a den has to be able to tell the two apart before it decides how many to
   * keep alive.
   */
  @Column(name = "boss", nullable = false)
  var boss: Boolean = false,

  /**
   * Relative chance of being picked when several species fit a den, higher being likelier.
   *
   * A weight rather than a probability so a designer can add a species without restating every other one -
   * the same reason a loot table carries chances rather than shares.
   */
  @Column(name = "spawn_weight", nullable = false)
  var spawnWeight: Int = 100,

  /**
   * True when nothing may place this species automatically: no wild den, ever. Scripts only.
   *
   * Distinct from the three ways a species can *happen* to be unplaceable today, and that is why it is its
   * own column rather than a trick with the others. An empty [habitat] means "any biome", not "nowhere". A
   * [spawnWeight] of zero is coerced back to one by the draw, because a weight is relative and a zero would
   * otherwise make the arithmetic ambiguous. And a level outside every den's band no longer excludes
   * anything at all, now that the level constraint is the one the fallback relaxes.
   *
   * A property of the species rather than an entry in a config list because "this is a raid boss, it does
   * not live in the wilderness" is a content fact, not an operational decision. `wild-spawn.excluded-species`
   * is the operational one, and exists beside this rather than instead of it.
   */
  @Column(name = "event_only", nullable = false)
  var eventOnly: Boolean = false,

  /**
   * One of the five world bosses. No den picks it: the world's history decides whether it lives and where, and
   * only its lair or its seal spawns it.
   */
  @Column(name = "world_boss", nullable = false)
  @ColumnDefault("false")
  var worldBoss: Boolean = false,

  /** Rises only on old battlefields at night: no ordinary den picks it, see `BattlefieldHaunts`. */
  @Column(name = "battlefield", nullable = false)
  @ColumnDefault("false")
  var battlefield: Boolean = false,

  /**
   * True when nothing may take this species' health: it is spawned with the `INVULNERABLE` status effect.
   *
   * A property of the species rather than a marker each caller remembers to add, because the *client* needs
   * the same answer. Whether a click means "swing at this" or "talk to this" is decided before anything is
   * sent, and the only static per-species data the client has is the bestia DB `syncBestiaDb` writes.
   */
  @Column(name = "non_combatant", nullable = false)
  var nonCombatant: Boolean = false,

  /** Whether its death soaks the ground with blood, see `MobYmlDto.leavesBlood`. */
  @Column(name = "leaves_blood", nullable = false)
  @ColumnDefault("true")
  var leavesBlood: Boolean = true,

  /** False for townsfolk and test creatures: the Bestia Compendium neither lists nor records them. */
  @Column(name = "in_compendium", nullable = false)
  @ColumnDefault("true")
  var inCompendium: Boolean = true,

  /**
   * Mean annual air temperature in degrees Celsius this species prefers, or null for no preference. Both
   * bounds are set or neither - the importer refuses a one-sided window.
   *
   * A **preference, not a requirement**: a den outside the window can still draw this species, at a reduced
   * weight, and `wild-spawn.min-temperature-weight` is how sharply. Soft on purpose. [habitat] already
   * carries the categorical answer - nothing tropical lives on an ice sheet because no den is there - so
   * this is the finer axis *inside* a biome, where `GRASSLAND` spans cold steppe and warm savanna. Making it
   * hard would mean a mis-authored twenty-degree window silently produced an unspawnable species, which is
   * exactly the failure the habitat validation exists to prevent.
   */
  @Column(name = "temperature_min_celsius")
  var temperatureMinCelsius: Double? = null,

  @Column(name = "temperature_max_celsius")
  var temperatureMaxCelsius: Double? = null,

  /**
   * Live air temperature in degrees Celsius this species bears without losing stamina, or null for a master's
   * window. Wider than the spawn window, because that one is a yearly mean and this one meets cold nights.
   */
  @Column(name = "comfort_min_celsius")
  var comfortMinCelsius: Double? = null,

  @Column(name = "comfort_max_celsius")
  var comfortMaxCelsius: Double? = null,

  /** Weather kinds, comma-separated like [habitat], that this species likes and dislikes. Empty for none. */
  @Column(name = "weather_likes", nullable = false)
  var weatherLikes: String = "",

  @Column(name = "weather_dislikes", nullable = false)
  var weatherDislikes: String = "",

  /** What Runic Etching binds out of this species. Null for a species no essence comes from, such as a boss today. */
  @Embedded
  var essence: EssenceDefinition? = null
) {

  init {
    requireValidIdentifier(identifier)
    require(levelMin >= 1 && levelMin <= levelMax) { "$identifier: level range $levelMin..$levelMax is not 1 <= min <= max" }
  }

  /**
   * The level [health], [mana], the attributes and [experienceReward] are authored for: the middle of the range.
   * What a den's level band is matched against, and what an individual's own level is scaled relative to.
   */
  val referenceLevel: Int
    get() {
      return (levelMin + levelMax) / 2
    }

  /**
   * The body weight a player is shown: [weight], or for a species whose mob YML names none the documented default
   * from its [size] (15 kg SMALL, 60 kg MEDIUM, 250 kg BIG), doubled for a [boss]. `BestiaDbSyncTask` exports the
   * same default to the game client.
   */
  val bodyWeightKg: Int
    get() {
      if (weight > 0) return weight
      val bySize = when (size) {
        Size.SMALL -> 15
        Size.MEDIUM -> 60
        Size.BIG -> 250
      }
      return if (boss) bySize * 2 else bySize
    }

  @OneToMany(mappedBy = "bestia", cascade = [CascadeType.ALL], orphanRemoval = true)
  val lootTable: MutableSet<LootItem> = mutableSetOf()

  @OneToMany(mappedBy = "bestia", cascade = [CascadeType.ALL], orphanRemoval = true)
  val skills: MutableSet<BestiaSkill> = mutableSetOf()
}
