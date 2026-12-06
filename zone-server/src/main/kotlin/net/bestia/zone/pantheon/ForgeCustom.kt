package net.bestia.zone.pantheon

import net.bestia.zone.crafting.StationCustoms
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.TownCovering
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/** No forge fire burns in a town on its god's day: working a station there then breaks the custom. */
@Component
class ForgeCustom(
  private val towns: TownCovering,
  private val calendar: FeastCalendar,
  private val honor: HonorService,
  private val clock: BestiaClock,
) : StationCustoms {

  override fun stationWorked(world: World, masterEntityId: EntityId, at: Vec3L) {
    val settlement = towns.settlementAt(at) ?: return
    if (!calendar.isGodsDay(settlement, clock.now().absoluteDay.toLong())) return

    honor.record(world, HonorAct.BREAK_CUSTOM, masterEntityId, at)
  }
}
