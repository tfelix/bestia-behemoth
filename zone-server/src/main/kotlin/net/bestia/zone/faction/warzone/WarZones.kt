package net.bestia.zone.faction.warzone

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ProtectedZones
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.FactionRivalry
import net.bestia.zone.honor.WarZoneMap
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The open war zones. Rival kills close together open one, and so do deeds of rival Orders at one site. Kept in
 * memory only: a zone closes half an hour after its last fight, so a restart loses little. None opens inside a
 * ward stone's field. Tick thread only.
 */
@Component
class WarZones(
  private val config: FactionConfig,
  private val worldService: WorldService,
  private val protectedZones: ProtectedZones,
  private val clock: Clock = Clock.systemUTC(),
  private val rivalry: FactionRivalry = FactionRivalry(),
) : WarZoneMap {

  /** [centre] and [radius] in voxels. */
  data class WarZone(val centre: Vec3L, val radius: Long, val closesAt: Instant)

  private class Kill(val at: Vec3L, val time: Instant)

  private val zones = mutableListOf<WarZone>()
  private val recentKills = ArrayDeque<Kill>()

  /** When each Order last did a deed at each site. */
  private val siteDeeds = HashMap<Pair<String, Faction>, Instant>()

  private var changes: Long = 0

  /** Rises whenever a zone opens or closes, so the maps are only sent again then. */
  val version: Long
    get() {
      return changes
    }

  val open: List<WarZone>
    get() {
      return zones.filter { it.closesAt.isAfter(clock.instant()) }
    }

  override fun covers(at: Vec3L): Boolean {
    return open.any { it.covers(at) }
  }

  override fun rivalKill(at: Vec3L) {
    val now = clock.instant()
    if (keepOpenAround(at, now)) {
      return
    }

    recentKills.removeIf { !it.time.plus(killWindow).isAfter(now) }
    recentKills.add(Kill(at, now))
    val killArea = voxels(config.warZone.killAreaMetres)
    val nearby = recentKills.filter { it.at.distance(at) <= killArea }
    if (nearby.size >= config.warZone.kills) {
      zones.add(WarZone(centreOf(nearby), voxels(config.warZone.radiusMetres), now.plus(linger)))
      recentKills.removeAll(nearby.toSet())
      changes++
    }
  }

  /** A deed at [site] while a rival Order did one there within the linger time opens a zone around [at]. */
  fun siteDeed(site: String, faction: Faction, at: Vec3L) {
    val now = clock.instant()
    siteDeeds.entries.removeIf { (_, time) -> !time.plus(linger).isAfter(now) }
    siteDeeds[site to faction] = now
    if (protectedZones.covers(at) || keepOpenAround(at, now)) {
      return
    }

    if (siteDeeds.keys.any { (other, theirs) -> other == site && rivalry.opposes(faction, theirs) }) {
      zones.add(WarZone(at, voxels(config.warZone.radiusMetres), now.plus(linger)))
      changes++
    }
  }

  /** An attack on a temple opens a zone around it, or keeps an open one open. */
  fun attackedAt(at: Vec3L) {
    val now = clock.instant()
    if (protectedZones.covers(at)) {
      return
    }
    if (!keepOpenAround(at, now)) {
      zones.add(WarZone(at, voxels(config.warZone.radiusMetres), now.plus(linger)))
      changes++
    }
  }

  fun closeExpired() {
    val now = clock.instant()
    if (zones.removeIf { !it.closesAt.isAfter(now) }) {
      changes++
    }
  }

  /** The metres per voxel, for whoever draws the zones on a map. */
  val voxelSize: Double
    get() {
      return worldService.config.voxelSize
    }

  private val linger: Duration
    get() {
      return Duration.ofMinutes(config.warZone.lingerMinutes)
    }

  private val killWindow: Duration
    get() {
      return Duration.ofMinutes(config.warZone.killWindowMinutes)
    }

  /** True when an open zone covers [at]; the fight there keeps it open for another linger time. */
  private fun keepOpenAround(at: Vec3L, now: Instant): Boolean {
    val zoneIndex = zones.indexOfFirst { it.closesAt.isAfter(now) && it.covers(at) }
    if (zoneIndex < 0) {
      return false
    }

    zones[zoneIndex] = zones[zoneIndex].copy(closesAt = now.plus(linger))
    return true
  }

  private fun voxels(metres: Double): Long {
    return (metres / voxelSize).toLong()
  }

  private fun centreOf(kills: List<Kill>): Vec3L {
    return Vec3L(kills.sumOf { it.at.x } / kills.size, kills.sumOf { it.at.y } / kills.size, kills.sumOf { it.at.z } / kills.size)
  }

  private fun WarZone.covers(at: Vec3L): Boolean {
    return centre.distance(at) <= radius
  }
}
