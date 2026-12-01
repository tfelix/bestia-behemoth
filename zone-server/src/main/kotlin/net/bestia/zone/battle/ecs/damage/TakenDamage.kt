package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.util.EntityId
import java.time.Duration

class TakenDamage(): Component {

  private data class DamageEntry(
    var damage: Int,
    var damageTakenAt: Long
  )

  private val value: MutableMap<EntityId, DamageEntry> = mutableMapOf()

  fun damagePercentages(): Map<EntityId, Float> {
    val total = totalDamage

    return if (totalDamage == 0) {
      value.mapValues { 0f }
    } else {
      value.mapValues { it.value.damage.toFloat() / total }
    }
  }

  fun addDamage(entity: EntityId, damage: Int) {
    val currentTime = System.currentTimeMillis()

    // Add or update damage and timestamp
    val existingEntry = value[entity]
    if (existingEntry != null) {
      existingEntry.damage += damage
      existingEntry.damageTakenAt = currentTime
    } else {
      value[entity] = DamageEntry(damage, currentTime)
    }

    // If more than 10 entries, remove the one with the least damage
    if (value.size > MAX_DAMAGE_ENTRIES) {
      val minEntry = value.minByOrNull { it.value.damage }
      if (minEntry != null) {
        value.remove(minEntry.key)
      }
    }
  }

  /**
   * The entity whose damage landed most recently, ignoring anything older than [withinMs].
   *
   * The ledger's own retention is five minutes because it exists to attribute experience and loot after
   * a kill. Retaliation needs a far shorter horizon — a mob should stop hunting whoever poked it once,
   * minutes ago — so the window is the caller's to choose rather than this class's.
   */
  fun mostRecentAttacker(withinMs: Long, now: Long = System.currentTimeMillis()): EntityId? =
    value.entries
      .filter { now - it.value.damageTakenAt <= withinMs }
      .maxByOrNull { it.value.damageTakenAt }
      ?.key

  fun attackersWithin(withinMs: Long, now: Long = System.currentTimeMillis()): Set<EntityId> {
    return value.filterValues { now - it.damageTakenAt <= withinMs }.keys
  }

  /**
   * The account whose entities dealt the most damage, so a master and its bestias count as one. Damage from an
   * entity without an account, such as a mob, counts for nobody.
   */
  fun topAccount(world: World): Long? {
    return damageByAccount(world).maxByOrNull { it.value }?.key
  }

  /** The single entity that dealt the most damage, or null when nothing did. */
  fun topSource(): EntityId? {
    return value.maxByOrNull { it.value.damage }?.key
  }

  /** Damage dealt per account, a master and its bestias together; damage without an account is left out. */
  fun damageByAccount(world: World): Map<Long, Int> {
    val damageByAccount = HashMap<Long, Int>()
    value.forEach { (sourceId, entry) ->
      val accountId = world.get(sourceId, Account::class)?.accountId ?: return@forEach
      damageByAccount.merge(accountId, entry.damage, Int::plus)
    }

    return damageByAccount
  }

  fun removeOldEntries() {
    val currentTime = System.currentTimeMillis()
    val cutoffTime = currentTime - MAX_DAMAGE_RETAIN_TIME_MS

    value.entries.removeIf { it.value.damageTakenAt < cutoffTime }
  }

  private val totalDamage get() = value.values.sumOf { it.damage }

  companion object {
    private const val MAX_DAMAGE_ENTRIES = 10
    private val MAX_DAMAGE_RETAIN_TIME_MS = Duration.ofMinutes(5).toMillis()
  }
}
