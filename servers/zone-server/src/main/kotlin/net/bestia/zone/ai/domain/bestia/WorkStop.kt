package net.bestia.zone.ai.domain.bestia

/** Why a worker under orders stopped until its master acts. The names go to the diary and the status line. */
enum class WorkStop {
  /** Its job chest takes nothing more of what it carries. */
  CHEST_FULL,

  /** Its bag is full and its master has no chest near its area to empty it into. */
  NO_CHEST,
}
