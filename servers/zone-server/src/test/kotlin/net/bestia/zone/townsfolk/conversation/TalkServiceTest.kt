package net.bestia.zone.townsfolk.conversation

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.pop.Kinship
import net.bestia.worldgen.pop.Member
import net.bestia.zone.ai.ecs.Listening
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.economy.shop.Counter
import net.bestia.zone.economy.shop.MerchantStock
import net.bestia.zone.economy.shop.ShopCounter
import net.bestia.zone.economy.shop.ShopHours
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.domain.Occupation
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Talking to a merchant at work is asking for their counter; anybody else gets a conversation. */
class TalkServiceTest {

  private val world = testWorld()
  private val speakers = mockk<SpeakerResolver>()
  private val conversation = mockk<ConversationService>()
  private val merchants = mockk<MerchantStock>()
  private val shops = mockk<ShopCounter>()
  private val out = mockk<OutMessageProcessor>(relaxed = true)

  private val reception = mockk<HonorReception> { every { coldShoulder(any(), any(), any()) } returns null }
  private val postOffice = mockk<ServiceCounter> { every { serve(any(), any()) } returns false }
  private val sut =
    TalkService(speakers, conversation, merchants, shops, worldViewOf(world), out, reception, listOf(postOffice))

  private val player = world.createEntity { id -> add(id, Position(0, 0, 0)) }
  private val merchant = world.createEntity { id -> add(id, Position(2, 0, 0)) }
  private val speaker = Speaker(
    entityId = merchant,
    identity = 42L,
    settlement = 3,
    household = 4,
    name = "Mira",
    occupation = Occupation("shopkeeper", "shopkeeper", "general_store", HourWindow(7, 19), HourWindow(22, 6)),
    business = "general_store",
    member = Member(40, Kinship.HEAD),
    seed = 7L,
  )
  private val counter = Counter(merchant, "Mira", setOf("bread"), ShopHours.ALWAYS_OPEN)
  private val greeting = ConversationNode(TextRef("TALK_GREETING_SHOPKEEPER_1"), emptyList())

  init {
    every { speakers.of(merchant) } returns speaker
    every { merchants.counterOf(merchant, any()) } returns counter
    every { conversation.open(speaker, any()) } returns greeting
    every { conversation.nodeFor(any(), speaker, Topics.ROOT) } returns greeting
  }

  @Test
  fun `a merchant at work opens their counter instead of a conversation`() {
    every { shops.isOpen(counter) } returns true
    every { shops.open(ACCOUNT, player, counter) } returns null

    sut.open(ACCOUNT, player, merchant)

    verify { shops.open(ACCOUNT, player, counter) }
    verify(exactly = 0) { out.sendToPlayer(ACCOUNT, ConversationSMSG(merchant, "Mira", greeting)) }
  }

  @Test
  fun `a merchant off shift is talked to`() {
    every { shops.isOpen(counter) } returns false

    sut.open(ACCOUNT, player, merchant)

    verify(exactly = 0) { shops.open(any(), any(), any()) }
    verify { out.sendToPlayer(ACCOUNT, ConversationSMSG(merchant, "Mira", greeting)) }
  }

  @Test
  fun `a postmaster at work opens the post office instead of a conversation`() {
    every { merchants.counterOf(merchant, any()) } returns null
    every { postOffice.serve(ACCOUNT, speaker) } returns true

    sut.open(ACCOUNT, player, merchant)

    verify(exactly = 0) { out.sendToPlayer(ACCOUNT, ConversationSMSG(merchant, "Mira", greeting)) }
  }

  @Test
  fun `asking for the conversation root talks even to a merchant at work`() {
    every { shops.isOpen(counter) } returns true

    sut.choose(ACCOUNT, player, merchant, Topics.ROOT)

    verify(exactly = 0) { shops.open(any(), any(), any()) }
    verify { out.sendToPlayer(ACCOUNT, ConversationSMSG(merchant, "Mira", greeting)) }
  }

  @Test
  fun `a written character answers for itself, but only in reach`() {
    val far = world.createEntity { id -> add(id, Position(500, 0, 0)) }
    val written = mockk<WrittenSpeakers>(relaxed = true) { every { knows(any()) } returns true }
    val talk = TalkService(
      speakers, conversation, merchants, shops, worldViewOf(world), out, reception, listOf(postOffice),
      written = listOf(written),
    )

    talk.open(ACCOUNT, player, merchant)
    talk.choose(ACCOUNT, player, merchant, 12)
    talk.open(ACCOUNT, player, far)

    verify(exactly = 1) { written.answer(ACCOUNT, merchant, Topics.ROOT) }
    verify(exactly = 1) { written.answer(ACCOUNT, merchant, 12) }
    verify(exactly = 0) { written.answer(any(), far, any()) }
    verify(exactly = 0) { speakers.of(any()) }
    verify { out.sendToPlayer(ACCOUNT, any<OperationErrorSMSG>()) }
  }

  @Test
  fun `whoever is talked to listens until the player ends it`() {
    every { shops.isOpen(counter) } returns false

    sut.open(ACCOUNT, player, merchant)
    assertTrue(world.has(merchant, Listening::class))

    sut.end(player, merchant)
    assertFalse(world.has(merchant, Listening::class))
  }

  @Test
  fun `a topic without an answer ends the talk, as the client closed its window on the click`() {
    every { conversation.nodeFor(any(), speaker, 12) } returns null
    sut.choose(ACCOUNT, player, merchant, Topics.ROOT)

    sut.choose(ACCOUNT, player, merchant, 12)

    assertFalse(world.has(merchant, Listening::class))
  }

  private fun worldViewOf(world: World): WorldView = mockk<WorldView>().also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(world) }
    every { view.post(any()) } answers { firstArg<World.() -> Unit>().invoke(world) }
  }

  private companion object {
    const val ACCOUNT = 33L
  }
}
