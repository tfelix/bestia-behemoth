package net.bestia.zone.cluster.move

/**
 * How busy a node was in the last look.
 *
 * @property tickShare the mean tick time as a share of the tick budget; above 1 the node falls behind
 * @property heapShare used heap as a share of the most it may use
 * @property takesCells false for a node that simulates nothing or still boots
 */
class NodeLoad(val nodeId: Int, val tickShare: Double, val heapShare: Double, val cells: Int, val takesCells: Boolean)
