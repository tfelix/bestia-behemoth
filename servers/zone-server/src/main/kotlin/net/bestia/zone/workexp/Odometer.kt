package net.bestia.zone.workexp

import net.bestia.zone.ecs.core.Component

/**
 * Where [TravelExpSystem] last saw a master or bestia, and the metres it walked since its last travel EXP.
 *
 * Not persisted: what a logout loses is less than one EXP.
 */
class Odometer(
  var x: Long,
  var y: Long,
  var metres: Double = 0.0,
) : Component
