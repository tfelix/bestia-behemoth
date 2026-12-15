package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.CultFate
import net.bestia.worldgen.core.CultKind
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.core.World
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.chronicle.LivingThread
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.plan.BindSlot
import net.bestia.zone.questgen.plan.ForgottenGodBindings
import net.bestia.zone.questgen.plan.QuestLandmarks
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * No test world forgets a god, so one is forgotten by hand: a ruin's god, and a god whose cult's sanctuary was
 * stamped out. The test world's first stamped-out cult is made a god's cult for that.
 */
@ReadsLargeWorlds
class ForgottenShrineTest {

  private val real = GeneratedWorlds.of(GeneratedWorlds.SEEDS.first())
  private val wipedOut = real.world.chronicle.cults.first { it.fate == CultFate.WIPED_OUT && it.sanctuary >= 0 }
  private val chronicle = spyk(real.world.chronicle) {
    every { cults } returns real.world.chronicle.cults.map { if (it == wipedOut) it.copy(kind = CultKind.DEITY, deity = GOD) else it }
  }
  private val generated = mockk<GeneratedWorld> {
    every { world } returns mockk<World> {
      every { features } returns real.world.features
      every { this@mockk.chronicle } returns this@ForgottenShrineTest.chronicle
    }
    every { base } returns real.base
    every { config } returns real.config
  }
  private val worldService = mockk<WorldService> {
    every { this@mockk.generated } returns this@ForgottenShrineTest.generated
    every { config } returns real.config
  }

  private val positions = SettlementLoreService.settlementPositions(real)
  private val ruin = real.world.chronicle.settlements.first { it.isRuin && it.index in positions }.index
  private val sanctuary = Actor(ActorType.SITE, wipedOut.sanctuary)
  private val temples = mockk<TempleTowns> {
    every { centres } returns positions.filterKeys { real.world.chronicle.settlementStood(it, real.world.chronicle.presentYear) }
  }
  private val raised = mockk<RaisedIdols> { every { isRaised(any()) } returns false }

  @Test
  fun `the temple towns nearest a forgotten god's shrine ask for the shrine with the god's good`() {
    val threads = listOf(
      LivingThread(ThreadKind.FORGOTTEN_GOD, listOf(Actor(ActorType.DEITY, GOD), Actor(ActorType.SETTLEMENT, ruin))),
      LivingThread(ThreadKind.FORGOTTEN_GOD, listOf(Actor(ActorType.DEITY, GOD), sanctuary)),
    )
    val living = mockk<LivingChronicle> { every { openThreads() } returns threads }
    val items = mockk<ItemTemplateRegistry> { every { idOf(any()) } answers { if (firstArg<String>() == "cut_stone") STONE else GOOD } }

    val (atRuin, atSanctuary) = ForgottenGodSeeds(living, worldService, temples, items, QuestgenConfig()).seeds()

    assertEquals(QuestSeed.Kind.FORGOTTEN_GOD, atRuin.kind)
    assertEquals(Actor(ActorType.SETTLEMENT, ruin), atRuin.shrine)
    assertEquals(nearestTemplesTo(positions.getValue(ruin).x, positions.getValue(ruin).y), atRuin.others.drop(1).map { it.index })
    assertEquals(atRuin.others[1].index, atRuin.askingTown)
    assertEquals(listOf(STONE, GOOD), atRuin.materials.map { it.itemId })
    assertEquals(sanctuary, atSanctuary.shrine)
  }

  @Test
  fun `a god's idol lies fallen where its cult was stamped out, until it is raised`() {
    val furnishings = TempleFurnishings(worldService, mockk(), mockk(), PropKindRegistry().also { it.load() }, raised, mockk())

    assertEquals(StaticEntityKind.FALLEN_IDOL, furnishings.idolOf(sanctuary)?.kind)

    every { raised.isRaised(sanctuary) } returns true
    assertEquals(StaticEntityKind.TEMPLE_IDOL, furnishings.idolOf(sanctuary)?.kind)
  }

  @Test
  fun `the stone and the god's good are laid down at the shrine, for the town that asks`() {
    val seed = QuestSeed(
      QuestSeed.Kind.FORGOTTEN_GOD, Actor(ActorType.DEITY, GOD), listOf(sanctuary) + (1..3).map { Actor(ActorType.SETTLEMENT, it) },
      QuestSeed.Uniqueness.SHARED, materials = listOf(QuestSeed.Need(STONE, 20), QuestSeed.Need(GOOD, 20)),
    )
    val bindings = ForgottenGodBindings(worldService, QuestLandmarks(worldService), QuestgenConfig())

    val stone = bindings.bindings(BindSlot.IDOL_STONE, seed).single()

    assertEquals(WorldTarget.settlement(1), stone.target, "the request hangs on the asking town's board")
    assertEquals(chronicle.sites[wipedOut.sanctuary].position, stone.at)
    assertEquals(STONE to 20, stone.itemId to stone.amount)
    assertEquals(GOOD, bindings.bindings(BindSlot.IDOL_GOODS, seed).single().itemId)
    assertTrue("god" in bindings.argsOf(seed))
  }

  private fun nearestTemplesTo(x: Double, y: Double): List<Int> {
    return temples.centres.entries.sortedBy { (_, at) -> hypot(at.x - x, at.y - y) }.take(3).map { it.key }
  }

  private companion object {
    const val GOD = 0
    const val STONE = 41L
    const val GOOD = 30L
  }
}
