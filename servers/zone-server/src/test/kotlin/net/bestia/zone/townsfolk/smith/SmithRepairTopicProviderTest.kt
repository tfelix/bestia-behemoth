package net.bestia.zone.townsfolk.smith

import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.bestia.worldgen.pop.Kinship
import net.bestia.worldgen.pop.Member
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import net.bestia.zone.townsfolk.domain.Occupation
import net.bestia.zone.townsfolk.smith.SmithRepairService.Outcome
import net.bestia.zone.townsfolk.smith.SmithRepairService.Quote
import net.bestia.zone.util.EntityId

class SmithRepairTopicProviderTest {

  private val world = testWorld()
  private val player = world.createEntity { }
  private val asker = Asker(ACCOUNT, player)

  private val worldView = mockk<WorldView> {
    every { modify<Any?>(any(), any()) } answers { secondArg<World.(EntityId) -> Any?>().invoke(world, firstArg()) }
  }

  private val repairs = mockk<SmithRepairService>()
  private val sut = SmithRepairTopicProvider(repairs, worldView)

  @Test
  fun `only a smith offers to mend gear`() {
    assertEquals(listOf("TALK_REPAIR_ASK"), sut.rootOptions(speaker(business = "blacksmith")).map { it.line.key })
    assertTrue(sut.rootOptions(speaker(business = "baker")).isEmpty())
  }

  @Test
  fun `the mend option carries the quoted total back to the smith`() {
    val smith = speaker(business = "blacksmith")
    every { repairs.quote(world, player, TOWN) } returns Quote(pieces = 2, total = 132)
    every { repairs.repair(world, player, TOWN, 132) } returns Outcome.Done(pieces = 2)

    val offer = sut.nodeFor(asker, smith, Topics.REPAIR + 1)!!
    val mend = offer.options.single()
    val done = sut.nodeFor(asker, smith, mend.topicId)!!

    assertEquals(OptionKind.ACTION, mend.kind)
    assertEquals(TextArg.Number(132), mend.line.args["price"])
    assertEquals("TALK_REPAIR_DONE", done.speech.key)
  }

  private fun speaker(business: String) = Speaker(
    entityId = 99L,
    identity = 42L,
    settlement = TOWN,
    household = 4,
    name = "Brann",
    occupation = Occupation(business, business, business, HourWindow(7, 18), HourWindow(22, 6)),
    business = business,
    member = Member(40, Kinship.HEAD),
    seed = 7L,
  )

  private companion object {
    const val ACCOUNT = 33L
    const val TOWN = 3
  }
}
