package net.bestia.zone.cards

import net.bestia.bnet.proto.CardCopiesProto.CardCopies
import net.bestia.bnet.proto.CardDecksSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.cards.match.CardRatings
import net.bestia.zone.cards.match.DeckProblem
import net.bestia.zone.message.SMSG

data class CardDecksSMSG(
  val decks: List<Deck>,
  /** Free copies by rules card id. */
  val owned: Map<Int, Int>,
  val maxDecks: Int,
  val standing: CardRatings.Change,
) : SMSG {

  data class Deck(
    val id: Long,
    val name: String,
    val cards: Map<Int, Int>,
    val legal: Boolean,
    val owned: Boolean,
    val problems: List<DeckProblem>,
  )

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val message = CardDecksSmsgProto.CardDecksSMSG.newBuilder()
      .setMaxDecks(maxDecks)
      .addAllOwned(copies(owned))
      .setStanding(
        CardDecksSmsgProto.CardDecksSMSG.Standing.newBuilder()
          .setRating(standing.after)
          .setWins(standing.wins)
          .setLosses(standing.losses)
          .setDraws(standing.draws)
      )
    decks.forEach { deck ->
      message.addDecks(
        CardDecksSmsgProto.CardDecksSMSG.Deck.newBuilder()
          .setDeckId(deck.id)
          .setName(deck.name)
          .addAllCards(copies(deck.cards))
          .setLegal(deck.legal)
          .setOwned(deck.owned)
          .addAllProblems(deck.problems.map(::problem))
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setCardDecks(message)
      .build()
  }

  private fun copies(byCard: Map<Int, Int>): List<CardCopies> {
    return byCard.toSortedMap().map { (card, copies) ->
      CardCopies.newBuilder().setCardRulesId(card).setCopies(copies).build()
    }
  }

  private fun problem(problem: DeckProblem): CardDecksSmsgProto.CardDecksSMSG.DeckProblem {
    val builder = CardDecksSmsgProto.CardDecksSMSG.DeckProblem.newBuilder()
    when (problem) {
      is DeckProblem.TooFewCards -> builder.setTooFewCards(
        CardDecksSmsgProto.CardDecksSMSG.TooFewCards.newBuilder().setCards(problem.cards).setMin(problem.min)
      )

      is DeckProblem.TooManyCopies -> builder.setTooManyCopies(
        CardDecksSmsgProto.CardDecksSMSG.TooManyCopies.newBuilder()
          .setCardRulesId(problem.card)
          .setCopies(problem.copies)
          .setMax(problem.max)
      )

      is DeckProblem.UnknownCard -> builder.setUnknownCardRulesId(problem.card)
    }

    return builder.build()
  }
}
