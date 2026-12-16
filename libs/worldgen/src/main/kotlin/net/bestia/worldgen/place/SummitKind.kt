package net.bestia.worldgen.place

/**
 * Whether a summit is a mountain top or a hill, and the words its name may end in.
 *
 * Lowercase for the same reason as [RegionKind.form]: `Names.region` capitalises a form itself.
 */
enum class SummitKind(val forms: List<String>) {

  PEAK(listOf("horn", "peak", "spire", "tooth", "crag", "crown")),

  HILL(listOf("hill", "tor", "knoll", "brow", "rise", "fell"));

  companion object {

    /** A summit rising at least this far over the ground two kilometres round is a mountain top. */
    const val PEAK_RELIEF_METRES = 350.0

    /** Less than this over its surroundings and a top is part of the slope, not a place with a name. */
    const val HILL_RELIEF_METRES = 60.0

    fun of(relief: Double): SummitKind? {
      if (relief >= PEAK_RELIEF_METRES) return PEAK
      if (relief >= HILL_RELIEF_METRES) return HILL
      return null
    }
  }
}
