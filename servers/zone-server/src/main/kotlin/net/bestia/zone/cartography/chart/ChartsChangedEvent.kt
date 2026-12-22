package net.bestia.zone.cartography.chart

import net.bestia.zone.BestiaEvent

/**
 * A chart came into or left a bag of the master, so what they can see of the world may have changed. Published by
 * [ChartMovements] in the transaction of the move: listen after the commit.
 */
class ChartsChangedEvent(source: Any, val masterId: Long) : BestiaEvent(source)
