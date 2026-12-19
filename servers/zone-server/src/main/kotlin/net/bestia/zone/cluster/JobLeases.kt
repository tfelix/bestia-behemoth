package net.bestia.zone.cluster

/** What a job that must run on one node only asks before each run. */
fun interface JobLeases {

  fun holds(name: String): Boolean

  companion object {
    /** Deleting rows that are past their time. Any node can do it; two at once only waste the work. */
    const val HOUSEKEEPING = "housekeeping"

    /**
     * Acting on a date that has passed: an auction that ran out, a parcel that arrived, a posting past its
     * deadline, an etching whose time is up, a Covenant week that is over. Twice at once would pay out, send back or roll twice.
     */
    const val DUE_DATES = "due-dates"

    /**
     * Deciding what the world does next: which quests are offered, which events start, how the doom clock
     * moves. Two nodes deciding would start everything twice.
     */
    const val DIRECTING = "directing"

    /** Counting the revision of the world map's markers: the api-server follows one count, in order. */
    const val MAP_MARKERS = "map-markers"

    /** Deciding which ground moves to which node. Two nodes deciding would move ground both ways. */
    const val BALANCING = "balancing"

    /** For a job built by hand, outside a cluster. */
    val ALL_HELD = JobLeases { true }
  }
}
