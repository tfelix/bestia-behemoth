package net.bestia.zone.ecs.codec

/** The entity holds something that is state of its node, so it cannot be sent to another one. */
class EntityStaysException(what: Class<*>, reason: String) : RuntimeException("${what.simpleName} stays on its node: $reason")
