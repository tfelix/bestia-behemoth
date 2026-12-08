package net.bestia.zone.questgen

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.questgen.plan.BindSlot
import net.bestia.zone.questgen.plan.Binding
import net.bestia.zone.questgen.plan.QuestCatalogue
import net.bestia.zone.worldboss.BossBanes
import net.bestia.zone.worldboss.SealRites
import net.bestia.zone.questgen.plan.QuestPlanner
import net.bestia.zone.questgen.plan.QuestWorld
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.rumour.RumourKind
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The planner on a world made by hand: one lost blade, and whatever each test leaves of the things around it. */
class QuestPlannerTest {

  private val world = HandMadeWorld()
  private val planner = QuestPlanner(QuestCatalogue().apply { load() }, world)

  @Test
  fun `a world with everything gives the long chain, a choice, and the way home after it`() {
    val plan = assertNotNull(planner.plan(BLADE).plan)

    assertEquals(listOf("hear_legend", "read_epitaph", "dig_relic", "decide", "return_relic"), plan.steps.map { it.pattern })
    assertEquals(listOf(0, 1, 2, 3, 4), plan.steps.map { it.objective.stage })
    assertEquals(NEAR_TELLER, plan.startsAt)
    assertEquals(listOf("keep", "return"), plan.steps[3].objective.choices.map { it.id })
    assertEquals("return", plan.steps[4].objective.afterChoice)
    assertEquals(RELIC_ITEM, plan.steps[4].objective.itemId)
    assertEquals(TextArg.Name("Ashbrand"), plan.title.args["artifact"])
    assertEquals(TextArg.Name("Orwen"), plan.steps[1].objective.text!!.args["keeper"])
  }

