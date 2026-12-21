package net.bestia.zone.cluster.harness

/**
 * The running nodes the cluster tests share. Starting a pair takes most of a cluster test's time, so each kind is
 * started once and lets go when its group of classes is done. See [net.bestia.zone.fixtures.HeavyFixture].
 *
 * The classes of a group run one after another, so none sees another at work. What a class changes in the world it
 * undoes itself, and it ends with [SplitWorld.giveBack].
 */
object SharedNodes {

  private var splitWorld: SplitWorld? = null
  private var twoNodes: TwoNodes? = null

  /** For classes marked [PlaysOnSplitWorld]. */
  @Synchronized
  fun splitWorld(): SplitWorld {
    val world = splitWorld ?: SplitWorld().also { splitWorld = it }
    world.ready()

    return world
  }

  /** For classes marked [PlaysOnTwoNodes]. */
  @Synchronized
  fun twoNodes(): TwoNodes {
    val nodes = twoNodes ?: TwoNodes().also { twoNodes = it }
    nodes.ready()

    return nodes
  }

  @Synchronized
  fun releaseSplitWorld() {
    splitWorld?.close()
    splitWorld = null
  }

  @Synchronized
  fun releaseTwoNodes() {
    twoNodes?.close()
    twoNodes = null
  }
}
