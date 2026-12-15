package net.bestia.zone.ecs.codec

import kotlin.reflect.KClass

/**
 * On a component that cannot travel as it is. Its [ComponentPorter] packs what matters into [luggage] and
 * builds the component again on the other node.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PackedForHandover(val luggage: KClass<*>)
