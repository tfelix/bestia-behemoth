package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoutes
import net.bestia.zone.navigation.route.GroundRoute
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.wanderer.persistence.StoredCompany
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.persistence.StoredDate
import net.bestia.zone.wanderer.persistence.StoredDateRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import kotlin.random.Random

/**
 * Leads every company through its agenda, whether or not anybody is near: when it moves on, where to and by which
 * way. A date a game master set comes before the agenda.
 *
 * Off the tick, and decided by one node. Bodies are [net.bestia.zone.wanderer.ecs.WandererBodies]' business.
 */
@Service
class WandererPlanner(
  private val catalogue: WandererCatalogue,
  private val companies: Companies,
  private val dates: StoredDateRepository,
  private val towns: WandererTowns,
  private val roads: GroundRoutes,
  private val news: WandererNews,
  private val config: WandererConfig,
  private val worldService: WorldService,
  private val clock: BestiaClock,
  private val leases: JobLeases = JobLeases.ALL_HELD,
  private val random: Random = Random.Default,
) {

  /** @property settlement null for a spot outside every town */
  data class Destination(val at: GroundRoute.Point, val settlement: Int?)

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS, scheduler = SchedulingConfig.PLANNING)
  fun run() {
    if (!config.enabled || !worldService.isLoaded) return

    if (leases.holds(JobLeases.DIRECTING)) runAt(clock.now().absoluteSecond)
    companies.refresh()
  }

  /** One run at Bestia second [now]. */
  fun runAt(now: Long) {
    for (company in catalogue.companies()) {
      try {
        decide(company, now)
      } catch (_: OptimisticLockingFailureException) {
        LOG.info { "${company.id} changed while it was being planned; the next run looks again" }
      }
    }
  }

  /**
   * Sends [stored] off to [destination], to follow agenda entry [stopIndex] there.
   *
   * @return false when there is no way there on foot; the company stays as it is
   */
  fun setOut(
    stored: StoredCompany,
    company: WanderingCompany,
    destination: Destination,
    stopIndex: Int,
    now: Long,
    date: StoredDate? = null,
  ): Boolean {
    val before = CompanyState.of(company, stored)
    val route = roads.between(before.positionAt(now), destination.at) ?: return false

    val left = before.settlement.takeIf { before.phase == Phase.STAYING }
    if (left != null) stored.visited = (listOf(left) + before.visited).distinct().take(REMEMBERED_TOWNS).joinToString(",")
    stored.phase = Phase.TRAVELLING
    stored.pausedAtSecond = null
    stored.stopIndex = stopIndex
    stored.settlement = destination.settlement
    stored.x = destination.at.x
    stored.y = destination.at.y
    stored.sinceSecond = now
    stored.untilSecond = now + secondsFor(company, route.length)
    stored.route = route.encode()
    stored.dateId = date?.id
    companies.save(stored)

    if (left != null) news.wasHere(company, left)
    if (before.phase == Phase.TRAVELLING && before.dateId == null) before.settlement?.let { news.notComing(company, it) }
    if (date == null) announce(company, destination, stopIndex, stored.untilSecond)
    LOG.info { "${company.id} sets out for ${nameOf(destination)}, there in ${(stored.untilSecond - now) / 3_600} Bestia hours" }

    return true
  }

  /** Bestia seconds [company] walks for [tiles]. */
  fun secondsFor(company: WanderingCompany, tiles: Double): Long {
    return (tiles / company.pace * clock.speedFactor).toLong()
  }

  private fun decide(company: WanderingCompany, now: Long) {
    val stored = companies.load(company.id)
    if (stored == null) {
      enter(company, now)
      return
    }
    if (stored.pausedAtSecond != null || !CompanyState.of(company, stored).isAbout) return

    val date = nextDate(company, stored, now)
    if (date != null && stored.dateId != date.id && mustLeaveFor(date, company, stored, now)) {
      if (keepDate(date, company, stored, now)) return
    }

    val target = stored.settlement
    val isTargetLost = stored.phase == Phase.TRAVELLING && target != null && towns.town(target) == null
    when {
      isTargetLost -> moveOn(company, stored, now)
      now < stored.untilSecond -> Unit
      stored.phase == Phase.TRAVELLING -> arrive(company, stored, now)
      else -> moveOn(company, stored, now)
    }
  }

  private fun enter(company: WanderingCompany, now: Long) {
    val stop = company.agenda.first()
    val town = candidates(company, stop, current = null, visited = emptyList()).randomOrNull(random)
      ?: towns.standing().randomOrNull(random)
      ?: return

    companies.save(
      StoredCompany(
        companyId = company.id,
        settlement = town.index,
        x = town.at.x,
        y = town.at.y,
        sinceSecond = now,
        untilSecond = now + staySeconds(stop),
      )
    )
    LOG.info { "${company.id} enters the world in ${towns.nameOf(town.index)}" }
  }

  private fun arrive(company: WanderingCompany, stored: StoredCompany, now: Long) {
    val stop = CompanyState.of(company, stored).stop
    val date = stored.dateId?.let { dates.findById(it).orElse(null) }

    stored.phase = Phase.STAYING
    stored.route = ""
    stored.sinceSecond = now
    stored.untilSecond = date?.endsAtSecond ?: (now + staySeconds(stop))
    companies.save(stored)
  }

  /** On to the next agenda entry the world has a place for, or a while longer where it is. */
  private fun moveOn(company: WanderingCompany, stored: StoredCompany, now: Long) {
    stored.dateId?.let { dates.deleteAllById(listOf(it)) }

    val before = CompanyState.of(company, stored)
    for (step in 1..company.agenda.size) {
      val index = (stored.stopIndex + step) % company.agenda.size
      val nearby = inOrder(candidates(company, company.agenda[index], before.settlement, before.visited), before.positionAt(now))
      val found = nearby.take(TRIED_TOWNS).any { setOut(stored, company, Destination(it.at, it.index), index, now) }
      if (found) return
    }

    LOG.warn { "${company.id} finds no town to go to and stays another while" }
    val here = before.positionAt(now)
    stored.phase = Phase.STAYING
    stored.route = ""
    stored.settlement = towns.covering(here)?.index
    stored.x = here.x
    stored.y = here.y
    stored.dateId = null
    stored.sinceSecond = now
    stored.untilSecond = now + STAY_LONGER_SECONDS
    companies.save(stored)
  }

  /** Towns of the right kind, without the one it is in, those other companies are at, and if possible the last ones. */
  private fun candidates(
    company: WanderingCompany,
    stop: AgendaStop,
    current: Int?,
    visited: List<Int>,
  ): List<WandererTowns.Town> {
    val taken = companies.states().filter { it.company.id != company.id && it.isAbout }.mapNotNull { it.settlement }
    val fitting = towns.standing().filter { it.tier in stop.tiers && it.index != current && it.index !in taken }

    return fitting.filter { it.index !in visited }.ifEmpty { fitting }
  }

  /** The ones within a leg in any order, then the rest from near to far. */
  private fun inOrder(candidates: List<WandererTowns.Town>, from: GroundRoute.Point): List<WandererTowns.Town> {
    val reach = config.legMetres / worldService.config.voxelSize
    val (near, far) = candidates.partition { it.at.distanceTo(from) <= reach }

    return near.shuffled(random) + far.sortedBy { it.at.distanceTo(from) }
  }

  /** The next date to keep. One whose town fell or that was missed is dropped, one that comes near is announced. */
  private fun nextDate(company: WanderingCompany, stored: StoredCompany, now: Long): StoredDate? {
    val (lost, kept) = dates.findAllByCompanyIdOrderByStartsAtSecond(company.id)
      .filter { it.id != stored.dateId || stored.phase == Phase.TRAVELLING }
      .partition { it.endsAtSecond <= now || towns.town(it.settlement) == null }

    lost.forEach {
      LOG.warn { "${company.id} cannot keep date #${it.id} in ${towns.nameOf(it.settlement)}" }
      dates.delete(it)
      news.notComing(company, it.settlement)
    }
    kept.filter { !it.announced && it.startsAtSecond - now <= ANNOUNCED_AHEAD_SECONDS }.forEach { tellOf(it, company, now) }

    return kept.firstOrNull()
  }

  private fun tellOf(date: StoredDate, company: WanderingCompany, now: Long) {
    val town = towns.town(date.settlement) ?: return
    date.announced = true
    dates.save(date)
    if (date.startsAtSecond > now) news.coming(company, town, date.startsAtSecond)
  }

  private fun mustLeaveFor(date: StoredDate, company: WanderingCompany, stored: StoredCompany, now: Long): Boolean {
    val town = towns.town(date.settlement) ?: return false
    val straight = CompanyState.of(company, stored).positionAt(now).distanceTo(town.at)

    return now + secondsFor(company, straight * DETOUR) + EARLY_SECONDS >= date.startsAtSecond
  }

  private fun keepDate(date: StoredDate, company: WanderingCompany, stored: StoredCompany, now: Long): Boolean {
    if (stored.phase == Phase.STAYING && stored.settlement == date.settlement) {
      stored.dateId = date.id
      stored.stopIndex = date.stopIndex
      stored.untilSecond = date.endsAtSecond
      companies.save(stored)
      return true
    }

    val town = towns.town(date.settlement) ?: return false
    val cutShort = stored.dateId.takeIf { stored.phase == Phase.STAYING }
    val hasLeft = setOut(stored, company, Destination(town.at, town.index), date.stopIndex, now, date)
    if (hasLeft && cutShort != null) dates.deleteAllById(listOf(cutShort))

    return hasLeft
  }

  private fun announce(company: WanderingCompany, destination: Destination, stopIndex: Int, atSecond: Long) {
    val town = destination.settlement?.let(towns::town) ?: return
    when (company.agenda[stopIndex].announcement) {
      Announcement.OPEN -> news.coming(company, town, atSecond)
      Announcement.GOSSIP -> news.gossip(town)
      Announcement.NONE -> Unit
    }
  }

  private fun staySeconds(stop: AgendaStop): Long {
    return random.nextInt(stop.minStayHours, stop.maxStayHours + 1) * SECONDS_PER_HOUR
  }

  private fun nameOf(destination: Destination): String {
    return destination.settlement?.let(towns::nameOf) ?: "(${destination.at.x}, ${destination.at.y})"
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val RUN_EVERY_MS = 10_000L
    const val SECONDS_PER_HOUR = 3_600L

    /** Towns it does not come back to while there are others. */
    const val REMEMBERED_TOWNS = 6

    /** Each try may survey a way for seconds. */
    const val TRIED_TOWNS = 4
    const val STAY_LONGER_SECONDS = 4 * SECONDS_PER_HOUR

    /** How much longer a way over ground is than the straight line, at worst. */
    const val DETOUR = 1.8
    const val EARLY_SECONDS = 2 * SECONDS_PER_HOUR

    /** Six Bestia days are two real ones. */
    const val ANNOUNCED_AHEAD_SECONDS = 6 * 24 * SECONDS_PER_HOUR
  }
}
