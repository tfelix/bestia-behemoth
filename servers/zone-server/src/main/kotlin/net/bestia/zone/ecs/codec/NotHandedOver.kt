package net.bestia.zone.ecs.codec

/**
 * On a class that does not travel to another node. [reason] says what happens instead, for whoever adds the
 * next field.
 *
 * On a component: it is left behind and its entity goes without it, unless [keepsEntity]. On any other class:
 * an entity that holds such a value stays on its node.
 *
 * @param keepsEntity the entity is nothing without this component, so it stays on its node as a whole
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class NotHandedOver(val reason: String, val keepsEntity: Boolean = false)
