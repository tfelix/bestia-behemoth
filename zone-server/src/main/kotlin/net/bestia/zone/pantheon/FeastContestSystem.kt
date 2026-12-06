package net.bestia.zone.pantheon

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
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
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.contract.ContributionLedger
import org.springframework.stereotype.Component

/**
 * Closes each town's offering contest once its feast is over: the three most generous are blessed for a week and
 * honoured by the town, and the town hears their names. A winner who is away when it closes is named but not blessed.
 */
@Component
class FeastContestSystem(
  private val ledger: ContributionLedger,
  private val clock: BestiaClock,
  private val patrons: TownPatrons,
  private val statusEffects: StatusEffectService,
  private val honor: HonorService,
  private val sites: SettlementSiteIndex,
  private val worldService: WorldService,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(30f)

  override val after = setOf(SacredWelcomeSystem::class)

  override val reads: ComponentClassSet = setOf(Master::class)
  override val writes: ComponentClassSet = HonorService.WRITES + setOf(StatusEffects::class, IsStatusValueDirty::class)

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
    if (winners.isEmpty()) return

    val online = HashMap<Long, EntityId>()
    world.query(Master::class).each { entity ->
      world.get(entity, Master::class)?.let { online[it.masterId] = entity }
    }
    val effect = patrons.of(settlement)?.let { DomainCustoms.of(it.domain).blessing.effect }
    for (winner in winners) {
      val entity = online[winner.masterId] ?: continue
      effect?.let { statusEffects.applyEffect(world, entity, it, PatronBlessing.FEAST_LEVEL, durationSeconds = WEEK_SECONDS) }
      honor.recordWith(world, HonorAct.WIN_FEAST_CONTEST, entity, settlement)
    }

    val god = patrons.of(settlement)?.let(patrons::godNameOf) ?: return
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

    /** One Bestia week, in the real seconds a status effect runs for. */
    const val WEEK_SECONDS = BestiaDateTime.DAYS_PER_WEEK * BestiaDateTime.HOURS_PER_DAY * 3_600.0 / BestiaDateTime.SPEED_FACTOR
  }
}
