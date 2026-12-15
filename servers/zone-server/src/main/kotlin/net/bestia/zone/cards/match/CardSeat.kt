package net.bestia.zone.cards.match

/** The two places at a card table. The engine names them "first" and "second". */
enum class CardSeat {
  FIRST,
  SECOND;

  val engineName: String
    get() {
      return name.lowercase()
    }

  companion object {
    fun ofEngineName(engineName: String): CardSeat {
      return valueOf(engineName.uppercase())
    }
  }
}
