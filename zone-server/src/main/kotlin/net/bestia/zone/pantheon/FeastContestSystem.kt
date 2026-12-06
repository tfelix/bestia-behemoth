package net.bestia.zone.pantheon

import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.contract.ContributionLedger
import org.springframework.stereotype.Component

/**
 * Closes each town's offering contest once its feast is over: the three most generous are sent the god's laurel by
 * post and honoured by the town, and the town hears their names. Only the world's regard needs the winner present.
 */
@Component
class FeastContestSystem(
  private val ledger: ContributionLedger,
  private val clock: BestiaClock,
  private val patrons: TownPatrons,
  private val prizes: FeastPrizes,
  private val honor: HonorService,
  private val sites: SettlementSiteIndex,
  private val worldService: WorldService,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(30f)

  override val after = setOf(SacredWelcomeSystem::class)

  override val reads: ComponentClassSet = setOf(Master::class)
  override val writes: ComponentClassSet = HonorService.WRITES

  override fun update(world: World, deltaTime: Float) {
    val today = clock.now().absoluteDay.toLong()
    val over = ledger.snapshot().keys.filter {
      it.event == TempleOfferings.CONTEST_EVENT && today >= TempleOfferings.startDayOf(it) + BestiaDateTime.DAYS_PER_WEEK
    }

    for (key in over) {
      close(world, key)
      ledger.forget(key)
    }
  }

  private fun close(world: World, key: ContributionLedger.Key) {
    val settlement = TempleOfferings.settlementOf(key)
    val winners = ledger.sharesOf(key).take(WINNERS).map { it.first }
    val patron = patrons.of(settlement)
    if (winners.isEmpty() || patron == null) return

    val online = HashMap<Long, EntityId>()
    world.query(Master::class).each { entity ->
      world.get(entity, Master::class)?.let { online[it.masterId] = entity }
    }
    val town = ChronicleNames.placeOf(worldService.generated.world.chronicle, settlement)
    val theme = DomainCustoms.of(patron.domain).blessing
    for (winner in winners) {
      prizes.send(winner.masterId, theme, town?.let { "The temple of $it" } ?: TEMPLE)
      honor.changeSettlement(winner.masterId, winner.masterName, settlement, honor.localAmountOf(HonorAct.WIN_FEAST_CONTEST))
      online[winner.masterId]?.let { honor.rewardGlobal(world, HonorAct.WIN_FEAST_CONTEST, it) }
    }

    val god = patrons.godNameOf(patron) ?: return
    val centre = centreOf(settlement) ?: return
    val line = "The feast of $god is over. The richest offerings were laid by ${winners.joinToString(", ") { it.masterName }}."
    out.sendToAllPlayersInRange(centre, ChatSMSG(type = ChatType.BROADCAST, text = line))
  }

  private fun centreOf(settlement: Int): Vec3L? {
    val site = sites.siteOf(settlement) ?: return null
    val config = worldService.config
    val ground = worldService.generated.base.heightAt(site.centre.x, site.centre.y)

    return Vec3L(
      Math.round(site.centre.x / config.voxelSize),
      Math.round(site.centre.y / config.voxelSize),
      ChunkCoords.standingZ(config, ground),
    )
  }

  private companion object {
    const val WINNERS = 3
    const val TEMPLE = "The temple"
  }
}
