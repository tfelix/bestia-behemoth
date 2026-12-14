package net.bestia.zone.cards.match

/** The referee's word on a card match at one moment. */
sealed interface CardVerdict {

  /** [awaited] loses if it does not act before [deadlineMs]. */
  data class Running(val awaited: CardSeat, val deadlineMs: Long) : CardVerdict

  data class Won(val winner: CardSeat, val byTimeout: Boolean) : CardVerdict

  data object Draw : CardVerdict
}
