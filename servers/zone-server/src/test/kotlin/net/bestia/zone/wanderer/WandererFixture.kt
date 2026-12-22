package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoutes
import net.bestia.zone.navigation.route.GroundRoute
import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.zone.wanderer.persistence.StoredCompany
import net.bestia.zone.wanderer.persistence.StoredCompanyRepository
import net.bestia.zone.wanderer.persistence.StoredDate
import net.bestia.zone.wanderer.persistence.StoredDateRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import java.util.Optional
import kotlin.random.Random

/** Two actors on a map of three towns, with straight roads, the tables in memory and a clock a test sets. */
class WandererFixture {

  val company = WanderingCompany(
    "band", listOf("singer", "drummer"), pace = 2.0,
    agenda = listOf(
      AgendaStop(setOf(Activity.TELL_STORIES, Activity.POSE_RIDDLES), setOf(SettlementTier.TOWN), 10, 10, Announcement.OPEN),
      AgendaStop(setOf(Activity.REST), setOf(SettlementTier.VILLAGE), 4, 4),
    ),
  )
  val singer = character("singer", mortal = true)
  val catalogue = mockk<WandererCatalogue> {
    every { companies() } returns listOf(company)
    every { company(any()) } answers { company.takeIf { it.id == firstArg() } }
    every { character(any()) } answers { character(firstArg(), mortal = true) }
  }

  val townA = WandererTowns.Town(1, GroundRoute.Point(0, 0), SettlementTier.TOWN, 200.0)
  val townB = WandererTowns.Town(2, GroundRoute.Point(10_000, 0), SettlementTier.TOWN, 200.0)
  val village = WandererTowns.Town(3, GroundRoute.Point(5_000, 0), SettlementTier.VILLAGE, 80.0)
  val fallen = HashSet<Int>()
  val towns = mockk<WandererTowns> {
    every { standing() } answers { listOf(townA, townB, village).filter { it.index !in fallen } }
    every { town(any()) } answers { standing().firstOrNull { it.index == firstArg() } }
    every { covering(any()) } returns null
    every { nameOf(any()) } answers { "Town ${firstArg<Int>()}" }
  }
  val roads = mockk<GroundRoutes> {
    every { between(any(), any()) } answers { GroundRoute(listOf(firstArg(), secondArg())) }
  }
  val news = mockk<WandererNews>(relaxed = true)

  private val companyRows = HashMap<String, StoredCompany>()
  private val companyTable = mockk<StoredCompanyRepository> {
    every { findAll() } answers { companyRows.values.toList() }
    every { findById(any()) } answers { Optional.ofNullable(companyRows[firstArg()]) }
    every { saveAndFlush(any<StoredCompany>()) } answers {
      firstArg<StoredCompany>().also { companyRows[it.companyId] = it }
    }
  }
  val dateRows = LinkedHashMap<Long, StoredDate>()
  val dates = mockk<StoredDateRepository> {
    every { findAllByCompanyIdOrderByStartsAtSecond(any()) } answers {
      dateRows.values.filter { it.companyId == firstArg() }.sortedBy { it.startsAtSecond }
    }
    every { findById(any()) } answers { Optional.ofNullable(dateRows[firstArg()]) }
    every { save(any<StoredDate>()) } answers {
      firstArg<StoredDate>().also {
        if (it.id == 0L) it.id = dateRows.size + 1L
        dateRows[it.id] = it
      }
    }
    every { delete(any()) } answers { dateRows.remove(firstArg<StoredDate>().id) }
    every { deleteAllById(any()) } answers { firstArg<Iterable<Long>>().forEach(dateRows::remove) }
    every { deleteAll(any<Iterable<StoredDate>>()) } answers {
      firstArg<Iterable<StoredDate>>().toList().forEach { dateRows.remove(it.id) }
    }
  }

  var now = 0L
  val clock = mockk<BestiaClock> {
    every { now() } answers { mockk<BestiaDateTime> { every { absoluteSecond } returns now } }
    every { speedFactor } returns 3.0
  }
  private val worldService = mockk<WorldService> {
    every { config } returns mockk { every { voxelSize } returns 1.0 }
    every { isLoaded } returns true
  }

  val companies = Companies(catalogue, companyTable)
  val planner = WandererPlanner(
    catalogue, companies, dates, towns, roads, news, WandererConfig(), worldService, clock, random = Random(1),
  )

  fun state(): CompanyState {
    return companies.stateOf(company.id)!!
  }

  fun runAt(second: Long) {
    now = second
    planner.runAt(second)
  }

  /** The company standing in [town] until [until]. */
  fun standIn(town: WandererTowns.Town, stopIndex: Int = 0, until: Long = 100_000) {
    companies.save(
      StoredCompany(
        company.id, stopIndex = stopIndex, settlement = town.index, x = town.at.x, y = town.at.y, untilSecond = until,
      )
    )
  }

  companion object {
    fun character(id: String, mortal: Boolean): WandererCharacter {
      return WandererCharacter(
        id, id.replaceFirstChar { it.uppercase() }, mortal, level = 5,
        lines = CharacterLine.entries.associateWith { 1 },
        stories = listOf("OLD", "NEW"),
        riddles = listOf(WandererCharacter.Riddle("ONE", 3, 2), WandererCharacter.Riddle("TWO", 3, 1)),
      )
    }
  }
}
