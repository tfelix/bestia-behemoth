package net.bestia.zone.gamelog

/** What an event adds to the tallies and highlights of its world. */
sealed interface Derived {
  data class Count(val tally: Tally, val ownerId: Long, val subject: String, val amount: Long) : Derived

  /** @param shared everybody who comes gets a place in it, not only the first */
  data class First(
    val highlight: Highlight,
    val subject: String,
    val ownerId: Long,
    val detail: String? = null,
    val shared: Boolean = false,
  ) : Derived

  /** What [subjectPattern], a SQL `LIKE` pattern, names is over. */
  data class Ended(val highlight: Highlight, val subjectPattern: String) : Derived

  /** [holderId] holds a work of the crafter named [crafterName]. */
  data class WorkHeld(val crafterName: String, val holderId: Long) : Derived
}
