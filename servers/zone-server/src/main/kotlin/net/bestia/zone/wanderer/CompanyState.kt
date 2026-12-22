package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.wanderer.persistence.StoredCompany
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase

/** A company as it was last read from the database. Immutable, so any thread may look at it. */
class CompanyState(
  val company: WanderingCompany,
  val phase: Phase,
  val stopIndex: Int,
  val settlement: Int?,
  val sinceSecond: Long,
  val untilSecond: Long,
  val pausedAtSecond: Long?,
  val dateId: Long?,
  val visited: List<Int>,
  val lostMember: String?,
  private val place: GroundRoute.Point,
  private val route: GroundRoute?,
) {

  /** In the world, as opposed to sent away or broken up. */
  val isAbout: Boolean
    get() {
      return phase == Phase.STAYING || phase == Phase.TRAVELLING
    }

  val stop: AgendaStop
    get() {
      return company.agenda[stopIndex.mod(company.agenda.size)]
    }

  /** Where the company is at Bestia second [second]. */
  fun positionAt(second: Long): GroundRoute.Point {
    val way = route ?: return place
    val duration = (untilSecond - sinceSecond).toDouble()
    if (duration <= 0.0) return place

    return way.at(((pausedAtSecond ?: second) - sinceSecond) / duration * way.length)
  }

  /** This company the moment [member] was killed at [at]. */
  fun brokenUpBy(member: String, at: GroundRoute.Point): CompanyState {
    return CompanyState(
      company, Phase.BROKEN_UP, stopIndex, settlement, sinceSecond, untilSecond, pausedAtSecond, dateId, visited,
      lostMember = member, place = at, route = null,
    )
  }

  companion object {
    fun of(company: WanderingCompany, stored: StoredCompany): CompanyState {
      return CompanyState(
        company = company,
        phase = stored.phase,
        stopIndex = stored.stopIndex,
        settlement = stored.settlement,
        sinceSecond = stored.sinceSecond,
        untilSecond = stored.untilSecond,
        pausedAtSecond = stored.pausedAtSecond,
        dateId = stored.dateId,
        visited = visitedOf(stored),
        lostMember = stored.lostMember,
        place = GroundRoute.Point(stored.x, stored.y),
        route = stored.route.takeIf { stored.phase == Phase.TRAVELLING && it.isNotEmpty() }?.let(GroundRoute::decode),
      )
    }

    fun visitedOf(stored: StoredCompany): List<Int> {
      return stored.visited.split(',').filter { it.isNotEmpty() }.map { it.toInt() }
    }
  }
}
