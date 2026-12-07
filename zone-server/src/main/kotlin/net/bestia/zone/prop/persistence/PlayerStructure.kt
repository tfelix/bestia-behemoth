package net.bestia.zone.prop.persistence

import java.time.Instant
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.container.ContainerOwner
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.prop.PlayerStructureIds

/**
 * One thing a player put up: a workbench, a furnace, a forge.
 *
 * Also the record of one still being built: see [totalBuildSeconds].
 *
 * A row rather than in-memory config, which is the opposite of everything else in this package -
 * `prop-kinds.yml` is configuration and `WorldObjectDivergence` records a *deviation* from what the
 * generator would produce. This is neither: nothing generated it, so there is nothing for it to deviate
 * from, and it has to survive a restart because a player spent materials on it.
 *
 * Indexed on the chunk column because that is the only way it is ever read - [net.bestia.zone.prop.PlayerStructureRegistry]
 * loads the table once at boot and answers per column from memory, so the index earns its keep at boot
 * and after a placement rather than on every query.
 */
@Entity
@Table(
  name = "player_structure",
  indexes = [Index(columnList = "chunk_x,chunk_y")]
)
class PlayerStructure(
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  val kind: StaticEntityKind,

  /** Who built it. Unowned structures do not exist. */
  @Column(name = "owner_master_id", nullable = false)
  val ownerMasterId: Long,

  /**
   * The account of [ownerMasterId], which is what harm is weighed by. Null only until
   * [net.bestia.zone.boot.PlayerStructureBootRunner] fills it for a row written before the column existed, or
   * for good when that master is gone.
   */
  @Column(name = "owner_account_id")
  var ownerAccountId: Long?,

  @Column(name = "pos_x", nullable = false)
  val x: Long,

  @Column(name = "pos_y", nullable = false)
  val y: Long,

  /** Settled when a construction site finishes - see [PlayerStructureRegistry.finish]. */
  @Column(name = "pos_z", nullable = false)
  var z: Long,

  /** Radians, so a forge can face the way its builder was facing rather than always north. */
  @Column(nullable = false)
  val yaw: Float,

  /**
   * Denormalised chunk column, written once at placement.
   *
   * Derived from [x]/[y] and the world's chunk size, which is exactly why it is stored: the chunk size is a
   * property of the *world*, and computing the column at query time would make every read of this table
   * depend on `WorldService` being loaded. It also lets the index above exist at all.
   */
  @Column(name = "chunk_x", nullable = false)
  val chunkX: Int,

  @Column(name = "chunk_y", nullable = false)
  val chunkY: Int,

  /**
   * How long this structure takes to build in total, or **0 once it is standing**.
   *
   * Counting down rather than up, and zero meaning *finished*, because `ddl-auto: update` adds a column to
   * a live table with its type's default: every structure that existed before construction did must read as
   * complete, and an ascending "seconds worked" would read every one of them as untouched.
   */
  @Column(name = "total_build_seconds", nullable = false)
  var totalBuildSeconds: Float = 0f,

  /** Work still owed. Only meaningful while [totalBuildSeconds] is non-zero. */
  @Column(name = "remaining_build_seconds", nullable = false)
  var remainingBuildSeconds: Float = 0f,

  /** When a campfire runs out of wood, or null for a structure that burns nothing. See [net.bestia.zone.prop.Campfire]. */
  @Column(name = "burns_out_at")
  var burnsOutAt: Instant? = null,

  /** A station's work queue, see [net.bestia.zone.prop.station.StationContents]. */
  @Column(name = "station_queue", length = 1000)
  var stationQueue: String? = null,

  /** The ingredients paid into a station and not used yet, see [net.bestia.zone.prop.station.StationContents]. */
  @Column(name = "station_held", length = 2000)
  var stationHeld: String? = null,

  /** The player bestia that works a station's queue, or null when its owner does. */
  @Column(name = "worker_bestia_id")
  var workerBestiaId: Long? = null,

  /** Whether any free crafter of the owner may take the station; [workerBestiaId] is then the one that did. */
  @Column(name = "takes_any_crafter", nullable = false)
  var takesAnyCrafter: Boolean = false,

  /** A theodolite's survey in hand: the radius it charts, or null when it surveys nothing. */
  @Column(name = "survey_radius_metres")
  var surveyRadiusMetres: Int? = null,

  /** Seconds of work the survey still needs; 0 means its chart waits to be collected. */
  @Column(name = "survey_remaining_seconds")
  var surveyRemainingSeconds: Float? = null,

  /** Health it lacks, kept so damage and decay outlast the column being unloaded. */
  @Column(name = "missing_hp", nullable = false)
  var missingHp: Int = 0,

  /** Health the materials paid in for repairs can still restore. */
  @Column(name = "repair_stock_hp", nullable = false)
  var repairStockHp: Int = 0,

  /** Levels a post office was raised by; 0 for every other kind. */
  @Column(name = "upgrades", nullable = false)
  var upgrades: Int = 0,

  /** What was paid toward the next upgrade, encoded like [stationHeld]. */
  @Column(name = "upgrade_held", length = 1000)
  var upgradeHeld: String? = null,

  /** Seconds already worked on the next upgrade. */
  @Column(name = "upgrade_work_seconds", nullable = false)
  var upgradeWorkSeconds: Float = 0f,

  /** What a chest holds; null for every other kind. */
  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true)
  @JoinColumn(name = "storage_container_id")
  val storage: ItemContainer? = null
) : ContainerOwner {

  override val container: ItemContainer
    get() {
      return checkNotNull(storage) { "Player structure $id ($kind) stores nothing" }
    }

  /** Minted by the zone, not the database: see [PlayerStructureIds]. */
  @Id
  val id: Long = PlayerStructureIds.next()
}
