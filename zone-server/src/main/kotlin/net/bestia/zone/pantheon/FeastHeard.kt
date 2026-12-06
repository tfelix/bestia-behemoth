package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.Component

/** The feast a master was last told of, so the town tells them once per feast. */
data class FeastHeard(val settlement: Int, val startDay: Long) : Component
