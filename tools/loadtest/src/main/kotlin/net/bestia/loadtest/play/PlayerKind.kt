package net.bestia.loadtest.play

/** The mix of players in a `play` run: of ten bots, five hunt, two shop, two talk and one strolls and chats. */
enum class PlayerKind {
  HUNTER, SHOPPER, TALKER, STROLLER;

  companion object {
    private val MIX = listOf(HUNTER, SHOPPER, HUNTER, TALKER, HUNTER, STROLLER, HUNTER, SHOPPER, HUNTER, TALKER)

    /** [townsInTurn] start towns are filled in turn, so the mix has to advance per round to reach every town. */
    fun of(botIndex: Int, townsInTurn: Int): PlayerKind {
      return MIX[(botIndex / townsInTurn.coerceAtLeast(1)) % MIX.size]
    }
  }
}
