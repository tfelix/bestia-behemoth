package net.bestia.zone.battle.ecs.status

import net.bestia.zone.ecs.core.Component

/** On a creature whose wounds do not close on their own, such as a world boss, which heals only while it rests. */
data object WithoutPassiveHealing : Component
