package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import io.mockk.every
import io.mockk.mockk
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.townsfolk.knowledge.PatronGods
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test

@ReadsLargeWorlds
class IdolSeedsTest {

  private val generated = GeneratedWorlds.of(GeneratedWorlds.SEEDS.first())
  private val chronicle = generated.world.chronicle
  private val positions = SettlementLoreService.settlementPositions(generated)

  private val worldService = mockk<WorldService> { every { this@mockk.generated } returns this@IdolSeedsTest.generated }
  private val patrons = mockk<TownPatrons> {
    every { of(any()) } answers {
      val town = firstArg<Int>()
      val deity = PatronGods.of(chronicle, town)
      chronicle.deities.getOrNull(deity)?.let { TownPatron(town, deity, it.domain, null) }
    }
  }
  private val temples = mockk<TempleTowns> {
    every { centres } returns positions.filterKeys { chronicle.settlementStood(it, chronicle.presentYear) }
  }
  private var raisedRuins = emptySet<Int>()
  private val raised = mockk<RaisedIdols> { every { isRaised(any()) } answers { firstArg<Actor>().index in raisedRuins } }
  private val items = mockk<ItemTemplateRegistry> { every { idOf(any()) } returns GOOD }
  private val seeds = IdolSeeds(worldService, patrons, temples, raised, items, QuestgenConfig())

  @Test
  fun `the nearest town that keeps the ruin's god asks for its idol`() {
    val found = seeds.seeds()
    assertTrue(found.isNotEmpty(), "this world has ruins whose god a town still keeps")

    found.forEach { seed ->
      val ruin = seed.subject.index
      val asking = seed.askingTown!!
      val god = patrons.of(ruin)!!.deity
      assertTrue(chronicle.settlements[ruin].isRuin)
      assertEquals(god, patrons.of(asking)!!.deity)
      val nearest = temples.centres.filterKeys { patrons.of(it)?.deity == god }.minBy { distance(ruin, it.key) }.key
      assertEquals(nearest, asking)
      assertEquals(listOf(20, 20), seed.materials.map { it.amount })
      assertEquals(QuestSeed.Uniqueness.SHARED, seed.uniqueness)
    }
  }

  @Test
  fun `a raised idol asks for nothing`() {
    val first = seeds.seeds().first().subject.index
    raisedRuins = setOf(first)

    assertTrue(seeds.seeds().none { it.subject.index == first })
  }

  private fun distance(a: Int, b: Int): Double {
    val from = positions.getValue(a)
    val to = positions.getValue(b)

    return hypot(to.x - from.x, to.y - from.y)
  }

  private companion object {
    const val GOOD = 30L
  }
}
