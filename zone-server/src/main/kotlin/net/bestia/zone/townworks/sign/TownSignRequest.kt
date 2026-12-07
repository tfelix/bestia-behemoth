package net.bestia.zone.townworks.sign

import net.bestia.zone.townworks.TownWork
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs

/** What a click on a town sign asks for, read from its [ScriptArgs] bag. */
sealed interface TownSignRequest {

  data object Open : TownSignRequest

  /** The works window. A plain click opens it at a generated town's sign, but a city sign opens the town's own. */
  data object Works : TownSignRequest

  data class Donate(val work: TownWork, val coins: Long) : TownSignRequest

  companion object {
    /** @return null for a bag no honest client builds */
    fun parse(args: ScriptArgs): TownSignRequest? {
      return when (args.text(ScriptArgKeys.ACTION)) {
        null -> Open
        "works" -> Works
        "donate" -> donate(args)
        else -> null
      }
    }

    private fun donate(args: ScriptArgs): Donate? {
      val work = args.text(ScriptArgKeys.WORK)?.let { name -> TownWork.entries.firstOrNull { it.name == name } } ?: return null
      val coins = args.long(ScriptArgKeys.AMOUNT)?.takeIf { it > 0 } ?: return null

      return Donate(work, coins)
    }
  }
}
