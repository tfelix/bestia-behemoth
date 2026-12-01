package net.bestia.zone.faction.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import net.bestia.worldgen.core.Faction
import org.hibernate.annotations.ColumnDefault
import java.time.Instant

/** An Order's temple, from its Cornerstone on. Its site is a player structure; this keeps it the Order's. */
@Entity
@Table(name = "faction_temple")
class TempleRecord(
  /** The structure row of the site, which also names the temple. */
  @Id
  @Column(name = "site_structure_id")
  val siteStructureId: Long,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val faction: Faction,

  @Column(name = "province_index", nullable = false)
  val provinceIndex: Int,

  @Column(nullable = false)
  val x: Long,

  @Column(nullable = false)
  val y: Long,

  @Column(nullable = false)
  val z: Long,

  @Column(name = "placed_by_master_id", nullable = false)
  val placedByMasterId: Long,

  @Column(name = "placed_at", nullable = false)
  val placedAt: Instant,

  @Column(name = "site_worked_at", nullable = false)
  val siteWorkedAt: Instant,

  @Column(name = "phases_delivered", nullable = false)
  @ColumnDefault("0")
  val phasesDelivered: Int,

  @Column(name = "quest_id")
  val questId: Long?,

  @Column(nullable = false)
  @ColumnDefault("false")
  val standing: Boolean,

  @Column(nullable = false)
  @ColumnDefault("0")
  val hp: Int,

  @Column(name = "defense_level", nullable = false)
  @ColumnDefault("0")
  val defenseLevel: Int,

  @Column(name = "defense_steps", nullable = false)
  @ColumnDefault("0")
  val defenseSteps: Int,

  @Column(nullable = false)
  @ColumnDefault("false")
  val citadel: Boolean,

  @Column(nullable = false)
  @ColumnDefault("0")
  val guards: Int,
)
