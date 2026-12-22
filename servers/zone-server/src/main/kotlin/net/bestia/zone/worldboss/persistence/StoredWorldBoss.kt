package net.bestia.zone.worldboss.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import net.bestia.zone.worldboss.agenda.BossActivity
import java.time.Instant

/**
 * A world boss that is awake: where it is, what it does and how badly it is hurt. Read and written as
 * `WorldBossState`, which says what the fields mean together.
 *
 * Keyed by the feature id of its lair, which only names the same lair under the same pipeline version, so the row
 * carries that version and the world id. A boss freed from a seal has a negative id, see `FreedWorldBosses.boardIdOf`.
 */
@Entity
@Table(name = "world_boss")
class StoredWorldBoss(
  @Id
  @Column(name = "boss_id", nullable = false)
  var bossId: Long = 0,

  @Column(name = "world_id", nullable = false)
  var worldId: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,

  @Column(name = "bestia_id", nullable = false)
  var bestiaId: Long = 0,

  @Column(name = "lair_x", nullable = false)
  var lairX: Long = 0,

  @Column(name = "lair_y", nullable = false)
  var lairY: Long = 0,

  /** Set only for a lair in a cave; any other lies on the surface. */
  @Column(name = "lair_z")
  var lairZ: Long? = null,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  var activity: BossActivity = BossActivity.REST,

  /** The way to where it does its [activity], as `GroundRoute.encode` writes it. */
  @Column(columnDefinition = "MEDIUMTEXT", nullable = false)
  var route: String = "",

  /** Bestia second it set out on [route]. */
  @Column(name = "since_second", nullable = false)
  var sinceSecond: Long = 0,

  /** Bestia second it reaches the end of [route]. */
  @Column(name = "arrives_second", nullable = false)
  var arrivesSecond: Long = 0,

  /** Bestia second it moves on to something else. */
  @Column(name = "until_second", nullable = false)
  var untilSecond: Long = 0,

  /** Share of its full health, 0 to 1, at [healthAtSecond]. */
  @Column(nullable = false)
  var health: Double = 1.0,

  @Column(name = "health_at_second", nullable = false)
  var healthAtSecond: Long = 0,

  /** Bestia second a fight stopped its agenda, null while it goes on. */
  @Column(name = "held_since_second")
  var heldSinceSecond: Long? = null,

  /** Bestia second the agenda goes on unless the fight does. */
  @Column(name = "held_until_second", nullable = false)
  var heldUntilSecond: Long = 0,

  @Column(name = "raid_settlement")
  var raidSettlement: Int? = null,

  /** Prop ids with commas between them, the last being the building it wrecks or walks to now. */
  @Column(name = "raid_buildings")
  var raidBuildings: String? = null,

  @Column(name = "next_raid_second", nullable = false)
  var nextRaidSecond: Long = 0,

  /** The account that dealt the most damage, or that caught it. Null while it lives. */
  @Column(name = "defeated_by")
  var defeatedBy: Long? = null,

  @Column(name = "defeated_at")
  var defeatedAt: Instant? = null,
) {

  /** The planner and the node its body stands on both change it. The later one must not win silently. */
  @Version
  @Column(nullable = false)
  var version: Long? = null
}
