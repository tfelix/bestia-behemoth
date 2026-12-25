package net.bestia.zone.account.persistence

import jakarta.persistence.*
import net.bestia.worldgen.core.Faction
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.ContainerOwner
import net.bestia.zone.item.persistence.ItemContainer
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.DynamicUpdate
import java.awt.Color
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.account.PlayerBestiaPolicy

/**
 * `@DynamicUpdate`: a save writes only the columns that changed, so a writer that only moves the party cannot
 * write back a level or position it read before the persister saved newer ones.
 */
@Entity
@DynamicUpdate
@Table(
  name = "master",
  indexes = [
    Index(columnList = "name", unique = true),
    Index(name = "uk_master_account_slot", columnList = "account_id, slot", unique = true)
  ]
)
class Master(
  @ManyToOne
  @JoinColumn(name = "account_id", nullable = false)
  val account: Account,

  /**
   * The account slot this master occupies, counted from 0 and below
   * [Account.DEFAULT_MASTER_SLOT_COUNT] plus [Account.additionalMasterSlots]. Taken from the empty slot the
   * player clicked and never changed afterwards, so deleting a master leaves its slot free instead of
   * shuffling the ones after it. Unique per account, so two masters can never claim the same one.
   */
  @Column(name = "slot", nullable = false)
  val slot: Int,

  @Column(length = MAX_NAME_LENGTH)
  var name: String,

  @Column(name = "hairColor", columnDefinition = "CHAR(6)")
  var hairColor: Color,

  @Column(name = "skinColor", columnDefinition = "CHAR(6)")
  var skinColor: Color,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  var hair: Hairstyle,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  var face: Face,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  var body: BodyType
) : ContainerOwner {

  var level: Int = 1
    set(value) {
      require(value > 0)

      field = value
    }

  @Column(name = "skill_points", nullable = false)
  var skillPoints: Int = 0
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "status_points", nullable = false)
  var statusPoints: Int = 0
    set(value) {
      require(value >= 0)

      field = value
    }

  /**
   * The six **effort values** (EV) - the only part of a master's status values the player controls.
   * Distributed on the creation screen out of
   * [net.bestia.zone.master.status.EffortValueCostCalculator.CREATION_EFFORT_POINTS] and
   * raised afterwards by spending [statusPoints] through
   * [net.bestia.zone.master.status.InvestStatusPointService]. A master's individual values
   * (IV) are fixed at the average 50 for everyone, so unlike a caught bestia there is nothing else
   * per-master to store.
   *
   * Fed straight into [net.bestia.zone.battle.ecs.status.BaseStatusValues] by
   * [net.bestia.zone.master.MasterEntitySpawner]: the docs' `(baseValue + IV) * level / 100` term is not implemented yet
   * (see [net.bestia.zone.battle.status.ConditionValueCalculator]), and at level 1 it rounds to 0
   * anyway, so for now the effort value *is* the base status value.
   *
   * The `= 10` defaults only apply to rows written before creation started sending a distribution;
   * a master created through the creation screen always has all six set explicitly.
   */
  @Column(name = "strength", nullable = false)
  var strength: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "vitality", nullable = false)
  var vitality: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "intelligence", nullable = false)
  var intelligence: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "dexterity", nullable = false)
  var dexterity: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "willpower", nullable = false)
  var willpower: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "agility", nullable = false)
  var agility: Int = 10
    set(value) {
      require(value >= 0)

      field = value
    }

  @Column(name = "exp", nullable = false)
  var exp: Int = 0
    set(value) {
      require(value >= 0)

      field = value
    }

  /** Epoch millis up to which this master's job effort has been paid EXP, see `WorkExpLedger`. 0 is a full bank. */
  @Column(name = "work_exp_paid_until", nullable = false)
  @ColumnDefault("0")
  var workExpPaidUntil: Long = 0

  /**
   * Hit points this master last left the world with, or null to enter it at full.
   *
   * Nullable because the schema is `ddl-auto: update` against a live database: every row written
   * before this column existed reads back as null, and "as many as it had" is not an answer for
   * those. Null is also what a master that died and logged out does *not* get - that one is stored
   * as 1, next to its save point, so leaving while dead resolves the respawn rather than dodging it.
   */
  @Column(name = "current_health")
  var currentHealth: Int? = null

  /** Mana this master last left the world with, or null to enter it at full; nullable as [currentHealth] is. */
  @Column(name = "current_mana")
  var currentMana: Int? = null

  /** Global honor as a [net.bestia.zone.honor.HonorLedger]; the three columns are only ever read together. */
  @Column(name = "honor_earned", nullable = false)
  @ColumnDefault("0")
  var honorEarned: Int = 0

  @Column(name = "honor_debt", nullable = false)
  @ColumnDefault("0")
  var honorDebt: Int = 0

  @Column(name = "honor_last_loss_at")
  var honorLastLossAt: java.time.Instant? = null

  /** How often this master atoned at a Shrine of Atonement in this world. A new world starts it at 0 again. */
  @Column(name = "atonements", nullable = false)
  @ColumnDefault("0")
  var atonements: Int = 0

  /** How often this master had its skills forgotten at a temple. Raises the next price, see `RespecConfig`. */
  @Column(name = "skill_respecs", nullable = false)
  @ColumnDefault("0")
  var skillRespecs: Int = 0

  /** The professions held at the last save, strongest first, see `Profession.stored`. Breaks ties on login. */
  @Column(name = "professions", nullable = false, length = 64)
  @ColumnDefault("''")
  var professions: String = ""

  /** The Warp Portal spots the master saved, see `WarpMarks.encode`. */
  @Column(name = "warp_marks", nullable = false, length = 512)
  @ColumnDefault("''")
  var warpMarks: String = ""

  /** The skills still cooling down at the last save, see `SkillCooldowns.encode`. */
  @Column(name = "skill_cooldowns", nullable = false, length = 1024)
  @ColumnDefault("''")
  var skillCooldowns: String = ""

  /** The Order this master is sworn to, see `FactionMembership`. Kept when a world ends. */
  @Enumerated(EnumType.STRING)
  @Column(name = "faction")
  var faction: Faction? = null

  @Column(name = "faction_sworn_at")
  var factionSwornAt: java.time.Instant? = null

  @Column(name = "unsworn_until")
  var unswornUntil: java.time.Instant? = null

  @Column(name = "faction_rank_points", nullable = false)
  @ColumnDefault("0")
  var factionRankPoints: Long = 0

  @OneToMany(mappedBy = "master", cascade = [CascadeType.ALL], orphanRemoval = true)
  val learnedSkills: MutableSet<LearnedSkill> = mutableSetOf()

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0

  /**
   * The ECS [net.bestia.zone.util.EntityId] this master occupies whenever it is in the world. Unlike
   * [id] it is not a database key but a snowflake taken from the zone's shared
   * [net.bestia.zone.ecs.core.EntityIdGenerator] at creation time, and it stays the same across every
   * spawn - the same way a mob keeps its id across a restart.
   *
   * Assigned by [net.bestia.zone.master.MasterFactory] and replayed into the world by [net.bestia.zone.master.MasterEntitySpawner]. Having it exist
   * before the entity does is what lets per-entity state (persisted status effects) be written for a
   * master that has never been selected.
   */
  @Column(name = "entity_id", nullable = false, unique = true)
  var entityId: Long = 0

  @ManyToOne
  @JoinColumn(name = "party_id", nullable = true)
  var party: Party? = null

  @Embedded
  @AttributeOverrides(
    AttributeOverride(name = "x", column = Column(name = "current_position_x")),
    AttributeOverride(name = "y", column = Column(name = "current_position_y")),
    AttributeOverride(name = "z", column = Column(name = "current_position_z"))
  )
  var currentPosition: Vec3L = Vec3L.ZERO

  @Embedded
  @AttributeOverrides(
    AttributeOverride(name = "x", column = Column(name = "spawn_position_x")),
    AttributeOverride(name = "y", column = Column(name = "spawn_position_y")),
    AttributeOverride(name = "z", column = Column(name = "spawn_position_z"))
  )
  var spawnPosition: Vec3L = Vec3L.ZERO

  /** Name of the settlement this master chose to spawn near at creation, or blank if none was chosen. */
  @Column(nullable = false, length = 64)
  var homeSettlementName: String = ""

  /**
   * Settlement index of the post office every parcel to this master goes to. Null until the master picks one,
   * and then it is the office of [homeSettlementName].
   */
  @Column(name = "home_post_office")
  var homePostOffice: Int? = null

  /** When the write-behind last saved the live state into this row, in epoch milliseconds; 0 until it first has. */
  @Column(name = "persisted_at", nullable = false)
  // A database default, so a server built from older code can still insert rows into a schema that has it.
  @ColumnDefault("0")
  var persistedAtEpochMs: Long = 0

  /** The `EntityEpoch` of the save that wrote this row last, see `net.bestia.zone.persistence.EntityEpoch`. */
  @Column(name = "handover_epoch", nullable = false)
  @ColumnDefault("0")
  var handoverEpoch: Long = 0

  /** When this master last left the world, in epoch milliseconds; null until it first has. */
  @Column(name = "logged_out_at")
  var loggedOutAtEpochMs: Long? = null

  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true)
  @JoinColumn(name = "container_id", nullable = false)
  override val container: ItemContainer = ItemContainer(ItemContainer.Type.MASTER)

  val bestias = MasterBestias()

  init {
    require(name.length <= MAX_NAME_LENGTH) { "Master name must be at most $MAX_NAME_LENGTH characters." }
  }

  fun addPlayerBestia(bestia: Bestia, policy: PlayerBestiaPolicy, now: java.time.Instant): PlayerBestia {
    return bestias.addBestia(this, bestia, policy, now)
  }

  override fun toString(): String {
    return "Master(id=$id, name=$name, pos=$currentPosition)"
  }

  companion object {
    /** The length of the `master.name` column. The create screen's name field and its counter show the same number. */
    const val MAX_NAME_LENGTH = 24
  }
}
