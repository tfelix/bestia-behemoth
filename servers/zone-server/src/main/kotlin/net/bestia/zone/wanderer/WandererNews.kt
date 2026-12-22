package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.springframework.stereotype.Component

/** What the townsfolk tell each other about the companies. From any thread: the rumours are kept on the tick. */
@Component
class WandererNews(
  private val rumours: RumourService,
  private val towns: WandererTowns,
  private val clock: BestiaClock,
  private val world: WorldView,
) {

  /** Who comes where and when, told in [town] and around it until the hour has come. */
  fun coming(company: WanderingCompany, town: WandererTowns.Town, atSecond: Long) {
    val at = clock.atAbsoluteSecond(atSecond)
    val slots = mapOf(
      WHO to Knowledge.Slot.Token(company.nameKey),
      TOWN to Knowledge.Slot.Name(towns.nameOf(town.index)),
      WEEKDAY to Knowledge.Slot.Token("WEEKDAY_${at.dayOfWeek}"),
      HOUR to Knowledge.Slot.Number(at.hour.toLong()),
    )
    val untilDay = atSecond.toDouble() / SECONDS_PER_DAY

    world.post {
      rumours.tell(rumours.settlementsNear(town.at.x, town.at.y, HEARD_OF_COMING), RumourKind.WANDERER_COMING, slots, untilDay)
    }
  }

  /** The company does not come to [town] after all. */
  fun notComing(company: WanderingCompany, town: Int) {
    val name = Knowledge.Slot.Name(towns.nameOf(town))
    world.post {
      rumours.retract(RumourKind.WANDERER_COMING) {
        it[WHO] == Knowledge.Slot.Token(company.nameKey) && it[TOWN] == name
      }
    }
  }

  /** Somebody odd is about, without a name or a date. */
  fun gossip(town: WandererTowns.Town) {
    world.post {
      rumours.tell(rumours.settlementsNear(town.at.x, town.at.y, HEARD_OF_COMING), RumourKind.WANDERER_GOSSIP)
    }
  }

  fun wasHere(company: WanderingCompany, settlement: Int) {
    val slots = mapOf(WHO to Knowledge.Slot.Token(company.nameKey))
    world.post { rumours.tell(listOf(settlement), RumourKind.WANDERER_WAS_HERE, slots) }
  }

  /** Told around the place it happened, and in every town that remembers the company. */
  fun brokeUp(company: WanderingCompany, lost: WandererCharacter, at: GroundRoute.Point, visited: List<Int>) {
    // A lone traveller has no company to break up.
    val kind = if (company.members.size > 1) RumourKind.WANDERER_BROKE_UP else RumourKind.WANDERER_DIED
    val slots = mapOf(
      WHO to Knowledge.Slot.Token(company.nameKey),
      NAME to Knowledge.Slot.Name(lost.name),
    )

    world.post {
      rumours.retract(RumourKind.WANDERER_COMING) { it[WHO] == slots[WHO] }
      rumours.tell((rumours.settlementsNear(at.x, at.y, 1.0) + visited).distinct(), kind, slots)
    }
  }

  private companion object {
    const val WHO = "who"
    const val NAME = "name"
    const val TOWN = "town"
    const val WEEKDAY = "weekday"
    const val HOUR = "hour"

    /** As a share of the farthest any news travels: about nine kilometres. */
    const val HEARD_OF_COMING = 0.5
    const val SECONDS_PER_DAY = BestiaDateTime.HOURS_PER_DAY * 3_600L
  }
}
