package net.bestia.zone.workexp

import net.bestia.zone.ecs.core.Component

/**
 * The part of one EXP that work paid a tick at a time has earned but not yet been credited, kept on whoever is paid.
 *
 * A builder earns a twentieth of a second of effort per tick, worth far less than one EXP; rounding each tick would
 * pay nothing at all. Not persisted: at most one EXP is lost to a logout.
 */
class WorkExpCarry(var exp: Double = 0.0) : Component
