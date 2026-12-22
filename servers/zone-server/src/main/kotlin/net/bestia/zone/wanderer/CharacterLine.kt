package net.bestia.zone.wanderer

/**
 * The lines every written character needs. The texts are `WANDERER_<CHARACTER>_<LINE>_<n>` in the client's
 * `dialogs.csv`; how many phrasings there are is counted in `wanderers.yml`.
 */
enum class CharacterLine {
  GREETING,

  /** To a master the character has met before. */
  WELCOME_BACK,
  ON_ROAD,
  RESTING,

  /** Where the company is going, in the slot `town`. */
  HEADING,
  GOODBYE,
  RIDDLE_RIGHT,

  /** One try per Bestia day. */
  RIDDLE_ENOUGH,

  /** Said by those left after a member died. */
  MOURNING,
}
