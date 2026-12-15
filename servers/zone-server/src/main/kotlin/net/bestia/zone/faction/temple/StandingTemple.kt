package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.Component

/** The entity of a finished temple, named by the structure row its site had. */
data class StandingTemple(val siteStructureId: Long) : Component {

  /** Its health at the last look, so a drop tells that it was struck. */
  var lastHp: Int = 0
}
