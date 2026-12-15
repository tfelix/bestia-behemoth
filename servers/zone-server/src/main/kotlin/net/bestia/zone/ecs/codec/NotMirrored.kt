package net.bestia.zone.ecs.codec

/**
 * On a component that a [net.bestia.zone.ecs.core.Ghost] does not get from its original. [reason] says why:
 * mostly because the node that holds the ghost keeps its own value there.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class NotMirrored(val reason: String)
