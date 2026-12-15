package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.questgen.cult.CultFates
import net.bestia.zone.questgen.cult.CultShop
import net.bestia.zone.questgen.cult.CultSigns
import net.bestia.zone.questgen.cult.FaithfulTopicProvider
import net.bestia.zone.questgen.cult.HiddenFaithful
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaithfulTopicProviderTest {

  private val ecs = testWorld()
  private val knower = ecs.createEntity { add(it, KnownFacts(setOf(CultSigns.signOf(CULT)))) }
  private val stranger = ecs.createEntity { add(it, KnownFacts()) }
  private val world = mockk<WorldView> { every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(ecs) } }
  private val faithful = mockk<HiddenFaithful> {
    every { cultOf(any(), any()) } returns null
    every { cultOf(TOWN, HOUSEHOLD) } returns CULT
  }
  private val fates = mockk<CultFates> { every { of(CULT) } returns null }
  private val masters = mockk<MasterEntityResolver> { every { masterEntityOf(any(), any()) } answers { secondArg() } }
  private val worldService = mockk<WorldService> { every { generated.world.chronicle.cults } returns emptyList() }

  private val shop = mockk<CultShop> { every { isOpen(CULT) } returns false }

  private val provider = FaithfulTopicProvider(faithful, fates, masters, world, worldService, shop)

  private val family = mockk<Speaker> {
    every { settlement } returns TOWN
    every { household } returns HOUSEHOLD
  }

  @Test
  fun `a family of the hidden faith opens up to a master who shows its sign`() {
    assertEquals(1, provider.rootOptions(family, Asker(ACCOUNT, knower)).size)
    assertNotNull(provider.nodeFor(Asker(ACCOUNT, knower), family, provider.rootOptions(family, Asker(ACCOUNT, knower)).single().topicId))
  }

  @Test
  fun `a master without the sign hears nothing of it`() {
    assertTrue(provider.rootOptions(family, Asker(ACCOUNT, stranger)).isEmpty())
    assertTrue(provider.rootOptions(family, null).isEmpty())
  }

  @Test
  fun `nobody is left to open up once the cult is wiped out`() {
    every { fates.of(CULT) } returns CultFates.Fate.WIPED_OUT

    assertNull(provider.hiddenCultOf(Asker(ACCOUNT, knower), family))
  }

  private companion object {
    const val ACCOUNT = 8L
    const val TOWN = 3
    const val HOUSEHOLD = 12
    const val CULT = 4
  }
}
