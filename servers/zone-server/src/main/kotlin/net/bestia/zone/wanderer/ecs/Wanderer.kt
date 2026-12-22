package net.bestia.zone.wanderer.ecs

import net.bestia.zone.ecs.core.Component

/** Marks the body of a written character. */
data class Wanderer(val companyId: String, val characterId: String) : Component
