package net.bestia.zone.pantheon

/** Which of a town's two yearly feasts a week is. */
enum class FeastKind {
  /** The week of the town god, shared by every town of that god in a hemisphere. */
  PATRON,

  /** The town's own week, remembering the greatest thing in its history. */
  TOWN_DAY,
}
