package net.bestia.zone.doomsday.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import net.bestia.worldgen.core.Faction
import net.bestia.zone.doomsday.DoomEnding
import net.bestia.zone.doomsday.DoomKind
import org.hibernate.annotations.ColumnDefault
import java.time.Instant

/**
 * How an ended world lived and ended. Never wiped with the world, so the worlds that came before stay known: the
 * web client shows the last one while the next is born, and a later world can remember them.
 */
@Entity
@Table(name = "world_legacy")
class WorldLegacy(
  @Column(name = "world_name", nullable = false)
  val worldName: String,

  @Column(nullable = false)
  val seed: Long,

  @Enumerated(EnumType.STRING)
  @Column(length = 32)
  val threat: DoomKind?,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val ending: DoomEnding,

  @Column(name = "days_lived", nullable = false)
  val daysLived: Int,

  @Column(name = "t_percent", nullable = false)
  val tPercent: Int,

  @Column(name = "towns_lost", nullable = false)
  val townsLost: Int,

  @Column(name = "born_at", nullable = false)
  val bornAt: Instant,

  @Column(name = "ended_at", nullable = false)
  val endedAt: Instant,

  /** The id the world had, under which the game log still knows what happened in it. */
  @Column(name = "world_id", nullable = false)
  @ColumnDefault("0")
  val worldId: Long = 0,
) {

  /** The Order that won the world. */
  @Enumerated(EnumType.STRING)
  @Column(name = "winning_faction", length = 16)
  var winningFaction: Faction? = null

  /** Each Order's Advantage Points from this world. They become its buff in the next one. */
  @Column(name = "chaos_advantage", nullable = false)
  @ColumnDefault("0")
  var chaosAdvantage: Int = 0

  @Column(name = "eternity_advantage", nullable = false)
  @ColumnDefault("0")
  var eternityAdvantage: Int = 0

  @Column(name = "circle_advantage", nullable = false)
  @ColumnDefault("0")
  var circleAdvantage: Int = 0

  fun advantageOf(faction: Faction): Int {
    return when (faction) {
      Faction.CHAOS -> chaosAdvantage
      Faction.ETERNITY -> eternityAdvantage
      Faction.CIRCLE -> circleAdvantage
    }
  }

  fun setAdvantage(faction: Faction, points: Int) {
    when (faction) {
      Faction.CHAOS -> chaosAdvantage = points
      Faction.ETERNITY -> eternityAdvantage = points
      Faction.CIRCLE -> circleAdvantage = points
    }
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0
}
