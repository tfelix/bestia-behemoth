package net.bestia.zone.cluster

/** What a job that must run on one node only asks before each run. */
fun interface JobLeases {

  fun holds(name: String): Boolean

  companion object {
    /** Deleting rows that are past their time. Any node can do it; two at once only waste the work. */
    const val HOUSEKEEPING = "housekeeping"

    /** For a job built by hand, outside a cluster. */
    val ALL_HELD = JobLeases { true }
  }
}
