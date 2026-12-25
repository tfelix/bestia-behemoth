package net.bestia.zone.cards

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.cards.persistence.CardDeckRepository
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import org.junit.jupiter.api.Test

class CardDecksTest {

  private val decks = mockk<CardDeckRepository>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val templates = mockk<ItemTemplateRegistry> {
    every { all() } returns listOf(card(WOLF), card(SLIME), card(BAT))
  }
  private val service = CardDecks(
    decks = decks,
    masters = mockk(),
    albums = mockk(),
    itemTemplates = templates,
    tables = mockk(),
    ratings = mockk(),
    connections = mockk { every { getMasterId(ACCOUNT) } returns MASTER },
    transactions = mockk(),
    out = out,
  )

  /** Such a deck is built card by card when it is listed, so storing it would use up the memory of the zone. */
  @Test
  fun `copies that only fit the limit because their sum overflows are refused`() {
    service.save(ACCOUNT, null, "Pack", mapOf(WOLF to Int.MAX_VALUE, SLIME to Int.MAX_VALUE, BAT to 2))

    verify { out.sendToPlayer(ACCOUNT, OperationErrorSMSG(OpError.REQUEST_REFUSED)) }
    verify(exactly = 0) { decks.save(any()) }
  }

  private fun card(rulesId: Int): ItemTemplateRegistry.Template {
    return mockk { every { cardRulesId } returns rulesId }
  }

  private companion object {
    const val ACCOUNT = 7L
    const val MASTER = 70L
    const val WOLF = 1
    const val SLIME = 2
    const val BAT = 3
  }
}
