package net.bestia.zone.world.mana

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.mana.ManaField.Cell
import net.bestia.zone.world.mana.ManaField.Companion.TILE_CELLS
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * The tier of each field cell, with hysteresis and a dwell time so a place does not flicker between two tiers.
 *
 * A cell only changes tier once its density has stayed past the border for [ManaTierRule.dwellSeconds], and it
 * falls only once the density is [ManaTierRule.HYSTERESIS] below the border. Only cells whose tier differs from
 * their start density's keep that memory; every other cell sits at the tier of its start density.
 *
 * Read from any thread without a lock. Only [update] writes, and only one at a time may run.
 */
@Component
class ManaTiers(
  private val field: ManaField,
  private val ground: ManaFieldRule.Ground,
) {

  /** One cell settling into a new tier. */
  data class Change(val cell: Cell, val from: ManaTier, val to: ManaTier)

  private class Memory(@Volatile var tier: ManaTier, var pending: ManaTier?, var pendingSince: Double)

  /** The cells of one field tile. The start density is kept because it never changes and costs a read of the world. */
  private class Tile(val startDensity: DoubleArray) {
    val naturalTier = Array(startDensity.size) { ManaTier.of(startDensity[it]) }
    val memory = AtomicReferenceArray<Memory>(startDensity.size)
  }

  /** A tile for every one the field holds, as of the last update. */
  private val tiles = ConcurrentHashMap<Long, Tile>()

  private var now = 0.0

  /** False until the first update, which takes the field as it was saved instead of watching it rise. */
  private var primed = false

  fun tierAt(at: Vec3L): ManaTier = tierOf(Cell(ManaField.cellOf(at.x.toDouble()), ManaField.cellOf(at.y.toDouble())))

  fun tierOf(cell: Cell): ManaTier {
    val tile = tiles[ManaField.tileKeyOf(cell.x, cell.y)] ?: return ManaTier.of(ground.startDensity(cell))
    val index = ManaField.indexOf(cell.x, cell.y)

    return tile.memory[index]?.tier ?: tile.naturalTier[index]
  }

  /** Moves the clock by [seconds], settles every cell that holds a change and returns the cells that moved. */
  fun update(rule: ManaTierRule, seconds: Double): List<Change> {
    now += seconds
    val changes = ArrayList<Change>()
    val keys = field.tileKeys()

    for (key in keys) {
      val tile = tiles.getOrPut(key) { Tile(DoubleArray(TILE_CELLS * TILE_CELLS) { ground.startDensity(cellOf(key, it)) }) }
      val deltas = field.copyOfTile(key) ?: continue
      for (index in deltas.indices) {
        val density = (tile.startDensity[index] + deltas[index]).coerceAtLeast(0.0)
        if (primed) {
          val from = tile.memory[index]?.tier ?: tile.naturalTier[index]
          settle(rule, tile, index, density)?.let { to -> changes += Change(cellOf(key, index), from, to) }
        } else {
          prime(tile, index, density)
        }
      }
    }
    primed = true

    // A cell whose tile faded away is back on its start density, which is a plain cut.
    tiles.keys.retainAll(keys.toHashSet())

    return changes
  }

  private fun cellOf(key: Long, index: Int): Cell {
    return Cell(ManaField.tileXOf(key) * TILE_CELLS + index % TILE_CELLS, ManaField.tileYOf(key) * TILE_CELLS + index / TILE_CELLS)
  }

  /** After a restart the saved field is already where it is: no dwell, and nothing to tell anyone. */
  private fun prime(tile: Tile, index: Int, density: Double) {
    val tier = ManaTier.of(density)
    if (tier != tile.naturalTier[index]) tile.memory[index] = Memory(tier, null, now)
  }

  /** The tier the cell just moved to, or null when it stays. */
  private fun settle(rule: ManaTierRule, tile: Tile, index: Int, density: Double): ManaTier? {
    val known = tile.memory[index]
    val natural = tile.naturalTier[index]
    val current = known?.tier ?: natural
    val wanted = rule.tierFor(density, current)

    if (wanted == current) {
      if (known != null) {
        known.pending = null
        if (current == natural) tile.memory[index] = null
      }
      return null
    }

    val state = known ?: Memory(current, null, now).also { tile.memory[index] = it }
    if (state.pending != wanted) {
      state.pending = wanted
      state.pendingSince = now
    }

    if (now - state.pendingSince < rule.dwellSeconds) return null

    state.tier = wanted
    state.pending = null
    return wanted
  }
}

/** When a cell may change tier. */
class ManaTierRule(val dwellSeconds: Double) {

  /** The tier a cell at [density] moves to from [current]: up at the border, down only well below it. */
  fun tierFor(density: Double, current: ManaTier): ManaTier {
    val plain = ManaTier.of(density)
    if (plain >= current) return plain

    return ManaTier.entries.last { it <= current && density >= it.from - HYSTERESIS }
  }

  companion object {
    const val HYSTERESIS = 0.03
  }
}
