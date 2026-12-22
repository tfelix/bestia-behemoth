package net.bestia.worldgen.history

import net.bestia.worldgen.civ.Culture
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.CivOrigin
import net.bestia.worldgen.core.CultFate
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.FigureRole
import net.bestia.worldgen.core.MonsterFate
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.vector.Vec2d
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The simulation on hand-made settlement sites, without building a world. [HistoryStageTest] covers the
 * simulation against a real world; this covers rules that need a specific map to show.
 */
class HistorySimTest {

  @Test
  fun `cities of different cultures each found a civ`() {
    val chronicle = simulate(
      listOf(
        site(0.0, 0.0, SettlementTier.CITY, Culture.AGRARIAN),
        site(300.0, 0.0, SettlementTier.CITY, Culture.PASTORAL),
        site(0.0, 300.0, SettlementTier.CITY, Culture.HIGHLAND)
      )
    )

    assertEquals(3, chronicle.civs.size)
  }

  @Test
  fun `two neighbouring peoples go to war`() {
    val chronicle = simulate(twoNeighbouringPeoples())

    assertEquals(2, chronicle.civs.count { it.origin == CivOrigin.SEEDED })
    assertTrue(
      chronicle.events.any { it.kind == EventKind.WAR_DECLARED },
      "two warlike neighbours 40 km apart never went to war in ${chronicle.span}"
    )
  }

