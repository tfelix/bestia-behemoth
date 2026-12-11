package net.bestia.zone.ecs.codec

/**
 * On a component that stays behind when its entity changes nodes. The new node builds it again, or the entity
 * does without. [reason] says which, for whoever adds the next field.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class NotHandedOver(val reason: String)
