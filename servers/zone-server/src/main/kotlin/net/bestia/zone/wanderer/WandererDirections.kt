package net.bestia.zone.wanderer

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.wanderer.WandererPlanner.Destination
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.persistence.StoredDate
import net.bestia.zone.wanderer.persistence.StoredDateRepository
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** What a game master can tell a company to do. Off the tick. Nothing here brings back a company that broke up. */
@Service
class WandererDirections(
  private val companies: Companies,
  private val planner: WandererPlanner,
  private val dates: StoredDateRepository,
  private val towns: WandererTowns,
  private val news: WandererNews,
  private val clock: BestiaClock,
  private val realClock: Clock = Clock.systemUTC(),
) {

  sealed interface SetDate {
    data class Kept(val date: StoredDate) : SetDate
    data object Passed : SetDate

    /** Even leaving now it would come [late] after the hour, by the straight line. */
    data class TooFar(val late: Duration) : SetDate
  }

  fun pause(company: WanderingCompany): Boolean {
    val now = clock.now().absoluteSecond
    return companies.change(company.id) { stored ->
      val canPause = stored.pausedAtSecond == null && CompanyState.of(company, stored).isAbout
      if (canPause) stored.pausedAtSecond = now
      canPause
    }.also { log(company, "pause", it) }
  }

  fun resume(company: WanderingCompany): Boolean {
    val now = clock.now().absoluteSecond
    return companies.change(company.id) { stored ->
      val rested = now - (stored.pausedAtSecond ?: return@change false)
      stored.sinceSecond += rested
      stored.untilSecond += rested
      stored.pausedAtSecond = null
      true
    }.also { log(company, "resume", it) }
  }

  /** @return false when there is no way there, or nobody left to walk it */
  fun send(company: WanderingCompany, destination: Destination): Boolean {
    val stored = companies.load(company.id) ?: return false
    if (!CompanyState.of(company, stored).isAbout) return false

    val now = clock.now().absoluteSecond
    return planner.setOut(stored, company, destination, showOf(company), now).also { log(company, "send to $destination", it) }
  }

  /** Puts the company down at [destination] at once, ready to perform. */
  fun place(company: WanderingCompany, destination: Destination): Boolean {
    val now = clock.now().absoluteSecond
    val index = showOf(company)

    return companies.change(company.id) { stored ->
      if (stored.phase == Phase.BROKEN_UP) return@change false
      stored.phase = Phase.STAYING
      stored.stopIndex = index
      stored.settlement = destination.settlement
      stored.x = destination.at.x
      stored.y = destination.at.y
      stored.route = ""
      stored.sinceSecond = now
      stored.untilSecond = now + company.agenda[index].maxStayHours * SECONDS_PER_HOUR
      stored.pausedAtSecond = null
      stored.dateId = null
      true
    }.also { log(company, "place at $destination", it) }
  }

  /** Out of the world until [place] brings it back. Its dates are cancelled. */
  fun sendAway(company: WanderingCompany): Boolean {
    val now = clock.now().absoluteSecond
    val target = companies.stateOf(company.id)?.takeIf { it.phase == Phase.TRAVELLING }?.settlement
    val isGone = companies.change(company.id) { stored ->
      val state = CompanyState.of(company, stored)
      if (!state.isAbout) return@change false
      val at = state.positionAt(now)
      stored.phase = Phase.AWAY
      stored.x = at.x
      stored.y = at.y
      stored.route = ""
      stored.settlement = null
      stored.pausedAtSecond = null
      stored.dateId = null
      true
    }

    if (isGone) {
      target?.let { news.notComing(company, it) }
      datesOf(company).forEach { cancel(company, it.id) }
    }
    return isGone.also { log(company, "send away", it) }
  }

  /** Has [company] in [town] at the real moment [at]. */
  fun setDate(company: WanderingCompany, town: WandererTowns.Town, at: Instant): SetDate {
    val ahead = Duration.between(realClock.instant(), at)
    if (ahead <= Duration.ZERO) return SetDate.Passed

    companies.stateOf(company.id)?.takeIf { it.isAbout }?.let { state ->
      val straight = state.positionAt(clock.now().absoluteSecond).distanceTo(town.at)
      val walk = Duration.ofSeconds((straight / company.pace).toLong())
      if (walk > ahead) return SetDate.TooFar(walk - ahead)
    }

    val starts = clock.now().absoluteSecond + (ahead.seconds * clock.speedFactor).toLong()
    val index = showOf(company)
    val stored = StoredDate(company.id, town.index, index, starts, starts + company.agenda[index].minStayHours * SECONDS_PER_HOUR)

    return SetDate.Kept(dates.save(stored)).also { log(company, "date in ${towns.nameOf(town.index)} at $at", true) }
  }

  fun cancel(company: WanderingCompany, dateId: Long): Boolean {
    val date = dates.findById(dateId).orElse(null)?.takeIf { it.companyId == company.id } ?: return false
    // A company already there or under way treats it as an ordinary stop from now on.
    companies.change(company.id) { stored ->
      val isKeepingIt = stored.dateId == dateId
      if (isKeepingIt) stored.dateId = null
      isKeepingIt
    }
    dates.delete(date)
    news.notComing(company, date.settlement)

    return true.also { log(company, "cancel date #$dateId", it) }
  }

  fun datesOf(company: WanderingCompany): List<StoredDate> {
    return dates.findAllByCompanyIdOrderByStartsAtSecond(company.id)
  }

  /** The real moment of Bestia second [second]. */
  fun realTimeOf(second: Long): Instant {
    val ahead = (second - clock.now().absoluteSecond) / clock.speedFactor
    return realClock.instant().plusSeconds(ahead.toLong())
  }

  /** The first agenda entry worth coming for. */
  private fun showOf(company: WanderingCompany): Int {
    return company.agenda.indexOfFirst { it.isShow }.coerceAtLeast(0)
  }

  private fun log(company: WanderingCompany, order: String, done: Boolean) {
    LOG.info { "A game master told ${company.id}: $order (${if (done) "done" else "not possible"})" }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    const val SECONDS_PER_HOUR = 3_600L
  }
}
