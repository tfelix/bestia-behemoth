package net.bestia.zone.ecs.core

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.util.EntityId

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.LongAdder
import kotlin.reflect.KClass

/**
 * Typed, allocation-conscious joins over an arbitrary number of component
 * stores, built via [World.query]. Multi-store queries iterate the *smallest*
 * store and resolve the remaining components by id, skipping entities that
 * do not have all of them. This keeps iteration proportional to the rarest
 * component rather than the whole world.
 *
 * Component values inside [each] and [map] are read via [Row.get], e.g.
 * `world.query(Position::class, Speed::class).each { id -> val p = get<Position>() }`.
 *
 * [each] allocates a single [Row] for the whole call (not per entity), mutated
 * in place per matching entity. [map] builds on [each] and returns one new list.
 *
 * With [isolateFailures] (set while a tick runs) an entity whose action throws is logged and
 * skipped, so one bad entity does not end its system's whole update.
 */
class Query internal constructor(
  private val stores: Map<KClass<out Component>, ComponentStore<out Component>>,
  private val isolateFailures: Boolean = false,
  private val storeOf: (KClass<out Component>) -> ComponentStore<out Component> = { error("This query cannot be narrowed") },
  private val excluded: List<ComponentStore<out Component>> = emptyList(),
) {
  init {
    require(stores.isNotEmpty()) { "World.query() requires at least one component type" }
  }

  private val storeList: List<ComponentStore<out Component>> = stores.values.toList()
  private val storeArray: Array<ComponentStore<out Component>> = storeList.toTypedArray()

  private fun driver(): ComponentStore<out Component> =
    storeList.reduce { smallest, s -> if (s.size < smallest.size) s else smallest }

  private fun matchesAll(driver: ComponentStore<out Component>, id: EntityId): Boolean {
    for (s in storeList) if (s !== driver && !s.has(id)) return false
    for (s in excluded) if (s.size > 0 && s.has(id)) return false
    return true
  }

  /** The same join, minus every entity that has one of [types]. Their values cannot be read from the [Row]. */
  fun without(vararg types: KClass<out Component>): Query {
    return Query(stores, isolateFailures, storeOf, excluded + types.map(storeOf))
  }

  fun each(action: Row.(EntityId) -> Unit) {
    val driver = driver()
    val row = Row(storeArray)
    val failures = AtomicInteger()
    for (i in 0 until driver.size) {
      val id = driver.entityAt(i)
      if (!matchesAll(driver, id)) continue
      row.currentId = id
      runIsolated(id, failures) { row.action(id) }
    }
  }

  /**
   * Collects one value per matching entity into a new list. The [Row] is still reused, so [transform] must
   * return what it read, never the row. An entity skipped by [isolateFailures] has no entry.
   */
  fun <R> map(transform: Row.(EntityId) -> R): List<R> {
    val result = ArrayList<R>()
    each { id -> result.add(transform(id)) }
    return result
  }

  /**
   * More than [MAX_FAILURES_PER_PASS] failures in one pass is a bug in the system rather than in one
   * entity, so the failure is rethrown and the scheduler counts it against the system.
   */
  private inline fun runIsolated(id: EntityId, failures: AtomicInteger, action: () -> Unit) {
    if (!isolateFailures) {
      action()
      return
    }

    try {
      action()
    } catch (e: Throwable) {
      if (e.isFatal() || failures.incrementAndGet() > MAX_FAILURES_PER_PASS) throw e
      skippedEntities.increment()
      FAILURE_LOG.emit { held -> LOG.error(e) { "Entity $id failed in a query and was skipped (+$held more)" } }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private val FAILURE_LOG = RateLimitedLog()

    /**
     * Entities a query skipped because their callback threw, since start. Shared by every query in the process, like
     * the log above: the meter wants the total, not which query it was.
     */
    val skippedEntities = LongAdder()

    const val MAX_FAILURES_PER_PASS = 8
  }
}

/**
 * Scoped accessor for the "current" joined entity inside a [Query.each] callback. A `Row` instance is
 * reused across entities — never store `this` or a `Row` reference outside the lambda body.
 */
class Row internal constructor(
  @PublishedApi internal val stores: Array<ComponentStore<out Component>>,
) {
  @PublishedApi
  internal var currentId: EntityId = -1L

  /**
   * Returns the [T] component for the current entity. Throws
   * [IllegalStateException] if [T] was not one of the types passed to
   * [World.query] for this query (a caller bug, not a missing-component
   * case — join membership already guarantees the component is present).
   */
  inline fun <reified T : Component> get(): T {
    // A query joins a handful of types, so comparing class references beats hashing a KClass on every read.
    val type = T::class.java
    for (store in stores) {
      if (store.javaType !== type) continue

      @Suppress("UNCHECKED_CAST")
      return (store as ComponentStore<T>).get(currentId)
        ?: error(
          "Row.get<${type.simpleName}>() found nothing for entity $currentId despite the join match " +
            "— bug in Query's join logic."
        )
    }

    throw IllegalStateException(
      "Row.get<${type.simpleName}>(): ${type.simpleName} is not part of this query's " +
        "component types (${stores.map { it.type.simpleName }}); add it to the world.query(...) call."
    )
  }
}
