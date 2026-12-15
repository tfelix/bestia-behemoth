package net.bestia.zone.pantheon

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaDateTime

/** A feast contest's prize: used whenever its winner likes, it gives [theme]'s feast blessing for a Bestia week. */
class FeastLaurelScript(
  override val itemId: Long,
  private val theme: BlessingTheme,
  private val statusEffects: StatusEffectService,
) : ItemScript {

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    return statusEffects.applyEffect(world, userId, theme.effect, PatronBlessing.FEAST_LEVEL, durationSeconds = WEEK_SECONDS)
  }

  companion object {
    /** One Bestia week, in the real seconds a status effect runs for. */
    const val WEEK_SECONDS =
      BestiaDateTime.DAYS_PER_WEEK * BestiaDateTime.HOURS_PER_DAY * 3_600.0 / BestiaDateTime.SPEED_FACTOR
  }
}
