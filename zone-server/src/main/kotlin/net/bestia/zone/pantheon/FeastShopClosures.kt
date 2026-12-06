package net.bestia.zone.pantheon

import net.bestia.zone.economy.shop.Counter
import net.bestia.zone.economy.shop.ShopClosures
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.time.BestiaDateTime
import org.springframework.stereotype.Service

/** A town at its feast shuts its trades and stores through the feast hours; the temple and the healer stay open. */
@Service
class FeastShopClosures(
  private val calendar: FeastCalendar,
  private val sites: SettlementSiteIndex,
  private val world: WorldView,
) : ShopClosures {

  override fun isShut(counter: Counter, now: BestiaDateTime): Boolean {
    if (counter.business in STAYS_OPEN) return false
    if (!TownsfolkDomain.FEAST_HOURS.coversMinute(now.minuteOfDay, 0)) return false
    val at = world.read { get(counter.merchantId, Position::class)?.toVec3L() } ?: return false
    val site = sites.siteCovering(at.x, at.y) ?: return false

    return calendar.feastOn(site.index, now.absoluteDay.toLong()) != null
  }

  private companion object {
    val STAYS_OPEN = setOf("temple", "healer")
  }
}