  @Test
  fun `a world with one city still has two peoples`() {
    val chronicle = simulate(
      listOf(
        site(0.0, 0.0, SettlementTier.CITY, Culture.AGRARIAN),
        site(10.0, 0.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
        site(60.0, 0.0, SettlementTier.TOWN, Culture.AGRARIAN),
        site(5.0, 5.0, SettlementTier.HAMLET, Culture.AGRARIAN)
      )
    )

    assertTrue(chronicle.civs.size >= 2, "only ${chronicle.civs.size} civ")
    assertEquals(2, chronicle.civs[1].capital, "the second people should settle the town far from the city")
  }

  @Test
  fun `strangers can land on an empty coast`() {
    val sites = twoPeoplesAndAnEmptySite(emptySiteIsCoastal = true)
    val chronicle = simulate(sites, HistoryParams(arrivalChance = 50.0, arrivalFrom = 0, migrationChance = 0.0))

    val arrived = chronicle.civs.single { it.origin == CivOrigin.ARRIVED }
    assertEquals(sites.lastIndex, arrived.capital)
    assertTrue(chronicle.events.any { it.kind == EventKind.CIV_ARRIVED })
    assertTrue(
      chronicle.civs.none { it.origin == CivOrigin.MIGRATED },
      "migrants took a coastal site with migration switched off"
    )
  }

  @Test
  fun `a people can migrate overland to a remote inland site`() {
    val sites = twoPeoplesAndAnEmptySite(emptySiteIsCoastal = false)
    val chronicle = simulate(sites, HistoryParams(migrationChance = 50.0, migrationFrom = 0, arrivalChance = 0.0))

    val migrated = chronicle.civs.single { it.origin == CivOrigin.MIGRATED }
    assertEquals(sites.lastIndex, migrated.capital)
    assertTrue(chronicle.events.any { it.kind == EventKind.CIV_MIGRATED })
  }

  @Test
  fun `far towns of a large civ can break away`() {
    val sites = listOf(
      site(0.0, 0.0, SettlementTier.CITY, Culture.HIGHLAND),
      site(20.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(40.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(60.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(80.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(100.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(0.0, 600.0, SettlementTier.CITY, Culture.AGRARIAN)
    )
    val params = HistoryParams(secessionMinTowns = 3, revoltRate = 1.0, revoltSuccess = 1.0)
    val chronicle = simulate(sites, params)

    val seceded = chronicle.civs.firstOrNull { it.origin == CivOrigin.SECEDED }
    assertTrue(seceded != null, "no town broke away: ${chronicle.events.filter { it.kind == EventKind.CIV_REVOLT }}")
    assertEquals(0, seceded.parent)

    val secession = chronicle.events.first { it.kind == EventKind.CIV_SECEDED }
    val cause = chronicle.events.first { it.id in secession.causes }
    assertEquals(EventKind.CIV_REVOLT, cause.kind)
  }

  @Test
  fun `survivors of a buried town can found a people of their own`() {
    val sites = listOf(
      site(0.0, 0.0, SettlementTier.CITY, Culture.HIGHLAND),
      site(10.0, 0.0, SettlementTier.TOWN, Culture.HIGHLAND),
      site(400.0, 0.0, SettlementTier.CITY, Culture.AGRARIAN),
      // Out of reach of the highland people's expansion, inside the survivors' reach.
      site(-90.0, 0.0, SettlementTier.VILLAGE, Culture.HIGHLAND)
    )
    val volcanoUnderTheTown = VentFacts(0, Vec2d(10_000.0, 0.0), strength = 1.0)
    val params = HistoryParams(
      refugeeChance = 1.0, refugeeMinPopulation = 0.0, refugeeRange = 200_000.0,
      arrivalChance = 0.0, migrationChance = 0.0
    )
    val chronicle = simulate(sites, params, vents = listOf(volcanoUnderTheTown))

    val refounded = chronicle.civs.firstOrNull { it.origin == CivOrigin.REFOUNDED }
    assertTrue(refounded != null, "nobody survived to found anything: ${chronicle.eventCensus()}")
    assertEquals(3, refounded.capital)

    val founding = chronicle.events.first { it.kind == EventKind.CIV_REFOUNDED }
    assertEquals(EventKind.SETTLEMENT_BURIED, chronicle.events.first { it.id in founding.causes }.kind)
  }

  @Test
  fun `a long front spreads its battles over several fields`() {
    val chronicle = simulate(longFront(), FRONT_PARAMS)

    val fields = chronicle.sitesOfKind(SiteKind.BATTLEFIELD)
    assertTrue(fields.size >= 2, "one front of five town pairs gave ${fields.size} battlefield")
    val span = fields.maxOf { it.position.y } - fields.minOf { it.position.y }
    assertTrue(span >= 20_000.0, "the fields lie within ${span.toInt()} m of each other along an 80 km front")
  }

  @Test
  fun `a battle near an old field adds to it`() {
    val chronicle = simulate(longFront(), FRONT_PARAMS)

    val fields = chronicle.sitesOfKind(SiteKind.BATTLEFIELD)
    for (a in fields) {
      for (b in fields) {
        if (a.index >= b.index) continue
        val gap = a.position.distanceTo(b.position)
        assertTrue(gap > FRONT_PARAMS.battleMergeRadius, "fields ${a.index} and ${b.index} are ${gap.toInt()} m apart")
      }
    }

    val battles = chronicle.events.filter { it.kind == EventKind.BATTLE }
    assertEquals(battles.size, fields.sumOf { it.battles }, "the fields do not count every battle")
    assertTrue(fields.any { it.battles > 1 }, "no field was fought over twice in ${battles.size} battles")
    for (battle in battles) {
      val site = battle.actors.single { it.type == ActorType.SITE }
      assertEquals(SiteKind.BATTLEFIELD, chronicle.sites[site.index].kind)
    }
  }

  @Test
  fun `a dead ruler is followed by an heir of the house or by a new house`() {
    val chronicle = simulate(longFront(), FRONT_PARAMS)

    val successions = chronicle.events.filter { it.kind == EventKind.SUCCESSION }
    assertTrue(successions.isNotEmpty(), "no ruler was ever succeeded")
    for (succession in successions) {
      val heir = chronicle.figures[succession.actors[0].index]
      val dead = chronicle.figures[succession.actors[1].index]
      assertEquals(FigureRole.RULER, heir.role)

      val afterCrisis = chronicle.events.any { it.id in succession.causes && it.kind == EventKind.SUCCESSION_CRISIS }
      if (afterCrisis) {
        assertEquals(heir.index, chronicle.dynasties[heir.dynasty].founder, "a ruler after a crisis founds a house")
      } else {
        assertEquals(dead.index, heir.parent, "an heir is the dead ruler's child")
        assertEquals(dead.dynasty, heir.dynasty, "an heir is of the dead ruler's house")
      }
    }
  }

  @Test
  fun `families, marriages, feuds and oaths all happen across many worlds`() {
    val worlds = (1L..30L).map { simulate(longFront(), FRONT_PARAMS, seed = it) }
    val kinds = worlds.flatMap { world -> world.events.map { it.kind } }.toSet()

    val family = listOf(
      EventKind.SUCCESSION, EventKind.SUCCESSION_CRISIS, EventKind.MARRIAGE_ALLIANCE, EventKind.FEUD_BEGAN,
      EventKind.VENGEANCE_SWORN
    )
    for (kind in family) assertTrue(kind in kinds, "no $kind in 30 worlds")

    for (world in worlds) {
      for (figure in world.figures.filter { it.parent >= 0 }) {
        val parent = world.figures[figure.parent]
        assertTrue(parent.birthYear < figure.birthYear, "figure ${figure.index} rose before its parent")
      }
      val rulers = world.figures.filter { it.role == FigureRole.RULER && it.deathYear == 0 }
        .groupingBy { it.civ }
        .eachCount()
      assertTrue(rulers.values.all { it == 1 }, "more than one living ruler of a people: $rulers")
    }
  }

  @Test
  fun `a house that loses the throne can found a people in exile`() {
    val params = FRONT_PARAMS.copy(heirChance = 0.0, crisisExileChance = 1.0, crisisSplitChance = 0.0)
    val chronicle = simulate(twoPeoplesAndAnEmptySite(emptySiteIsCoastal = false), params)

    val exiled = chronicle.civs.firstOrNull { it.origin == CivOrigin.EXILED }
    assertTrue(exiled != null, "no house went into exile: ${chronicle.eventCensus()}")
    assertTrue(chronicle.dynasties.any { it.exiledTo == exiled.index }, "no house names the people it founded")
    assertTrue(chronicle.events.any { it.kind == EventKind.DYNASTY_EXILED })
  }

  @Test
  fun `a general can open a besieged town to the enemy`() {
    val chronicle = simulate(longFront(), FRONT_PARAMS.copy(betrayalChance = 1.0))

    val betrayal = chronicle.events.firstOrNull { it.kind == EventKind.BETRAYAL }
    assertTrue(betrayal != null, "no general betrayed a town: ${chronicle.eventCensus()}")
    val traitor = chronicle.figures[betrayal.actors.first { it.type == ActorType.FIGURE }.index]
    assertEquals(FigureRole.GENERAL, traitor.role)
  }

  @Test
  fun `a reference-size world has four or five gods and a larger one more`() {
    val small = simulate(villageGrid(side = 6))
    val large = simulate(villageGrid(side = 21))

    val first = { chronicle: Chronicle -> chronicle.deities.count { it.cause < 0 } }
    assertTrue(first(small) in 4..5, "${first(small)} first gods on ${small.settlements.size} sites")
    assertTrue(first(large) >= 9, "${first(large)} first gods on ${large.settlements.size} sites")
    assertEquals(small.deities.size, small.deities.map { it.domain }.distinct().size, "two gods of one domain")
  }

  @Test
  fun `every people and every town it founds has a patron among the world's gods`() {
    val chronicle = simulate(longFront(), FRONT_PARAMS)

    for (civ in chronicle.civs) {
      assertTrue(civ.patron in chronicle.deities.indices, "civ ${civ.index} has no patron")
    }
    for (town in chronicle.settlements.filter { it.wasFounded }) {
      assertTrue(town.patron in chronicle.deities.indices, "town ${town.index} serves no god")
    }
  }

  @Test
  fun `a persecuted cult can rise and rule its towns as a realm`() {
    val params = FRONT_PARAMS.copy(
      cultChance = 1.0, cultSpreadChance = 1.0, cultPersecutionChance = 0.2,
      cultWipeShare = 0.0, cultRevoltShare = 1.0
    )
    val chronicle = simulate(longFront(), params)

    assertTrue(chronicle.cults.isNotEmpty(), "no prophet ever founded a cult")
    for (cult in chronicle.cults) {
      assertEquals(SiteKind.SANCTUARY, chronicle.sites[cult.sanctuary].kind)
      assertEquals(cult.index, chronicle.sites[cult.sanctuary].cult)
    }
    val realm = chronicle.civs.firstOrNull { it.origin == CivOrigin.CULT_REALM }
    assertTrue(realm != null, "no cult rose as a realm: ${chronicle.eventCensus()}")
    assertTrue(chronicle.cults.any { it.fate == CultFate.REALM && it.realm == realm.index })
  }

  @Test
  fun `on a world with the Orders a cult can join one`() {
    val orders = OrderInfluence(chaos = 1.0, eternity = 1.0, circle = 1.0)
    val params = FRONT_PARAMS.copy(orderInfluence = orders, cultChance = 1.0, cultAbsorbChance = 0.2)
    val chronicle = simulate(longFront(), params)

    assertTrue(
      chronicle.events.any { it.kind == EventKind.CULT_ABSORBED },
      "no cult joined an Order: ${chronicle.eventCensus()}"
    )
    assertTrue(chronicle.cults.any { it.fate == CultFate.ABSORBED })
  }

  @Test
  fun `a world wakes world bosses, keeps one alive, and each ends in its place`() {
    for (seed in 1L..20L) {
      val chronicle = simulate(longFront(), FRONT_PARAMS, seed = seed, candidates = lairs())

      val monsters = chronicle.monsters
      assertTrue(monsters.size >= 2, "seed $seed woke ${monsters.size} world boss")
      assertTrue(monsters.any { it.alive }, "seed $seed has no world boss alive: ${monsters.map { it.fate }}")
      assertEquals(monsters.size, monsters.map { it.boss }.distinct().size, "seed $seed woke one boss twice")

      for (monster in monsters) {
        val site = chronicle.sites[monster.site]
        val expected = when (monster.fate) {
          MonsterFate.SLAIN -> SiteKind.BATTLEFIELD
          MonsterFate.SEALED -> SiteKind.SEAL
          MonsterFate.WITHDRAWN, MonsterFate.VANISHED -> SiteKind.LAIR
        }
        assertEquals(expected, site.kind, "seed $seed: ${monster.boss} ${monster.fate}")
        assertEquals(monster.index, site.monster)
      }
    }
  }

  @Test
  fun `a slain world boss leaves its slayer a trophy`() {
    val params = FRONT_PARAMS.copy(slainWeight = 1.0, sealedWeight = 0.0, withdrawnWeight = 1.0, vanishedWeight = 0.0)
    val chronicle = simulate(longFront(), params, candidates = lairs())

    val slain = chronicle.monsters.firstOrNull { it.fate == MonsterFate.SLAIN }
    assertTrue(slain != null, "no world boss was slain: ${chronicle.monsters.map { it.fate }}")
    assertEquals(slain.hero, chronicle.artifacts[slain.trophy].forgedBy, "the trophy is not the slayer's")
  }

  @Test
  fun `a world with nowhere for a lair wakes no world boss`() {
    assertTrue(simulate(longFront(), FRONT_PARAMS).monsters.isEmpty())
  }

  @Test
  fun `an artifact nobody takes up is kept in a standing town`() {
    val worlds = (1L..8L).map { simulate(villageGrid(6), seed = it) }
    val kept = worlds.flatMap { world -> world.artifacts.filter { it.keptAt >= 0 }.map { world to it } }

    assertTrue(kept.isNotEmpty(), "no artifact is kept in a temple on any seed")
    for ((world, relic) in kept) {
      assertTrue(!world.settlements[relic.keptAt].isRuin, "artifact ${relic.index} is kept in a ruin")
      assertTrue(relic.homeTemple >= 0, "artifact ${relic.index} is kept but has no home temple")
    }
    assertTrue(worlds.any { world -> world.artifacts.any { it.holder >= 0 } }, "no artifact is carried today")
  }

  @Test
  fun `conquerors carry off what a town kept`() {
    val worlds = (1L..16L).map { simulate(longFront(), FRONT_PARAMS, seed = it) }
    val plundered = worlds.flatMap { world ->
      world.events.filter { it.kind == EventKind.ARTIFACT_PLUNDERED }.map { world to it }
    }

    assertTrue(plundered.isNotEmpty(), "no conquest carried off a kept artifact on any seed")
    for ((world, event) in plundered) {
      val relic = world.artifacts[event.actors.first { it.type == ActorType.ARTIFACT }.index]
      assertTrue(relic.homeTemple >= 0, "a plundered artifact has no home to want it back")
    }
  }

  @Test
  fun `a conquered town keeps every name it had, as its event lines said it`() {
    val worlds = (1L..16L).map { simulate(longFront(), FRONT_PARAMS, seed = it) }
    val renamed = worlds.flatMap { world ->
      world.settlements.filter { it.formerNames.isNotEmpty() }.map { world to it }
    }

    assertTrue(renamed.any { (_, town) -> town.formerNames.size >= 2 }, "no town was conquered twice on any seed")
    for ((world, town) in renamed) {
      assertEquals(town.foundedYear, town.formerNames.first().since)
      val events = world.eventsOf(Actor(ActorType.SETTLEMENT, town.index))
      for (conquest in events.filter { it.kind == EventKind.CONQUEST }) {
        val former = town.formerNames.first { it.until == conquest.year }
        val oldName = Names.place(former.seed, former.cultureIndex)
        assertTrue(conquest.detail.endsWith("rename it from $oldName"), "${conquest.detail} should end in $oldName")
      }

      val firstName = Names.place(town.formerNames.first().seed, town.formerNames.first().cultureIndex)
      events.firstOrNull { it.kind == EventKind.SETTLEMENT_FOUNDED }?.let {
        assertTrue(firstName in it.detail, "${it.detail} should name $firstName")
      }
    }
  }

  @Test
  fun `the same sites give the same history`() {
    val first = simulate(twoNeighbouringPeoples())
    val second = simulate(twoNeighbouringPeoples())

    assertEquals(first.events.map { it.toString() }, second.events.map { it.toString() })
  }

  /** Two decisions on one salt read the same roll whenever their keys line up, which correlates them silently. */
  @Test
  fun `no two decisions share a salt`() {
    val salts = HistorySim::class.java.declaredFields
      .filter { it.name.endsWith("_SALT") }
      .associate { field ->
        field.isAccessible = true
        field.name to field.getLong(null)
      }

    val shared = salts.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
    assertTrue(salts.isNotEmpty(), "found no salts to check")
    assertTrue(shared.isEmpty(), "salts used by more than one decision: $shared")
  }

  private fun twoNeighbouringPeoples(): List<SiteFacts> {
    return listOf(
      site(0.0, 0.0, SettlementTier.CITY, Culture.AGRARIAN),
      site(10.0, 0.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
      site(0.0, 10.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
      site(-10.0, 0.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
      site(0.0, -10.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
      site(40.0, 0.0, SettlementTier.CITY, Culture.PASTORAL),
      site(50.0, 0.0, SettlementTier.VILLAGE, Culture.PASTORAL),
      site(40.0, 10.0, SettlementTier.VILLAGE, Culture.PASTORAL),
      site(40.0, -10.0, SettlementTier.VILLAGE, Culture.PASTORAL)
    )
  }

  /**
   * Two peoples facing each other along an 80 km border, 25 km apart. Quick to war, but not before their villages
   * stand: a war in the first decades is two lone cities, and one of them falls.
   */
  private fun longFront(): List<SiteFacts> {
    fun tierAt(step: Int) = if (step == 2) SettlementTier.CITY else SettlementTier.VILLAGE
    val west = (0..4).map { site(0.0, it * 20.0, tierAt(it), Culture.AGRARIAN) }
    val east = (0..4).map { site(25.0, it * 20.0, tierAt(it), Culture.PASTORAL) }
    return west + east
  }

  /** A square of villages 10 km apart, with two cities of different cultures in it so two peoples settle. */
  private fun villageGrid(side: Int): List<SiteFacts> {
    return (0 until side * side).map { cell ->
      val x = (cell % side) * 10.0
      val y = (cell / side) * 10.0
      val tier = if (cell == 0 || cell == side * side - 1) SettlementTier.CITY else SettlementTier.VILLAGE
      site(x, y, tier, if (cell % 2 == 0) Culture.AGRARIAN else Culture.PASTORAL)
    }
  }

  /** Two peoples far out of each other's reach, and one empty site farther still. */
  private fun twoPeoplesAndAnEmptySite(emptySiteIsCoastal: Boolean): List<SiteFacts> {
    return listOf(
      site(0.0, 0.0, SettlementTier.CITY, Culture.AGRARIAN),
      site(10.0, 0.0, SettlementTier.VILLAGE, Culture.AGRARIAN),
      site(400.0, 0.0, SettlementTier.CITY, Culture.HIGHLAND),
      site(400.0, 10.0, SettlementTier.VILLAGE, Culture.HIGHLAND),
      site(200.0, 300.0, SettlementTier.VILLAGE, Culture.AGRARIAN, coastal = emptySiteIsCoastal)
    )
  }

  @Test
  fun `a tomb beside a lakeside town stands on the dry side`() {
    val eastIsLake = SpecialSiteCandidates(
      emptyList(), emptyList(), emptyList(), emptyList(),
      freeboardAt = { at -> if ((at.x % 25_000.0 + 25_000.0) % 25_000.0 in 1.0..5_000.0) -3.0 else 50.0 }
    )
    val besideTowns = setOf(SiteKind.TOMB, SiteKind.MONUMENT, SiteKind.SANCTUARY, SiteKind.SEAL)

    val anywhere = simulate(longFront()).sites.filter { it.kind in besideTowns }
    val placed = simulate(longFront(), candidates = eastIsLake).sites.filter { it.kind in besideTowns }

    assertTrue(anywhere.any { eastIsLake.freeboardAt(it.position) < 0.0 }, "nothing here would have been wet")
    assertEquals(emptyList(), placed.filter { eastIsLake.freeboardAt(it.position) < 0.0 })
  }

  private fun simulate(
    sites: List<SiteFacts>,
    params: HistoryParams = HistoryParams(),
    vents: List<VentFacts> = emptyList(),
    seed: Long = 1L,
    candidates: SpecialSiteCandidates = SpecialSiteCandidates.EMPTY
  ): Chronicle {
    val facts = sites.mapIndexed { index, site -> site.withIndex(index) }
    return HistorySim(params, facts, vents, candidates, seed, seed).run()
  }

  /** A deep cave end, remote land and deep sea far out from [longFront], so every world boss has its lair. */
  private fun lairs(): SpecialSiteCandidates {
    fun at(xKm: Double, yKm: Double, detail: Int = -1) = SiteCandidate(Vec2d(xKm * 1000.0, yKm * 1000.0), 1.0, detail)
    return SpecialSiteCandidates(
      emptyList(), emptyList(), emptyList(), emptyList(),
      caves = listOf(at(-120.0, 40.0, detail = 0), at(-120.0, 140.0, detail = 1)),
      remote = listOf(at(150.0, 40.0), at(150.0, 160.0)),
      deeps = listOf(at(40.0, -150.0), at(40.0, 250.0))
    )
  }

  private fun site(
    xKm: Double,
    yKm: Double,
    tier: SettlementTier,
    culture: Culture,
    coastal: Boolean = false
  ): SiteFacts {
    return SiteFacts(
      index = 0,
      position = Vec2d(xKm * 1000.0, yKm * 1000.0),
      tier = tier,
      cultureIndex = Culture.indexOf(culture),
      potential = tier.maxPopulation / 2,
      habitability = 0.8,
      fertility = 0.7,
      volcanism = 0.0,
      floodRisk = 0.0,
      coastal = coastal,
      resourceValue = 0.5
    )
  }

  private fun SiteFacts.withIndex(index: Int): SiteFacts {
    return SiteFacts(
      index, position, tier, cultureIndex, potential, habitability, fertility, volcanism, floodRisk, coastal,
      resourceValue, mana
    )
  }

  private companion object {
    val FRONT_PARAMS = HistoryParams(warThreshold = 0.3, arrivalChance = 0.0, migrationChance = 0.0, revoltRate = 0.0)
  }
}
