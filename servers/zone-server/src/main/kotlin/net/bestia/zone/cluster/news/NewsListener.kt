package net.bestia.zone.cluster.news

import kotlin.reflect.KClass

/** Takes a change another node made to a registry into this node's memory. It must not write the row again. */
interface NewsListener<T : Any> {
  val hears: KClass<T>

  /** On the tick, like the registry's own callers: no SQL. */
  fun heard(news: T)
}
