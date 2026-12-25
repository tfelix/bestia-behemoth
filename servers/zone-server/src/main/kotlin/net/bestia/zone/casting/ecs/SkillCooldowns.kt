package net.bestia.zone.casting.ecs

import net.bestia.zone.ecs.core.Component

/**
 * When each of an entity's skills may be used again, as epoch millis. A master's are kept on its row
 * (`skill_cooldowns`), since some last an hour or a day; everybody else's end with the entity.
 */
class SkillCooldowns(
  private val readyAtMillis: MutableMap<Long, Long> = mutableMapOf()
) : Component {

  /** The next moment an AI may start a cast bar, whichever skill it is for. */
  var nextCastAtMillis: Long = 0L

  fun isReady(skillId: Long, nowMillis: Long): Boolean {
    return nowMillis >= (readyAtMillis[skillId] ?: 0L)
  }

  fun start(skillId: Long, readyAtMillis: Long) {
    this.readyAtMillis[skillId] = readyAtMillis
  }

  /** Skill id to the moment it is ready, for every skill still cooling down at [nowMillis]. */
  fun pendingAt(nowMillis: Long): Map<Long, Long> {
    return readyAtMillis.filterValues { it > nowMillis }
  }

  companion object {
    /** Keeps the column within its length. The longest cooldowns stay, a short one costs little when it is lost. */
    private const val MAX_STORED = 40

    /** How they sit in their column: `skillId:readyAtMillis` joined by `;`. */
    fun encode(pending: Map<Long, Long>): String {
      return pending.entries.sortedByDescending { it.value }.take(MAX_STORED).joinToString(";") { "${it.key}:${it.value}" }
    }

    fun decode(column: String): SkillCooldowns {
      val readyAt = column.split(';').filter { it.isNotBlank() }.associate { entry ->
        val (skillId, millis) = entry.split(':')
        skillId.toLong() to millis.toLong()
      }

      return SkillCooldowns(readyAt.toMutableMap())
    }
  }
}
