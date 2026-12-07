package net.bestia.zone.questgen

import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.HeirloomSeeds
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.ThreadSeeds
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Planning on the generated test world, which the boot already planned once. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class QuestPlanningTest {

  @Autowired
  private lateinit var planning: QuestPlanning

  @Autowired
  private lateinit var plans: StoredQuestPlanRepository

  @Autowired
  private lateinit var seeds: ThreadSeeds

  @Autowired
  private lateinit var heirlooms: HeirloomSeeds

  @Test
  fun `a seed is planned once, and a second run changes nothing`() {
    val before = plans.findAll().map { it.id to it.plan }

    val again = planning.planNewSeeds()

    assertTrue(again.planned.isEmpty(), "a restart planned ${again.planned.size} quests a second time")
    assertEquals(before, plans.findAll().map { it.id to it.plan })
  }

  @Test
  fun `every lost artifact has a plan or a reason why not`() {
    val planned = plans.findAll().map { it.plan.seed }.filter { it.kind == QuestSeed.Kind.LOST_RELIC }.toSet()
    val unplannable = planning.planNewSeeds().unplannable.filterKeys { it.kind == QuestSeed.Kind.LOST_RELIC }

    assertEquals(seeds.seeds().filter { it.kind == QuestSeed.Kind.LOST_RELIC }.toSet(), planned + unplannable.keys)
    assertTrue(unplannable.values.all { it.isNotEmpty() }, "a seed without a plan must say what the world is missing")
    println("QUEST CENSUS planned=${planned.size} unplannable=${unplannable.mapKeys { it.key.subject }}")
    plans.findAll().forEach { println("QUEST PLAN ${it.plan.seed.subject} ${it.plan.steps.map { s -> s.pattern }} score=${it.plan.score}") }
  }

  @Test
  fun `each family that lost a soldier has its own plan`() {
    val families = heirlooms.seeds()
    val planned = plans.findAll().filter { it.plan.seed.kind == QuestSeed.Kind.HEIRLOOM }

    assertTrue(families.isNotEmpty(), "no family in the test world lost anybody")
    assertEquals(families.map { it.identity }.toSet(), planned.map { it.plan.seed.identity }.toSet())
    assertEquals(planned.size, planned.map { it.plan.startsAt }.toSet().size, "two plans share one head of family")
  }

  @Test
  fun `every world boss at large has a race or a reason why not`() {
    val bosses = seeds.seeds().filter { it.kind == QuestSeed.Kind.SLAY_BOSS }.toSet()
    val planned = plans.findAll().map { it.plan.seed }.filter { it.kind == QuestSeed.Kind.SLAY_BOSS }.toSet()
    val unplannable = planning.planNewSeeds().unplannable.filterKeys { it.kind == QuestSeed.Kind.SLAY_BOSS }

    assertEquals(bosses, planned + unplannable.keys)
    println("BOSS RACES planned=${planned.map { it.subject }} unplannable=${unplannable.mapKeys { it.key.subject }}")
  }

  @Test
  fun `every open oath and every house without heir has a race or a reason why not`() {
    for (kind in listOf(QuestSeed.Kind.VENGEANCE, QuestSeed.Kind.HOUSE_CLAIM)) {
      val open = seeds.seeds().filter { it.kind == kind }.toSet()
      val planned = plans.findAll().map { it.plan }.filter { it.seed.kind == kind }
      val unplannable = planning.planNewSeeds().unplannable.filterKeys { it.kind == kind }

      assertEquals(open, planned.map { it.seed }.toSet() + unplannable.keys)
      println("$kind planned=${planned.map { it.steps.map { s -> s.pattern } }} unplannable=${unplannable.values}")
    }
  }
}
