package net.bestia.zone.ecs.codec

import kotlin.reflect.KClass

/**
 * On an open interface held by a component: the implementations that travel to another node. Every other
 * implementation is marked [NotHandedOver].
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class HandedOverAs(vararg val implementations: KClass<*>)
