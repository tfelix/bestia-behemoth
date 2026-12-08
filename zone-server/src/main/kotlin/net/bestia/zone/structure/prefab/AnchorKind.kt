package net.bestia.zone.structure.prefab

/**
 * What a spot inside a building is for, so the people living and working there know where to stand, and the
 * temple knows where its furnishings go.
 */
enum class AnchorKind {
  BED,
  COUNTER,
  WORK,
  HEARTH,
  ALTAR,
  IDOL,
  BRAZIER,
  PEW,
  OFFERING,
  BANNER,

  /** Where a temple stands the idol of a second god, once its town took one in. Empty until then. */
  SIDE_IDOL;

  /** A temple's furnishing, drawn as a prop of its own. */
  val isFurnishing: Boolean
    get() {
      return this in FURNISHINGS
    }

  private companion object {
    val FURNISHINGS = setOf(ALTAR, IDOL, BRAZIER, PEW, OFFERING, BANNER, SIDE_IDOL)
  }
}
