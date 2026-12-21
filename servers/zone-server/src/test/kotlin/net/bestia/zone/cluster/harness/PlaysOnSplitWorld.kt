package net.bestia.zone.cluster.harness

/** Marks a test class that uses [SharedNodes.splitWorld], so all of them run back to back on the same nodes. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PlaysOnSplitWorld
