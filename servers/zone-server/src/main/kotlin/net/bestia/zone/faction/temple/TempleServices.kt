package net.bestia.zone.faction.temple

import net.bestia.zone.casting.OrderTemples
import net.bestia.zone.casting.TempleRite
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.doomsday.DoomsdayDirector
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.covenant.CovenantProgress
import net.bestia.zone.faction.covenant.FactionStandingSMSG
import net.bestia.zone.faction.deed.DeedSite
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaConcentrationService
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.stream.ChunkStreamInbox
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.Rifts
import org.springframework.stereotype.Component
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Temple Road, the temple rites and the readings of the Orders' rank skills (factions.md#order-rank). Tick thread. */
@Component
class TempleServices(
  private val temples: TempleRegistry,
  private val sites: TempleSites,
  private val mana: ManaConcentrationService,
  private val deeds: FactionDeeds,
  private val chunkStream: ChunkStreamInbox,
  private val rifts: Rifts,
  private val progress: CovenantProgress,
  private val doomsday: DoomsdayDirector,
  private val worldService: WorldService,
  private val jobs: AsyncJobExecutor,
  private val out: OutMessageProcessor,
  private val config: FactionConfig,
) : OrderTemples {

  override fun walkTempleRoad(world: World, caster: EntityId): Boolean {
    val faction = world.get(caster, FactionMembership::class)?.faction ?: return false
    val accountId = world.get(caster, Account::class)?.accountId ?: return false
    val at = world.get(caster, Position::class)?.toVec3L() ?: return false
    val nearest = temples.nearestStanding(faction, at) ?: return false

    // Beside the temple, not inside its walls.
    chunkStream.offerTeleport(ChunkStreamInbox.Teleport(accountId, nearest.at.x + ROAD_END_OFFSET, nearest.at.y))
    return true
  }

  override fun holdRite(world: World, caster: EntityId, rite: TempleRite): Boolean {
    val temple = sites.ownTempleAt(world, caster) ?: return false
    val motes = when (rite) {
      TempleRite.FLUX -> config.temples.riteMotes
      TempleRite.QUIET -> -config.temples.riteMotes
      TempleRite.COUNTERWEIGHT -> towardBand(mana.densityAt(temple.at))
    }

    mana.release(temple.at, motes, config.temples.riteRadiusMetres)
    deeds.record(world, caster, FactionDeed.TEMPLE_RITE, temple.provinceIndex, DeedSite("temple:${temple.siteStructureId}", temple.at))
    return true
  }

  /** The province's mana as the temple stands in it: exact, like the Circle's Measure. */
  override fun readTheFlux(world: World, caster: EntityId) {
    val temple = sites.ownTempleAt(world, caster) ?: return
    val accountId = world.get(caster, Account::class)?.accountId ?: return
    val density = mana.densityAt(temple.at)
    val voxel = worldService.config.voxelSize

    val mark = SenseMark(
      SenseKind.MANA_MEASURE, temple.at.x * voxel, temple.at.y * voxel, label = ManaTier.of(density).name,
      refId = (density * PERCENT).roundToLong(),
    )
    out.sendToPlayer(accountId, SenseMarksSMSG(listOf(mark), READING_SECONDS))
  }

  override fun keepVigil(world: World, caster: EntityId) {
    val temple = sites.ownTempleAt(world, caster) ?: return
    val accountId = world.get(caster, Account::class)?.accountId ?: return

    val inProvince = rifts.active().filter { it.provinceIndex == temple.provinceIndex }
    val open = inProvince
      .filter { it.phase == StoredRift.Phase.OPEN }
      .map { SenseMark(SenseKind.OPEN_RIFT, it.x, it.y, refId = it.kindles.toLong()) }
    // Rift seeds too: Eternity means to seal them before they open.
    val seeds = inProvince
      .filter { it.phase == StoredRift.Phase.KNOT }
      .map { SenseMark(SenseKind.RIFT_KNOT, it.x, it.y) }
    val marks = open + seeds
    out.sendToPlayer(accountId, SenseMarksSMSG(marks, READING_SECONDS))
  }

  /** Read off the tick: the bars come from the tables, T from the doomsday. */
  override fun readWorldGauge(world: World, caster: EntityId) {
    val accountId = world.get(caster, Account::class)?.accountId ?: return
    val membership = world.get(caster, FactionMembership::class) ?: return
    val masterId = world.get(caster, Master::class)?.masterId ?: return

    jobs.submit(masterId) {
      val tPercent = doomsday.status().tPercent.roundToInt().coerceAtLeast(1)
      out.sendToPlayer(accountId, FactionStandingSMSG.of(membership, config, progress.current(), tPercent))
    }
  }

  /** Inside the band, Counterweight has nothing to even out. */
  private fun towardBand(density: Double): Double {
    return when {
      density < config.temples.manaBandLow -> config.temples.riteMotes
      density > config.temples.manaBandHigh -> -config.temples.riteMotes
      else -> 0.0
    }
  }

  private companion object {
    const val ROAD_END_OFFSET = 6L
    const val PERCENT = 100.0
    const val READING_SECONDS = 120
  }
}
