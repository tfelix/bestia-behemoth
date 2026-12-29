package net.bestia.loadtest.play

import net.bestia.loadtest.GameConnection
import net.bestia.protocol.ChatCmsgProto.Mode
import net.bestia.protocol.InvestSkillPointCmsgProto.InvestSkillPointCMSG
import net.bestia.protocol.InvestSkillPointCmsgProto.InvestedSkillPoint

/**
 * Gives a new master what somebody has after a few hours of play: some levels, a sword, potions, coins and goods.
 * Once per master, with game master commands, so it needs a login token of a game master.
 */
class Preparing(
  private val avatar: Avatar,
  private val connection: GameConnection,
  private val counters: ActivityCounters,
  /** The settlement to stand in from now on, or null to stay at the start point. */
  private val moveToTown: String?
) : Activity {

  private var isDone = false

  override fun act() {
    if (isDone) {
      return
    }
    isDone = true
    COMMANDS.forEach {
      avatar.say(it, Mode.COMMAND)
      Thread.sleep(COMMAND_PAUSE_MILLIS)
    }
    Thread.sleep(SETTLE_MILLIS)
    // Public chat opens with this skill's second rank.
    val basicSkill = InvestedSkillPoint.newBuilder().setAttackId(BASIC_SKILL).setAmount(2)
    connection.send { investSkillPoint = InvestSkillPointCMSG.newBuilder().addInvestedPoints(basicSkill).build() }
    moveToTown?.let { avatar.say("/mm $it", Mode.COMMAND) }
    val isArmed = takeSwordInHand()
    counters.count(if (isArmed) "prepared" else "NOT prepared")
  }

  private fun takeSwordInHand(): Boolean {
    repeat(EQUIP_TRIES) {
      val sword = avatar.held(Items.NOVICE_SWORD)
      if (sword?.equipped == true) {
        return true
      }
      sword?.let { avatar.equip(it, Items.RIGHT_HAND) }
      Thread.sleep(SETTLE_MILLIS)
    }
    return false
  }

  private companion object {
    const val BASIC_SKILL = 1L
    const val COMMAND_PAUSE_MILLIS = 200L
    const val SETTLE_MILLIS = 3_000L
    const val EQUIP_TRIES = 4
    val COMMANDS = listOf(
      // About level 8, the strongest a wild creature gets near a start town.
      "/exp 400",
      "/item ${Items.NOVICE_SWORD} 1",
      "/item ${Items.NOVICE_HEALTH_POTION} 80",
      "/item ${Items.GOLD_COIN} 3000",
      "/item ${Items.GRAIN} 15",
      "/item ${Items.BREAD} 10"
    )
  }
}
