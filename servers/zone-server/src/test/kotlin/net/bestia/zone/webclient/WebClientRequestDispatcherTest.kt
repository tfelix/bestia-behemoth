package net.bestia.zone.webclient

import net.bestia.bus.contract.OrderSheet
import net.bestia.zone.ai.profile.OrderRule
import net.bestia.bus.contract.OrderRuleLine
import net.bestia.zone.ai.profile.OrderOverrides
import net.bestia.bus.contract.OrderNumbers
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.BusRequest
import net.bestia.bus.contract.MapPoint
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.LearnedSkill
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.Courage
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.webclient.query.MapPlane
import net.bestia.zone.webclient.query.NotebookCommands
import net.bestia.zone.compendium.CompendiumStore
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.text.persistence.WorldText
import net.bestia.zone.text.persistence.WorldTextRepository
import net.bestia.zone.travel.JourneyService
import net.bestia.zone.travel.RoutesCollection
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.test.context.ActiveProfiles
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The web client's questions, answered by the zone from the scenario fixture: account 1 holds two masters and
 * three bestias, account 2 one master.
 */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class WebClientRequestDispatcherTest {

  @Autowired
  private lateinit var dispatcher: WebClientRequestDispatcher

  @Autowired
  private lateinit var masters: MasterRepository

  @Autowired
  private lateinit var playerBestias: PlayerBestiaRepository

  @Autowired
  private lateinit var learnedSkills: LearnedSkillRepository

  @Autowired
  private lateinit var skills: SkillRepository

  @Autowired
  private lateinit var compendium: CompendiumStore

  @Autowired
  private lateinit var journeys: JourneyService

  @Autowired
  private lateinit var plane: MapPlane

  @Autowired
  private lateinit var worldService: WorldService

  @Autowired
  private lateinit var chartService: ChartService

  @Autowired
  private lateinit var worldTexts: WorldTextRepository

  @Test
  fun `an account sees its own masters and nobody else's`() {
    val answer = ask(1L, ZoneQuery.ListMasters).answer

    assertIs<ZoneAnswer.Masters>(answer)
    assertEquals(masters.findAllByAccountIdOrderBySlot(1L).map { it.id }, answer.masters.map { it.id })
  }

  @Test
  fun `another account's master is reported as not there`() {
    val foreign = masters.findAllByAccountIdOrderBySlot(2L).first()

    for (query in listOf(
      ZoneQuery.MasterSheet(foreign.id),
      ZoneQuery.BestiaRoster(foreign.id),
      ZoneQuery.Inventory(foreign.id),
      ZoneQuery.PartyRoster(foreign.id),
      ZoneQuery.Compendium(foreign.id),
      ZoneQuery.Recap(foreign.id),
      ZoneQuery.MapTile(foreign.id, level = 0, x = 0, y = 0, ifNoneMatch = null),
      ZoneQuery.Theodolites(foreign.id),
      ZoneQuery.StartSurvey(foreign.id, structureId = 1, km = 1),
    )) {
      assertEquals(Status.NOT_FOUND, ask(1L, query).status, "for $query")
    }
  }

  @Test
  fun `the numbers of the running world and the game log are answered`() {
    val records = ask(1L, ZoneQuery.WorldRecords).answer
    val log = ask(1L, ZoneQuery.GameLog())
    val nobody = ask(1L, ZoneQuery.GameLog(masterName = "Nobody of this name"))

    assertIs<ZoneAnswer.WorldRecords>(records)
    assertEquals(worldService.record.name, records.worldName)
    assertIs<ZoneAnswer.GameLogPage>(log.answer)
    assertEquals(Status.NOT_FOUND, nobody.status)
  }

  @Test
  fun `a master's sheet, bestias and bags are read for its owner`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()

    val sheet = ask(1L, ZoneQuery.MasterSheet(master.id)).answer
    val roster = ask(1L, ZoneQuery.BestiaRoster(master.id)).answer
    val bag = ask(1L, ZoneQuery.Inventory(master.id)).answer

    assertIs<ZoneAnswer.Sheet>(sheet)
    assertEquals(master.name, sheet.name)
    assertIs<ZoneAnswer.Roster>(roster)
    assertEquals(playerBestias.findAllByMasterId(master.id).size, roster.bestias.size)
    assertTrue(roster.bestias.all { it.metresPerSecond > 0.0 })
    assertIs<ZoneAnswer.Bag>(bag)
    assertEquals(listOf("MASTER") + roster.bestias.map { "BESTIA" }, bag.holders.map { it.kind })
  }

  @Test
  fun `a master's sheet lists the skills it has learned`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    learnedSkills.deleteAll(learnedSkills.findAllByMasterId(master.id))
    val cooking = skills.findAll().single { it.identifier == "M_COOKING" }
    val learned = learnedSkills.save(LearnedSkill(cooking, level = 2, master = master))

    try {
      val sheet = ask(1L, ZoneQuery.MasterSheet(master.id)).answer

      assertIs<ZoneAnswer.Sheet>(sheet)
      assertEquals(listOf(ZoneAnswer.Sheet.Skill(cooking.id, 2)), sheet.skills)
    } finally {
      learnedSkills.delete(learned)
    }
  }

  @Test
  fun `the catalogue lists items and species under a stable version`() {
    val first = ask(1L, ZoneQuery.Catalog).answer
    val second = ask(2L, ZoneQuery.Catalog).answer

    assertIs<ZoneAnswer.CatalogData>(first)
    assertTrue(first.items.isNotEmpty() && first.bestias.isNotEmpty())
    assertEquals(first.version, (second as ZoneAnswer.CatalogData).version)
  }

  @Test
  fun `orders are stored, and refused for an unknown job or courage or a stranger`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    val bestia = playerBestias.findAllByMasterId(master.id).first()
    val before = bestia.aiConfig

    try {
      val set = ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "guard", "bold"))
      assertEquals(ZoneAnswer.Orders(bestia.id, BestiaJob.GUARD.name, Courage.BOLD.name), set.answer)
      assertEquals(AiConfig(BestiaJob.GUARD, Courage.BOLD), playerBestias.findByIdOrNull(bestia.id)!!.aiConfig)

      val tuned = ZoneQuery.SetOrders(
        master.id, bestia.id, "GATHER", "STEADY", fallbackJob = "GUARD",
        overrides = OrderNumbers(haulAtLoadPct = 60, areaRadius = 500),
      )
      ask(1L, tuned)
      assertEquals(
        AiConfig(BestiaJob.GATHER, Courage.STEADY, BestiaJob.GUARD, OrderOverrides(haulAtLoadPct = 60, areaRadius = 64)),
        playerBestias.findByIdOrNull(bestia.id)!!.aiConfig,
        "a fallback and clamped numbers survive the database",
      )
      assertEquals(Status.INVALID, ask(1L, tuned.copy(job = "GUARD")).status, "a guard takes no fallback")
      assertEquals(Status.INVALID, ask(1L, tuned.copy(fallbackJob = "CRAFT")).status, "a blob has no hands to craft with")

      ask(1L, tuned.copy(rules = listOf(OrderRuleLine("NIGHT", null, "REST_AT_HOME"))))
      assertEquals(
        listOf(OrderRule(OrderRule.Condition.NIGHT, null, OrderRule.Action.REST_AT_HOME)),
        playerBestias.findByIdOrNull(bestia.id)!!.aiConfig.rules,
        "rules survive the database",
      )
      val badRule = tuned.copy(rules = listOf(OrderRuleLine("NIGHT", 5, "EAT")))
      assertEquals(Status.INVALID, ask(1L, badRule).status, "night takes no number and does not mean eat")

      assertEquals(Status.INVALID, ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "DANCE", "BOLD")).status)
      assertEquals(Status.INVALID, ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "GUARD", "RECKLESS")).status)
      assertEquals(Status.NOT_FOUND, ask(2L, ZoneQuery.SetOrders(master.id, bestia.id, "GUARD", "BOLD")).status)
    } finally {
      ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, before.job.name, before.courage.name, before.fallbackJob?.name))
    }
  }

  @Test
  fun `a bestia follows its preset as it changes and keeps its own numbers, until the preset is deleted`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    val bestia = playerBestias.findAllByMasterId(master.id).first()
    val before = bestia.aiConfig
    val gatherer = OrderSheet("GATHER", "BOLD", overrides = OrderNumbers(haulAtLoadPct = 60))

    try {
      val created = assertIs<ZoneAnswer.OrderPresets>(ask(1L, ZoneQuery.SaveOrderPreset(master.id, null, " Camp ", gatherer)).answer)
      val preset = created.presets.single { it.name == "Camp" }

      ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "REST", "TIMID", overrides = OrderNumbers(eatBelowStaminaPct = 70), presetId = preset.id))
      ask(1L, ZoneQuery.SaveOrderPreset(master.id, preset.id, "Camp", gatherer.copy(courage = "CAREFUL", overrides = OrderNumbers(haulAtLoadPct = 50))))

      val following = playerBestias.findByIdOrNull(bestia.id)!!
      assertEquals(preset.id, following.orderPresetId)
      assertEquals(
        AiConfig(BestiaJob.GATHER, Courage.CAREFUL, overrides = OrderOverrides(eatBelowStaminaPct = 70, haulAtLoadPct = 50)),
        following.aiConfig,
        "the changed preset, with its own eat line on top",
      )
      val listed = assertIs<ZoneAnswer.OrderPresets>(ask(1L, ZoneQuery.OrderPresets(master.id)).answer)
      assertEquals(1, listed.presets.single { it.id == preset.id }.bestias)

      assertEquals(Status.INVALID, ask(1L, ZoneQuery.SaveOrderPreset(master.id, null, "Camp", gatherer)).status, "a name in use")
      assertEquals(Status.NOT_FOUND, ask(2L, ZoneQuery.OrderPresets(master.id)).status, "a stranger's")

      ask(1L, ZoneQuery.DeleteOrderPreset(master.id, preset.id))
      val unlinked = playerBestias.findByIdOrNull(bestia.id)!!
      assertEquals(null, unlinked.orderPresetId)
      assertEquals(Courage.CAREFUL, unlinked.aiConfig.courage, "it keeps the orders it had")
    } finally {
      ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, before.job.name, before.courage.name, before.fallbackJob?.name))
      (ask(1L, ZoneQuery.OrderPresets(master.id)).answer as ZoneAnswer.OrderPresets).presets.forEach {
        ask(1L, ZoneQuery.DeleteOrderPreset(master.id, it.id))
      }
    }
  }

  @Test
  fun `a bestia works a named area until the place is deleted, and a stranger's place is refused`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    val bestia = playerBestias.findAllByMasterId(master.id).first()
    val before = bestia.aiConfig

    val saved = assertIs<ZoneAnswer.BestiaPlaces>(
      ask(1L, ZoneQuery.SaveAreaPlace(master.id, null, "North field", 40.0, 80.0, radius = 500)).answer
    )
    val field = saved.places.single { it.name == "North field" }
    assertEquals(64, field.radius, "a radius past its limit is clamped")

    try {
      ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "GATHER", "STEADY", areaPlaceId = field.id))
      assertEquals(field.id, playerBestias.findByIdOrNull(bestia.id)!!.aiConfig.areaPlaceId)
      assertEquals(Status.NOT_FOUND, ask(2L, ZoneQuery.BestiaPlaces(master.id)).status)
      assertEquals(
        Status.NOT_FOUND,
        ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, "GATHER", "STEADY", areaPlaceId = field.id + 999)).status,
        "a place that is not the master's",
      )

      ask(1L, ZoneQuery.DeletePlace(master.id, field.id))

      assertEquals(null, playerBestias.findByIdOrNull(bestia.id)!!.aiConfig.areaPlaceId, "the orders forget the place")
    } finally {
      ask(1L, ZoneQuery.SetOrders(master.id, bestia.id, before.job.name, before.courage.name, before.fallbackJob?.name))
      ask(1L, ZoneQuery.DeletePlace(master.id, field.id))
    }
  }

  @Test
  fun `a master keeps, renames and forgets routes in the notebook, and a stranger touches none`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    val json = """{"name":"","waypoints":[{"east":100.0,"north":200.0},{"east":900.0,"north":950.0}]}"""

    val saved = assertIs<ZoneAnswer.NotebookWritten>(ask(1L, ZoneQuery.NotebookPut(master.id, ROUTES, null, json, null)).answer)
    assertTrue(saved.json!!.contains("\"customName\":false"), "an unnamed route is shown with its made name: ${saved.json}")

    try {
      val renamed = assertIs<ZoneAnswer.NotebookWritten>(
        ask(1L, ZoneQuery.NotebookPut(master.id, ROUTES, saved.key, json.replace("\"name\":\"\"", "\"name\":\"Ore run\""), saved.revision)).answer
      )
      assertEquals(saved.revision + 1, renamed.revision, "each write takes the next revision")
      assertTrue(renamed.json!!.contains("\"name\":\"Ore run\""))

      val stale = ask(1L, ZoneQuery.NotebookPut(master.id, ROUTES, saved.key, json, saved.revision))
      assertEquals(Status.INVALID, stale.status, "a write against the revision before the rename")
      assertEquals(NotebookCommands.STALE, stale.detail)

      assertEquals(Status.NOT_FOUND, ask(2L, ZoneQuery.NotebookPut(master.id, ROUTES, saved.key, json, null)).status)
      assertEquals(Status.NOT_FOUND, ask(2L, ZoneQuery.NotebookList(master.id, ROUTES)).status)
      assertEquals(Status.INVALID, ask(1L, ZoneQuery.NotebookPut(master.id, ROUTES, null, """{"waypoints":[]}""", null)).status)
    } finally {
      assertEquals(Status.OK, ask(1L, ZoneQuery.NotebookDelete(master.id, ROUTES, saved.key, null)).status)
      val left = assertIs<ZoneAnswer.Notebook>(ask(1L, ZoneQuery.NotebookList(master.id, ROUTES)).answer)
      assertTrue(left.entries.none { it.key == saved.key })
    }
  }

  @Test
  fun `a bestia is in the world with nobody playing, is sent off and stopped, and a stranger's never`() {
    val master = masters.findAllByAccountIdOrderBySlot(1L).first()
    val bestia = playerBestias.findAllByMasterId(master.id).first()

    val charted = chartService.inventoryCoverage(master.id)
    val order = ZoneQuery.SendOnJourney(master.id, bestia.id, listOf(somewhereDry(near = plane.pointOf(master.spawnPosition)) { charted.contains(it.east, it.north) }))

    assertEquals(Status.NOT_FOUND, ask(2L, order).status)

    val roster = assertIs<ZoneAnswer.Roster>(ask(1L, ZoneQuery.BestiaRoster(master.id)).answer)
    assertTrue(roster.bestias.single { it.id == bestia.id }.inWorld, "spawned at boot, its master never selected")

    // A stop set on the map has to be on the master's charts.
    val intoFog = ZoneQuery.SendOnJourney(master.id, bestia.id, listOf(somewhereDry { !charted.contains(it.east, it.north) }))
    val refused = ask(1L, intoFog)
    assertEquals(Status.INVALID, refused.status)
    assertEquals("JOURNEY_UNCHARTED", refused.detail)

    try {
      val sent = ask(1L, order)
      assertEquals(ZoneAnswer.Done, sent.answer, "${sent.status}: ${sent.detail}")
    } finally {
      assertEquals(ZoneAnswer.Done, ask(1L, ZoneQuery.StopJourney(master.id, bestia.id)).answer)
    }
  }

  @Test
  fun `the compendium lists what the master has seen, and the catalogue the habitat and weather`() {
    // A master of account 2 owns no bestias, so nothing else in the shared context writes to its book.
    val master = masters.findAllByAccountIdOrderBySlot(2L).first()
    try {
      compendium.recordSeen(master.id, BLOB)

      val book = ask(2L, ZoneQuery.Compendium(master.id)).answer
      assertIs<ZoneAnswer.CompendiumData>(book)
      assertEquals(listOf(BLOB), book.entries.map { it.speciesId })
      assertEquals(false, book.entries.single().caught)

      val catalog = assertIs<ZoneAnswer.CatalogData>(ask(2L, ZoneQuery.Catalog).answer)
      val blob = catalog.bestias.single { it.id == BLOB }
      assertTrue("GRASSLAND" in blob.habitat && blob.inCompendium)
      // blob.yml names no weight, so the SMALL default stands in for it.
      assertEquals("SMALL", blob.size)
      assertEquals(15, blob.weightKg)
      assertEquals(-4.0 to 26.0, blob.comfortMinCelsius to blob.comfortMaxCelsius)
      assertEquals(listOf("CLEAR"), catalog.bestias.single { it.identifier == "sunmane" }.weatherLikes)
    } finally {
      compendium.deleteAllOf(master.id)
    }
  }

  @Test
  fun `the map meta describes the pyramid`() {
    val meta = ask(1L, ZoneQuery.MapMeta).answer

    assertIs<ZoneAnswer.MapInfo>(meta)
    assertTrue(meta.maxLevel >= meta.minLevel)
  }

  @Test
  fun `a written text is served in its language, and in English while that one is missing`() {
    val textId = "ab".repeat(16)
    worldTexts.save(WorldText(WorldText.Key(textId, "en"), SUBJECT, body = "Here lies {name}.", state = WorldText.State.WRITTEN))

    val english = ask(1L, ZoneQuery.Text(textId, "de")).answer
    assertEquals(ZoneAnswer.Text(textId, "en", "Here lies {name}."), english)

    worldTexts.save(WorldText(WorldText.Key(textId, "de"), SUBJECT, body = "Hier ruht {name}.", state = WorldText.State.WRITTEN))

    val german = ask(1L, ZoneQuery.Text(textId, "de")).answer
    assertEquals(ZoneAnswer.Text(textId, "de", "Hier ruht {name}."), german)

    assertEquals(Status.NOT_FOUND, ask(1L, ZoneQuery.Text("cd".repeat(16), "en")).status)
    assertEquals(Status.INVALID, ask(1L, ZoneQuery.Text("../etc", "en")).status)
  }

  private fun ask(accountId: Long, query: ZoneQuery): BusReply {
    return dispatcher.handle(BusRequest("c", "r", Long.MAX_VALUE, accountId, idempotencyKey = null, query = query))
  }

  /**
   * Land nearest the middle of the world. A journey into deep water is refused before it starts, and the world's
   * rim is ocean - so is the fixture's spawn point at the origin, which is why the walk is not aimed there.
   */
  /** Dry land closest to [near] (the world's middle by default) that passes [also], on a grid of 250 m. */
  private fun somewhereDry(near: MapPoint? = null, also: (MapPoint) -> Boolean = { true }): MapPoint {
    val config = worldService.config
    val centre = near ?: MapPoint(config.widthMetres / 2, config.heightMetres / 2)
    val step = 250.0
    val reach = 16
    val candidates = (-reach..reach).flatMap { i ->
      (-reach..reach).map { j -> MapPoint(centre.east + i * step, centre.north + j * step) }
    }.filter { it.east in 0.0..config.widthMetres && it.north in 0.0..config.heightMetres }

    return candidates
      .sortedBy { abs(it.east - centre.east) + abs(it.north - centre.north) }
      .first { also(it) && !journeys.isAnyInWater(listOf(plane.positionAt(it))) }
  }

  private companion object {
    const val BLOB = 1L
    const val SUBJECT = "dispatcher-test:grave"
    const val ROUTES = RoutesCollection.ID
  }
}
