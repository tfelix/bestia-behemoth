package net.bestia.worldgen.core

import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureIndex
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.VectorFeature

/**
 * The world's vector tier: every river reach, trough, road and settlement footprint, in world space
 * at full precision, with a spatial index over them.
 *
 * Once the vector-producing stages have run this is immutable and read-only forever, which is why
 * it can be replicated to every node and needs no coordination. For a 4096 km world it is a few
 * hundred megabytes - a startup cost, never a per-chunk cost. Chunk generation fetches nothing over
 * the network for features; every node already has all of them.
 */
class FeatureStore {

  private val features = LinkedHashMap<FeatureId, VectorFeature>()
  private val producers = LinkedHashMap<FeatureId, StageId>()

  /** Built by the first query after features were added: most stages add some, and few of the next ones query. */
  private var builtIndex: FeatureIndex? = null
  private var byKind: Map<FeatureKind, List<VectorFeature>>? = null
  private var frozen = false

  val size get() = features.size

  @Synchronized
  fun add(producer: StageId, produced: Collection<VectorFeature>) {
    check(!frozen) { "The feature store is frozen; $producer cannot add features to it" }

    for (feature in produced) {
      val existing = producers[feature.id]
      require(existing == null) {
        "FeatureId ${feature.id} was already emitted by $existing; ids must be globally unique"
      }
      features[feature.id] = feature
      producers[feature.id] = producer
    }
    builtIndex = null
    byKind = null
  }

  private fun index(): FeatureIndex {
    return builtIndex ?: FeatureIndex.build(features.values).also { builtIndex = it }
  }

  /**
   * Builds the index and closes the store for writing. After this the vector tier is immutable,
   * which is the property the whole distribution story depends on.
   */
  @Synchronized
  fun freeze() {
    index()
    frozen = true
  }

  @Synchronized
  fun producerOf(id: FeatureId): StageId? = producers[id]

  /** Unrestricted query. Chunk generation uses this; stages go through [scopedFor]. */
  @Synchronized
  fun query(area: Aabb): List<VectorFeature> = index().query(area)

  @Synchronized
  fun all(): List<VectorFeature> = features.values.toList()

  /** The features of one kind in the order of [all], for a caller that would otherwise walk the whole world for them. */
  @Synchronized
  fun ofKind(kind: FeatureKind): List<VectorFeature> {
    val grouped = byKind ?: features.values.groupBy { it.kind }.also { byKind = it }

    return grouped[kind].orEmpty()
  }

  /**
   * How the spatial index turned out, for the sweep to print.
   *
   * Worth exposing because the index derives its cell size from the union of every feature's bounds, so
   * these numbers are a property of the *whole world* rather than of any one stage - which means no unit
   * test over a handful of features can tell you what they are.
   */
  @Synchronized
  fun indexMetrics(): FeatureIndex.Metrics = index().metrics()

  fun scopedFor(reader: StageId, allowed: Collection<StageId>) =
    ScopedFeatureStore(this, reader, allowed.toSet())
}

/**
 * The feature view a stage gets: only features emitted by its declared dependencies.
 *
 * Filtering happens after the index query rather than through per-stage indices. With a handful of
 * candidates per query that is cheaper than maintaining one index per dependency set, and it keeps
 * the ordering guarantee - results stay in `(priority, id)` order because filtering preserves order.
 */
class ScopedFeatureStore internal constructor(
  private val delegate: FeatureStore,
  private val reader: StageId,
  private val allowed: Set<StageId>
) {

  fun query(area: Aabb): List<VectorFeature> =
    delegate.query(area).filter { delegate.producerOf(it.id) in allowed }

  /**
   * Like [query] but fails loudly when a feature from an undeclared stage would have matched,
   * instead of silently returning less than the caller expected.
   *
   * Use it in stages; a silent filter is exactly the kind of thing that makes a stage produce
   * different output depending on which other stages happened to have run.
   */
  fun queryStrict(area: Aabb): List<VectorFeature> {
    val hits = delegate.query(area)
    val undeclared = hits.mapNotNull { delegate.producerOf(it.id) }.toSet() - allowed
    check(undeclared.isEmpty()) {
      "Stage $reader queried an area containing features from undeclared stages $undeclared"
    }
    return hits
  }
}
