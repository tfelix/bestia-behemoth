package net.bestia.zone.cards.match

/** One reason why the rules do not let a deck be played. Cards are named by their rules id. */
sealed interface DeckProblem {

  data class TooFewCards(val cards: Int, val min: Int) : DeckProblem

  data class TooManyCopies(val card: Int, val copies: Int, val max: Int) : DeckProblem

  data class UnknownCard(val card: Int) : DeckProblem
}
