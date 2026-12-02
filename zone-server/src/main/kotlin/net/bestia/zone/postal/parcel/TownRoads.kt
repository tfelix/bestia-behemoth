package net.bestia.zone.postal.parcel

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.navigation.graph.MacroGraphService
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.persistence.TownRoad
import net.bestia.zone.postal.persistence.TownRoadRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The road length between every two towns with a post office, measured once and kept, so a board can quote a job
 * time without a path search. Every pair is measured in the background after boot; a road that breaks or is
 * repaired sends only the pairs whose way crosses it to be measured again. Safe off the tick.
 */
@Component
class TownRoads(
  private val roads: RoadDistance,
  private val offices: PostOffices,
  private val repository: TownRoadRepository,
  private val macroGraph: MacroGraphService,
  private val jobs: AsyncJobExecutor,
  private val world: WorldView,
  @Value("\${blackboard.measure-roads-at-boot:true}") private val measureAtBoot: Boolean = true,
) {

  /** By the pair, the smaller settlement first: the way is the same both ways. */
  private val known = ConcurrentHashMap<Pair<Int, Int>, RoadDistance.Road>()
  private val pairsByEdge = ConcurrentHashMap<Int, MutableSet<Pair<Int, Int>>>()

  init {
    // Called on the tick when a road segment broke or was repaired; the measuring itself runs off it.
    macroGraph.onEdgeChanged { edge ->
      val crossing = pairsByEdge[edge]?.toList().orEmpty()
      if (crossing.isNotEmpty()) jobs.submit(JOB_KEY) { crossing.forEach(::measure) }
    }
  }

  /** The road km between two towns, measured now if nobody measured it yet. */
  fun km(from: Int, to: Int): Double? {
    val pair = pairOf(from, to)
    return (known[pair] ?: load(pair) ?: measure(pair))?.km
  }

  @EventListener(ApplicationReadyEvent::class)
  fun measureAll() {
    if (!measureAtBoot) return
    jobs.submit(JOB_KEY) {
      val towns = world.read { offices.standingOffices() }.map { it.settlement }.sorted()
      val pairs = towns.flatMapIndexed { i, a -> towns.drop(i + 1).map { b -> a to b } }
      pairs.forEach { pair -> if (load(pair) == null) measure(pair) }
      LOG.info { "Road lengths known for ${pairs.size} pairs of towns" }
    }
  }

  private fun load(pair: Pair<Int, Int>): RoadDistance.Road? {
    val row = repository.findByFromSettlementAndToSettlement(pair.first, pair.second) ?: return null
    val road = RoadDistance.Road(row.km, row.edges.split(',').filter { it.isNotEmpty() }.map { it.toInt() })
    remember(pair, road)

    return road
  }

  private fun measure(pair: Pair<Int, Int>): RoadDistance.Road? {
    val road = roads.road(pair.first, pair.second) ?: return null
    val row = repository.findByFromSettlementAndToSettlement(pair.first, pair.second)
      ?: TownRoad(pair.first, pair.second, road.km, "")
    row.km = road.km
    row.edges = road.edges.joinToString(",")
    repository.save(row)
    remember(pair, road)

    return road
  }

  private fun remember(pair: Pair<Int, Int>, road: RoadDistance.Road) {
    known[pair]?.edges?.forEach { pairsByEdge[it]?.remove(pair) }
    known[pair] = road
    road.edges.forEach { pairsByEdge.getOrPut(it) { ConcurrentHashMap.newKeySet() }.add(pair) }
  }

  private fun pairOf(a: Int, b: Int): Pair<Int, Int> = if (a <= b) a to b else b to a

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "town-roads"
  }
}
