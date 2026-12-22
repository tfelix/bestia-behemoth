package net.bestia.zone.worldboss.ecs

import net.bestia.zone.ecs.core.Component

/** On the body of a world boss that `WorldBosses` knows by [bossId]. */
data class WorldBossBody(val bossId: Long) : Component
