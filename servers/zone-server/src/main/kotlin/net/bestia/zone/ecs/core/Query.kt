package net.bestia.zone.ecs.core

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.util.EntityId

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
 * With [isolateFailures] (set while a tick runs) an entity whose action throws is logged and
 * skipped, so one bad entity does not end its system's whole update.
 */
class Query internal constructor(
  private val stores: Array<ComponentStore<out Component>>,
  private val excluded: Array<ComponentStore<out Component>>,
  private val isolateFailures: Boolean,
  private val storeOf: (KClass<out Component>) -> ComponentStore<out Component>,
  private val candidates: EntityIds? = null,
) {
  init {
    require(stores.isNotEmpty()) { "World.query() requires at least one component type" }
  }

  /** The same join, minus every entity that has one of [types]. Their values cannot be read from the [Row]. */
  fun without(vararg types: KClass<out Component>): Query {
    return Query(stores, excluded + types.map(storeOf), isolateFailures, storeOf, candidates)
  }

  /** The same join, but only over [ids], in their order. One that does not match any more is skipped. */
  fun among(ids: EntityIds): Query {
    return Query(stores, excluded, isolateFailures, storeOf, ids)
  }

  /**
   * Inline, so that a pass makes no garbage per entity: a function object would get every [EntityId] boxed.
   */
  inline fun each(action: Row.(EntityId) -> Unit) {
    val pass = newPass()
    while (pass.advance()) {
      try {
        pass.row.action(pass.row.currentId)
      } catch (e: Throwable) {
        pass.entityFailed(e)
      }
    }
  }

  /**
   * Collects one value per matching entity into a new list. The [Row] is still reused, so [transform] must
   * return what it read, never the row. An entity skipped by [isolateFailures] has no entry.
   */
  inline fun <R> map(transform: Row.(EntityId) -> R): List<R> {
    val result = ArrayList<R>()
    each { id -> result.add(transform(id)) }
    return result
  }

  @PublishedApi
  internal fun newPass(): Pass {
    return Pass(stores, excluded, isolateFailures, candidates)
  }

  /** One walk over the matching entities. Apart from [Row], so that a callback sees nothing of it. */
  @PublishedApi
  internal class Pass(
    private val stores: Array<ComponentStore<out Component>>,
    private val excluded: Array<ComponentStore<out Component>>,
    private val isolateFailures: Boolean,
    private val candidates: EntityIds?,
  ) {
    val row = Row(stores)

    /** The store whose entities are walked, so they need no check against it; null when [candidates] are walked. */
    private val driver = if (candidates == null) smallestStore() else null
    private val end = candidates?.size ?: driver!!.size
    private var next = 0
    private var failures = 0

    /** Puts [row] on the next matching entity; false when there is none left. */
    fun advance(): Boolean {
      while (next < end) {
        val id = entityAt(next++)
        if (!matches(id)) continue

        row.currentId = id
        return true
      }

      return false
    }

    private fun entityAt(index: Int): EntityId {
      return if (driver != null) driver.entityAt(index) else candidates!![index]
    }

    private fun smallestStore(): ComponentStore<out Component> {
      var smallest = stores[0]
      for (store in stores) if (store.size < smallest.size) smallest = store
      return smallest
    }

    private fun matches(id: EntityId): Boolean {
      for (store in stores) if (store !== driver && !store.has(id)) return false
      for (store in excluded) if (store.size > 0 && store.has(id)) return false
      return true
    }

    /**
     * More than [MAX_FAILURES_PER_PASS] failures in one pass is a bug in the system rather than in one
     * entity, so the failure is rethrown and the scheduler counts it against the system.
     */
    fun entityFailed(e: Throwable) {
      if (!isolateFailures || e.isFatal() || ++failures > MAX_FAILURES_PER_PASS) throw e

      skippedEntities.increment()
      FAILURE_LOG.emit { held ->
        LOG.error(e) { "Entity ${row.currentId} failed in a query and was skipped (+$held more)" }
      }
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
