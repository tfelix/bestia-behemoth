package net.bestia.zone.wanderer

/**
 * A hand-written person.
 *
 * @property name the game name over their head, the same in every language
 * @property mortal whether players can kill them, for good in this world
 */
data class WandererCharacter(
  val id: String,
  val name: String,
  val mortal: Boolean,
  val level: Int,
  val lines: Map<CharacterLine, Int>,
  val stories: List<String> = emptyList(),
  val riddles: List<Riddle> = emptyList(),
) {

  /** @property right the number of the right answer, from 1 */
  data class Riddle(val id: String, val answers: Int, val right: Int)

  fun riddle(riddleId: String): Riddle? {
    return riddles.firstOrNull { it.id == riddleId }
  }
}