  @Test
  fun `the quest core takes every plan as it is`() {
    val plan = assertNotNull(planner.plan(BLADE).plan)

    QuestDraft(QuestOrigin.BLACKBOARD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `without the keeper's grave the legend alone leads to the dig`() {
    world.remove(BindSlot.KEEPER_GRAVE)

    val plan = assertNotNull(planner.plan(BLADE).plan)

    assertEquals(listOf("hear_legend", "dig_relic", "decide", "return_relic"), plan.steps.map { it.pattern })
  }

  @Test
  fun `without a standing home temple nothing is decided`() {
    world.remove(BindSlot.HOME_TEMPLE)

    val plan = assertNotNull(planner.plan(BLADE).plan)

    assertEquals(ObjectiveKind.EXAMINE, plan.steps.last().objective.kind)
    assertEquals("dig_relic", plan.steps.last().pattern)
  }

  @Test
  fun `no payoff or nobody to start with is no quest, and the planner says what is missing`() {
    world.remove(BindSlot.RELIC_CACHE)
    val noCache = planner.plan(BLADE)
    assertNull(noCache.plan)
    assertEquals(setOf(BindSlot.RELIC_CACHE), noCache.missing)

    val nobodyTells = HandMadeWorld().apply { remove(BindSlot.LEGEND_TELLER) }
    assertEquals(setOf(BindSlot.LEGEND_TELLER), QuestPlanner(QuestCatalogue().apply { load() }, nobodyTells).plan(BLADE).missing)
  }

  @Test
  fun `where no legend is told, a house that remembers the loss starts the quest`() {
    world.remove(BindSlot.LEGEND_TELLER)
    world.remove(BindSlot.KEEPER_GRAVE)
    world.add(BindSlot.LOSS_WITNESS, Binding(WITNESS, Vec2d(2_000.0, 0.0), teaches = listOf(FactRef.event(30))))

    val plan = assertNotNull(planner.plan(BLADE).plan)

    assertEquals(listOf("hear_of_loss", "dig_relic"), plan.steps.map { it.pattern }.take(2))
    assertEquals(WITNESS, plan.startsAt)
  }

  @Test
  fun `a teller another plan already uses is passed over for the next one`() {
    val plan = assertNotNull(planner.plan(BLADE, taken = setOf(NEAR_TELLER)).plan)

    assertEquals(FAR_TELLER, plan.startsAt)
  }

  @Test
  fun `a town that lacks a good asks all comers for it in one shared step`() {
    world.add(
      BindSlot.TOWN_NEED,
      Binding(WorldTarget.settlement(6), Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale")), itemId = IRON_ORE, amount = 40),
    )
    val shortage = QuestSeed(
      QuestSeed.Kind.TOWN_SHORTAGE, Actor(ActorType.SETTLEMENT, 6), uniqueness = QuestSeed.Uniqueness.SHARED,
      need = QuestSeed.Need(IRON_ORE, 40),
    )

    val plan = assertNotNull(planner.plan(shortage).plan)

    val deliver = plan.steps.single().objective
    assertEquals(ObjectiveKind.DELIVER_ITEM to ObjectiveScope.SHARED, deliver.kind to deliver.scope)
    assertEquals(IRON_ORE to 40, deliver.itemId to deliver.required)
    assertNull(deliver.text, "the client words a delivery from its item")
    assertEquals(WorldTarget.settlement(6), plan.startsAt)
    QuestDraft(QuestOrigin.TOWN, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `a fallen idol asks all comers for stone first and then its god's good, laid down at the ruin`() {
    val ruin = WorldTarget.settlement(9)
    world.add(BindSlot.IDOL_STONE, Binding(ruin, Vec2d(0.0, 0.0), mapOf("ruin" to TextArg.Name("Old Hale")), itemId = STONE, amount = 20))
    world.add(BindSlot.IDOL_GOODS, Binding(ruin, Vec2d(0.0, 0.0), mapOf("ruin" to TextArg.Name("Old Hale")), itemId = IRON_ORE, amount = 20))
    val idol = QuestSeed(
      QuestSeed.Kind.IDOL_RESTORE, Actor(ActorType.SETTLEMENT, 9), others = listOf(Actor(ActorType.SETTLEMENT, 6)),
      uniqueness = QuestSeed.Uniqueness.SHARED,
      materials = listOf(QuestSeed.Need(STONE, 20), QuestSeed.Need(IRON_ORE, 20)),
    )

    val plan = assertNotNull(planner.plan(idol).plan)

    assertEquals(listOf(STONE to 20, IRON_ORE to 20), plan.steps.map { it.objective.itemId to it.objective.required })
    assertEquals(setOf(ObjectiveScope.SHARED), plan.steps.map { it.objective.scope }.toSet())
    assertEquals(setOf(0), plan.steps.map { it.objective.stage }.toSet(), "shared counters count at once")
    QuestDraft(QuestOrigin.TOWN, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
    assertEquals(ruin, plan.startsAt)
    assertEquals(6, plan.seed.askingTown)
  }

  @Test
  fun `a forgotten god's shrine is raised by all comers, then each of the three nearest temples takes its good`() {
    val asking = WorldTarget.settlement(6)
    world.add(BindSlot.IDOL_STONE, Binding(asking, Vec2d(0.0, 0.0), itemId = STONE, amount = 20))
    world.add(BindSlot.IDOL_GOODS, Binding(asking, Vec2d(0.0, 0.0), itemId = IRON_ORE, amount = 20))
    world.add(BindSlot.NEAREST_GOD_TEMPLE, Binding(WorldTarget.idol(6), Vec2d(300.0, 0.0), itemId = IRON_ORE, amount = 10))
    world.add(BindSlot.SECOND_GOD_TEMPLE, Binding(WorldTarget.idol(7), Vec2d(500.0, 0.0), itemId = IRON_ORE, amount = 10))
    world.add(BindSlot.THIRD_GOD_TEMPLE, Binding(WorldTarget.idol(8), Vec2d(700.0, 0.0), itemId = IRON_ORE, amount = 10))
    val god = QuestSeed(
      QuestSeed.Kind.FORGOTTEN_GOD, Actor(ActorType.DEITY, 2), others = listOf(Actor(ActorType.SITE, 4)) + (6..8).map { Actor(ActorType.SETTLEMENT, it) },
      uniqueness = QuestSeed.Uniqueness.SHARED,
      materials = listOf(QuestSeed.Need(STONE, 20), QuestSeed.Need(IRON_ORE, 20)),
    )

    val plan = assertNotNull(planner.plan(god).plan)

    assertEquals(listOf("raise_idol_stone", "raise_idol_goods", "offer_god_nearest", "offer_god_second", "offer_god_third"), plan.steps.map { it.pattern })
    assertEquals(setOf(ObjectiveScope.SHARED), plan.steps.map { it.objective.scope }.toSet())
    QuestDraft(QuestOrigin.TOWN, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
    assertEquals(asking, plan.startsAt, "the nearest town posts it on its board")
  }

  @Test
  fun `news is heard in the town that has it and told in the town that has not`() {
    val teller = WorldTarget.townsfolk(40)
    world.add(BindSlot.NEWS_TELLER, Binding(teller, Vec2d(0.0, 0.0), mapOf("from" to TextArg.Name("Hale"))))
    world.add(BindSlot.NEWS_LISTENER, Binding(WorldTarget.settlement(6), Vec2d(9_000.0, 0.0), mapOf("to" to TextArg.Name("Dunmere"))))
    val news = QuestSeed(
      QuestSeed.Kind.NEWS, Actor(ActorType.SETTLEMENT, 6), others = listOf(Actor(ActorType.SETTLEMENT, 4)),
      uniqueness = QuestSeed.Uniqueness.PERSONAL, news = QuestSeed.News(12, RumourKind.TOWN_FELL),
    )

    val plan = assertNotNull(planner.plan(news).plan)

    assertEquals(listOf("hear_news", "tell_news"), plan.steps.map { it.pattern })
    assertEquals(teller, plan.startsAt)
    assertEquals(WorldTarget.settlement(6), plan.steps[1].objective.target)
    assertEquals(TextArg.Name("Dunmere"), plan.title.args["to"])
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `a family asks for its heirloom, a master finds it with the fallen and brings it back`() {
    val head = WorldTarget.townsfolk(41)
    val remains = WorldTarget.remains(5, 2)
    world.add(BindSlot.FAMILY_HEAD, Binding(head, Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale")), itemId = LOCKET))
    world.add(BindSlot.FALLEN_REMAINS, Binding(remains, Vec2d(2_500.0, 0.0), mapOf("near" to TextArg.Name("Hale"))))
    val heirloom = QuestSeed(
      QuestSeed.Kind.HEIRLOOM, Actor(ActorType.SETTLEMENT, 6), others = listOf(Actor(ActorType.SITE, 5)),
      uniqueness = QuestSeed.Uniqueness.PERSONAL, fallen = QuestSeed.Fallen(5, 2),
    )

    val plan = assertNotNull(planner.plan(heirloom).plan)

    assertEquals(listOf("hear_family", "find_heirloom", "return_heirloom"), plan.steps.map { it.pattern })
    assertEquals(head, plan.startsAt)
    assertEquals(remains, plan.steps[1].objective.target)
    assertEquals(head to LOCKET, plan.steps[2].objective.target to plan.steps[2].objective.itemId)
    assertEquals(25, plan.suggestedLevel, "as hard as the field he fell on")
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `a cracking seal sends a master to hear how it was bound, to the binder's grave, and to the seal`() {
    val teller = WorldTarget.townsfolk(42)
    world.add(BindSlot.SEAL_TELLER, Binding(teller, Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale"))))
    world.add(BindSlot.HERO_GRAVE, Binding(WorldTarget.grave(9), Vec2d(500.0, 0.0), teaches = listOf(SealRites.riteOf(2))))
    world.add(BindSlot.CRACKING_SEAL, Binding(WorldTarget.seal(2), Vec2d(4_000.0, 0.0)))
    val seal = QuestSeed(QuestSeed.Kind.SEAL_CRACKING, Actor(ActorType.MONSTER, 2), uniqueness = QuestSeed.Uniqueness.PERSONAL)

    val plan = assertNotNull(planner.plan(seal).plan)

    assertEquals(listOf("hear_seal", "read_hero_grave", "bind_seal"), plan.steps.map { it.pattern })
    assertEquals(teller, plan.startsAt)
    assertEquals(listOf(SealRites.riteOf(2)), plan.steps[1].teaches)
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `without the binder's grave the tale alone leads to the seal`() {
    world.add(BindSlot.SEAL_TELLER, Binding(WorldTarget.townsfolk(42), Vec2d(0.0, 0.0), teaches = listOf(SealRites.riteOf(2))))
    world.add(BindSlot.CRACKING_SEAL, Binding(WorldTarget.seal(2), Vec2d(4_000.0, 0.0)))
    val seal = QuestSeed(QuestSeed.Kind.SEAL_CRACKING, Actor(ActorType.MONSTER, 2), uniqueness = QuestSeed.Uniqueness.PERSONAL)

    assertEquals(listOf("hear_seal", "bind_seal"), assertNotNull(planner.plan(seal).plan).steps.map { it.pattern })
  }

  @Test
  fun `a boss at large is a race to hear of it, learn its bane at a grave, and bring it down`() {
    world.add(BindSlot.BOSS_TELLER, Binding(WorldTarget.townsfolk(42), Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale"))))
    world.add(BindSlot.HERO_GRAVE, Binding(WorldTarget.grave(9), Vec2d(500.0, 0.0), teaches = listOf(BossBanes.baneOf(2))))
    world.add(BindSlot.WORLD_BOSS, Binding(WorldTarget.lair(77), Vec2d(6_000.0, 0.0), speciesId = WYRM_SPECIES))
    val boss = QuestSeed(QuestSeed.Kind.SLAY_BOSS, Actor(ActorType.MONSTER, 2), uniqueness = QuestSeed.Uniqueness.UNIQUE)

    val plan = assertNotNull(planner.plan(boss).plan)

    assertEquals(listOf("hear_boss", "read_bane_grave", "slay_boss"), plan.steps.map { it.pattern })
    val kill = plan.steps.last().objective
    assertEquals(ObjectiveKind.KILL to WYRM_SPECIES, kill.kind to kill.speciesId)
    assertEquals(60, plan.suggestedLevel, "as hard as the lair")
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `an oath is heard of, the fallen's grave names the slayer, then avenged on the field or let go at both graves`() {
    addOath()

    val plan = assertNotNull(planner.plan(OATH).plan)

    assertEquals(
      listOf("hear_oath", "read_slain_grave", "decide", "slay_shade", "offer_slain_grave", "offer_slayer_grave"),
      plan.steps.map { it.pattern },
    )
    assertEquals(listOf(0, 1, 2, 3, 3, 3), plan.steps.map { it.objective.stage }, "both graves at once")
    assertEquals(listOf("avenge", "forgive", "forgive"), plan.steps.drop(3).map { it.objective.afterChoice })
    assertEquals(BREAD to 1, plan.steps[4].objective.itemId to plan.steps[4].objective.required)
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `an oath with no slayer's grave to forgive at is no quest, as the choice is its payoff`() {
    addOath()
    world.remove(BindSlot.SLAYER_OFFERING)

    val outcome = planner.plan(OATH)

    assertNull(outcome.plan)
    assertEquals(setOf(BindSlot.SLAYER_OFFERING), outcome.missing)
  }

  @Test
  fun `a guild hears of an old house, rubs its founder's tomb, has the rubbing blessed and lays it back`() {
    addHouse()

    val plan = assertNotNull(planner.plan(HOUSE).plan)

    assertEquals(
      listOf("hear_house", "see_house_heirloom", "rub_founder_tomb", "bless_rubbing", "claim_house"),
      plan.steps.map { it.pattern },
      "the heirloom teaches more of the house, so it is part of the way",
    )
    assertTrue(plan.steps.all { it.objective.scope == ObjectiveScope.GUILD })
    assertEquals(RUBBING to WorldTarget.grave(9), plan.steps.last().objective.itemId to plan.steps.last().objective.target)
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  @Test
  fun `a house with no heirloom left is claimed without one`() {
    addHouse()
    world.remove(BindSlot.HOUSE_HEIRLOOM)

    val plan = assertNotNull(planner.plan(HOUSE).plan)

    assertEquals(listOf("hear_house", "rub_founder_tomb", "bless_rubbing", "claim_house"), plan.steps.map { it.pattern })
  }

  @Test
  fun `the faithful of a hunted cult are found by its sign, then sheltered or given away`() {
    addCult()

    val plan = assertNotNull(planner.plan(CULT).plan)

    assertEquals(
      listOf("hear_cult", "find_cult_sign", "meet_faithful", "decide", "shelter_faithful", "expose_cult"),
      plan.steps.map { it.pattern },
    )
    assertEquals(listOf("shelter", "expose"), plan.steps.drop(4).map { it.objective.afterChoice })
    assertEquals(WorldTarget.townsfolk(43), plan.steps[4].objective.target, "the sheltered family hears it from the master")
    QuestDraft(QuestOrigin.WORLD, plan.title, plan.suggestedLevel, Instant.MAX, plan.steps.map { it.objective }, rewards = emptyList())
  }

  private fun addCult() {
    world.add(BindSlot.CULT_TELLER, Binding(WorldTarget.townsfolk(42), Vec2d(0.0, 0.0)))
    world.add(BindSlot.CULT_SANCTUARY, Binding(WorldTarget.sanctuary(2), Vec2d(500.0, 0.0), teaches = listOf(FactRef(FactRef.Subject.CULT, 2, FactRef.Aspect.TALE))))
    world.add(BindSlot.CULT_FAITHFUL, Binding(WorldTarget.townsfolk(43), Vec2d(700.0, 0.0)))
    world.add(BindSlot.CULT_ACCUSER, Binding(WorldTarget.townsfolk(44), Vec2d(900.0, 0.0)))
  }

  private fun addHouse() {
    val founderName = FactRef(FactRef.Subject.FIGURE, 9, FactRef.Aspect.NAME)
    world.add(BindSlot.HOUSE_TELLER, Binding(WorldTarget.townsfolk(42), Vec2d(0.0, 0.0), teaches = listOf(FactRef(FactRef.Subject.FIGURE, 6, FactRef.Aspect.FATE))))
    world.add(BindSlot.HOUSE_HEIRLOOM, Binding(WorldTarget.remains(3, 0), Vec2d(400.0, 0.0), teaches = listOf(founderName)))
    world.add(BindSlot.FOUNDER_TOMB, Binding(WorldTarget.grave(9), Vec2d(600.0, 0.0), teaches = listOf(founderName)))
    world.add(BindSlot.SEAT_IDOL, Binding(WorldTarget.idol(2), Vec2d(800.0, 0.0)))
    world.add(BindSlot.FOUNDER_RUBBING, Binding(WorldTarget.grave(9), Vec2d(600.0, 0.0), itemId = RUBBING))
  }

  private fun addOath() {
    world.add(BindSlot.OATH_TELLER, Binding(WorldTarget.townsfolk(42), Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale"))))
    world.add(BindSlot.SLAIN_GRAVE, Binding(WorldTarget.grave(5), Vec2d(300.0, 0.0)))
    world.add(BindSlot.SLAYER_SHADE, Binding(WorldTarget.townsfolk(99), Vec2d(2_000.0, 0.0), speciesId = WYRM_SPECIES))
    world.add(BindSlot.SLAIN_OFFERING, Binding(WorldTarget.grave(5), Vec2d(300.0, 0.0), itemId = BREAD))
    world.add(BindSlot.SLAYER_OFFERING, Binding(WorldTarget.grave(6), Vec2d(900.0, 0.0), itemId = BREAD))
  }

  @Test
  fun `a quest is as hard as the wildest place it leads to, not as its prize`() {
    val plan = assertNotNull(planner.plan(BLADE).plan)

    assertEquals(50, plan.suggestedLevel, "the home temple at 5 km lies furthest east")
  }

  @Test
  fun `a quest in safe country still asks for level 1`() {
    world.add(
      BindSlot.TOWN_NEED,
      Binding(WorldTarget.settlement(6), Vec2d(0.0, 0.0), mapOf("town" to TextArg.Name("Hale")), itemId = IRON_ORE, amount = 40),
    )
    val shortage = QuestSeed(
      QuestSeed.Kind.TOWN_SHORTAGE, Actor(ActorType.SETTLEMENT, 6), uniqueness = QuestSeed.Uniqueness.SHARED,
      need = QuestSeed.Need(IRON_ORE, 40),
    )

    assertEquals(1, assertNotNull(planner.plan(shortage).plan).suggestedLevel)
  }

  @Test
  fun `the same world gives the same plan`() {
    assertEquals(planner.plan(BLADE).plan, planner.plan(BLADE).plan)
  }

  private class HandMadeWorld : QuestWorld {

    private val things = mutableMapOf(
      BindSlot.LEGEND_TELLER to listOf(
        Binding(NEAR_TELLER, Vec2d(1_000.0, 0.0), mapOf("town" to TextArg.Name("Hale"))),
        Binding(FAR_TELLER, Vec2d(9_000.0, 0.0), mapOf("town" to TextArg.Name("Dunmere"))),
      ),
      BindSlot.KEEPER_GRAVE to listOf(
        Binding(
          WorldTarget.grave(7), Vec2d(1_200.0, 0.0), mapOf("keeper" to TextArg.Name("Orwen")),
          teaches = listOf(FactRef(FactRef.Subject.FIGURE, 7, FactRef.Aspect.NAME)),
        ),
      ),
      BindSlot.RELIC_CACHE to listOf(Binding(WorldTarget.cache(55), Vec2d(3_000.0, 0.0))),
      BindSlot.HOME_TEMPLE to listOf(Binding(WorldTarget.settlement(2), Vec2d(5_000.0, 0.0), itemId = RELIC_ITEM)),
    )

    fun remove(slot: BindSlot) {
      things.remove(slot)
    }

    fun add(slot: BindSlot, binding: Binding) {
      things[slot] = listOf(binding)
    }

    override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
      return things[slot].orEmpty()
    }

    override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
      return mapOf("artifact" to TextArg.Name("Ashbrand"))
    }

    /** Wilder the further east, so each test can tell which place set the level. */
    override fun levelAt(at: Vec2d): Int {
      return (at.x / METRES_PER_LEVEL).toInt()
    }
  }

  private companion object {
    const val RELIC_ITEM = 900L
    const val METRES_PER_LEVEL = 100.0
    const val IRON_ORE = 8L
    const val STONE = 41L
    const val LOCKET = 823L
    const val WYRM_SPECIES = 70L
    const val BREAD = 46L
    const val RUBBING = 839L
    val CULT = QuestSeed(QuestSeed.Kind.CULT, Actor(ActorType.CULT, 2), listOf(Actor(ActorType.CIV, 1)), QuestSeed.Uniqueness.UNIQUE)
    val HOUSE = QuestSeed(
      QuestSeed.Kind.HOUSE_CLAIM, Actor(ActorType.FIGURE, 6), listOf(Actor(ActorType.CIV, 1)), QuestSeed.Uniqueness.UNIQUE,
    )
    val OATH = QuestSeed(
      QuestSeed.Kind.VENGEANCE, Actor(ActorType.FIGURE, 4), listOf(Actor(ActorType.FIGURE, 5)), QuestSeed.Uniqueness.UNIQUE,
    )
    val BLADE = QuestSeed(QuestSeed.Kind.LOST_RELIC, Actor(ActorType.ARTIFACT, 3), uniqueness = QuestSeed.Uniqueness.UNIQUE)
    val NEAR_TELLER = WorldTarget.townsfolk(1)
    val FAR_TELLER = WorldTarget.townsfolk(2)
    val WITNESS = WorldTarget.townsfolk(3)
  }
}
