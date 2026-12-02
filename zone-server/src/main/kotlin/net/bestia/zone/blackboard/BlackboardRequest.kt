package net.bestia.zone.blackboard

import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs

/** What a click on a board asks for, read from its [ScriptArgs] bag. */
sealed interface BlackboardRequest {

  data object Open : BlackboardRequest

  data class Post(val itemId: Long, val amount: Int, val coinsEach: Long, val days: Int) : BlackboardRequest

  data class Withdraw(val questId: Long) : BlackboardRequest

  data class Sign(val questId: Long) : BlackboardRequest

  data class HandIn(val questId: Long, val amount: Int) : BlackboardRequest

  data class PostTransport(
    val itemId: Long,
    val amount: Int,
    val destination: Int,
    val reward: Long,
    val days: Int,
    val jobMinutes: Int,
  ) : BlackboardRequest

  data class PostSpeciesBounty(val speciesId: Long, val amount: Int, val coinsEach: Long, val days: Int) : BlackboardRequest

  /** A bounty on a world boss, open to all or, with a [jobMinutes], assigned to one master. */
  data class PostLairBounty(val lairFeatureId: Long, val reward: Long, val days: Int, val jobMinutes: Int?) : BlackboardRequest

  data class PostOutlawBounty(val masterName: String, val reward: Long, val days: Int) : BlackboardRequest

  /** The issuer hires a guard for its own trip to [destination]. */
  data class PostBodyguard(val destination: Int, val reward: Long, val days: Int, val jobMinutes: Int) : BlackboardRequest

  /** What a Transport or a Bodyguard to [destination] would ask; answered with the board window. */
  data class Quote(val kind: CommissionKind, val destination: Int, val itemId: Long?, val amount: Int, val reward: Long) :
    BlackboardRequest

  /** Hands over every Transport crate the master carries for this board's town. */
  data object Deliver : BlackboardRequest

  companion object {
    /** @return null for a bag no honest client builds */
    fun parse(args: ScriptArgs): BlackboardRequest? {
      return when (args.text(ScriptArgKeys.ACTION)) {
        null -> Open
        "post" -> post(args)
        "withdraw" -> args.long(ScriptArgKeys.QUEST_ID)?.let { Withdraw(it) }
        "sign" -> args.long(ScriptArgKeys.QUEST_ID)?.let { Sign(it) }
        "handIn" -> handIn(args)
        "postTransport" -> postTransport(args)
        "deliver" -> Deliver
        "postSpeciesBounty" -> postSpeciesBounty(args)
        "postLairBounty" -> postLairBounty(args)
        "postOutlawBounty" -> postOutlawBounty(args)
        "postBodyguard" -> postBodyguard(args)
        "quote" -> quote(args)
        else -> null
      }
    }

    private fun handIn(args: ScriptArgs): HandIn? {
      val questId = args.long(ScriptArgKeys.QUEST_ID) ?: return null
      val amount = args.long(ScriptArgKeys.AMOUNT)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null

      return HandIn(questId, amount.toInt())
    }

    private fun postSpeciesBounty(args: ScriptArgs): PostSpeciesBounty? {
      val speciesId = args.long(ScriptArgKeys.SPECIES_ID) ?: return null
      val amount = args.long(ScriptArgKeys.AMOUNT)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null
      val coinsEach = args.long(ScriptArgKeys.COINS_EACH) ?: return null
      val days = args.long(ScriptArgKeys.DAYS)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null

      return PostSpeciesBounty(speciesId, amount.toInt(), coinsEach, days.toInt())
    }

    private fun quote(args: ScriptArgs): Quote? {
      val kind = when (args.text(ScriptArgKeys.KIND)) {
        "transport" -> CommissionKind.TRANSPORT
        "bodyguard" -> CommissionKind.BODYGUARD
        else -> return null
      }
      val destination = args.long(ScriptArgKeys.DESTINATION)?.takeIf { it in 0..Int.MAX_VALUE.toLong() } ?: return null
      val amount = args.long(ScriptArgKeys.AMOUNT)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: 1
      val reward = args.long(ScriptArgKeys.REWARD)?.coerceAtLeast(0) ?: 0

      return Quote(kind, destination.toInt(), args.long(ScriptArgKeys.ITEM_ID), amount.toInt(), reward)
    }

    private fun postBodyguard(args: ScriptArgs): PostBodyguard? {
      val destination = args.long(ScriptArgKeys.DESTINATION)?.takeIf { it in 0..Int.MAX_VALUE.toLong() } ?: return null
      val reward = args.long(ScriptArgKeys.REWARD) ?: return null
      val days = args.long(ScriptArgKeys.DAYS)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null
      val jobMinutes = args.long(ScriptArgKeys.JOB_MINUTES)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null

      return PostBodyguard(destination.toInt(), reward, days.toInt(), jobMinutes.toInt())
    }

    private fun postOutlawBounty(args: ScriptArgs): PostOutlawBounty? {
      val name = args.text(ScriptArgKeys.MASTER_NAME)?.takeIf { it.isNotBlank() } ?: return null
      val reward = args.long(ScriptArgKeys.REWARD) ?: return null
      val days = args.long(ScriptArgKeys.DAYS)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null

      return PostOutlawBounty(name, reward, days.toInt())
    }

    private fun postLairBounty(args: ScriptArgs): PostLairBounty? {
      val lairId = args.long(ScriptArgKeys.LAIR_ID) ?: return null
      val reward = args.long(ScriptArgKeys.REWARD) ?: return null
      val days = args.long(ScriptArgKeys.DAYS)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null
      val jobMinutes = args.long(ScriptArgKeys.JOB_MINUTES)?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()

      return PostLairBounty(lairId, reward, days.toInt(), jobMinutes)
    }

    private fun postTransport(args: ScriptArgs): PostTransport? {
      val itemId = args.long(ScriptArgKeys.ITEM_ID) ?: return null
      val amount = args.long(ScriptArgKeys.AMOUNT)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null
      val destination = args.long(ScriptArgKeys.DESTINATION)?.takeIf { it in 0..Int.MAX_VALUE.toLong() } ?: return null
      val reward = args.long(ScriptArgKeys.REWARD) ?: return null
      val days = args.long(ScriptArgKeys.DAYS)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null
      val jobMinutes = args.long(ScriptArgKeys.JOB_MINUTES)?.takeIf { it in 1..Int.MAX_VALUE.toLong() } ?: return null

      return PostTransport(itemId, amount.toInt(), destination.toInt(), reward, days.toInt(), jobMinutes.toInt())
    }

    private fun post(args: ScriptArgs): Post? {
      val itemId = args.long(ScriptArgKeys.ITEM_ID) ?: return null
      val amount = args.long(ScriptArgKeys.AMOUNT) ?: return null
      val coinsEach = args.long(ScriptArgKeys.COINS_EACH) ?: return null
      val days = args.long(ScriptArgKeys.DAYS) ?: return null
      if (amount !in 1..Int.MAX_VALUE.toLong() || days !in 1..Int.MAX_VALUE.toLong()) {
        return null
      }

      return Post(itemId, amount.toInt(), coinsEach, days.toInt())
    }
  }
}
