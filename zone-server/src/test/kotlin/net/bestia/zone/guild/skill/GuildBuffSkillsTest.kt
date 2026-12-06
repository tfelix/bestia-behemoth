package net.bestia.zone.guild.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.RecordingSkillWorld
import net.bestia.zone.casting.SkillContextFixture
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.guild.GuildSkillCooldownSMSG
import net.bestia.zone.identity.ecs.GuildMembership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Emergency Move, Guild Regeneration and Restoration: what each does to the guild around the caster. */
class GuildBuffSkillsTest {

  private val tree = GuildSkillTree().apply {
    load(
      listOf(
        GuildSkillNode(skillId = MOVE_ID, identifier = "EMERGENCY_MOVE", maxLevel = 1),
        GuildSkillNode(skillId = REGENERATION_ID, identifier = "GUILD_REGENERATION", maxLevel = 3),
        GuildSkillNode(skillId = RESTORATION_ID, identifier = "RESTORATION", maxLevel = 1),
      )
    )
  }
  private val cooldowns = GuildSkillCooldowns()
  private val move = EmergencyMove(tree, cooldowns)
  private val regeneration = GuildRegeneration(tree, cooldowns)
  private val restoration = Restoration(tree, cooldowns)

  private val caster = BattleContextFixture.ATTACKER_ID
  private val membership = GuildMembership(GUILD, taxPercent = 5, mayUseGuildSkills = true)
  private val world = RecordingSkillWorld().putPosition(caster, CENTRE).putMembership(caster, membership)

  @Test
  fun `Emergency Move hastes the members within 15 m for a minute's cooldown`() {
    move.execute(SkillContextFixture.skillCtx(world = world, skillId = MOVE_ID, skillLevel = 1))

    assertEquals(
      RecordingSkillWorld.GuildEffect(GUILD, CENTRE, 15, StatusEffectId.EMERGENCY_MOVE.id, 1),
      world.guildEffects.single(),
    )
    assertEquals(GUILD to GuildSkillCooldownSMSG(MOVE_ID, 60_000), world.guildMessages.single())
  }

  @Test
  fun `Guild Regeneration is applied at the level it is cast at`() {
    regeneration.execute(SkillContextFixture.skillCtx(world = world, skillId = REGENERATION_ID, skillLevel = 3))

    assertEquals(
      RecordingSkillWorld.GuildEffect(GUILD, CENTRE, 30, StatusEffectId.GUILD_REGENERATION.id, 3),
      world.guildEffects.single(),
    )
    assertEquals(GUILD to GuildSkillCooldownSMSG(REGENERATION_ID, 300_000), world.guildMessages.single())
  }

  @Test
  fun `Restoration heals 90 percent of the members within 30 m`() {
    restoration.execute(SkillContextFixture.skillCtx(world = world, skillId = RESTORATION_ID, skillLevel = 1))

    assertEquals(RecordingSkillWorld.GuildRestoration(GUILD, CENTRE, 30, 90), world.guildRestorations.single())
    assertEquals(GUILD to GuildSkillCooldownSMSG(RESTORATION_ID, 180_000), world.guildMessages.single())
  }

  @Test
  fun `a caster with no position lands nothing`() {
    val nowhere = RecordingSkillWorld().putMembership(caster, membership)

    restoration.execute(SkillContextFixture.skillCtx(world = nowhere, skillId = RESTORATION_ID, skillLevel = 1))

    assertTrue(nowhere.guildRestorations.isEmpty())
  }

  @Test
  fun `each of the three keeps a cooldown of its own`() {
    move.execute(SkillContextFixture.skillCtx(world = world, skillId = MOVE_ID, skillLevel = 1))

    val ecs = testWorld()
    val member = ecs.createEntity { id -> add(id, membership) }

    assertEquals(OpError.GUILD_SKILL_COOLDOWN, move.checkCastStart(ecs, member, 1))
    assertNull(regeneration.checkCastStart(ecs, member, 1))
    assertNull(restoration.checkCastStart(ecs, member, 1))
  }

  private companion object {
    const val GUILD = 1L
    const val MOVE_ID = 9015L
    const val REGENERATION_ID = 9017L
    const val RESTORATION_ID = 9018L
    val CENTRE = Vec3L(10, 20, 0)
  }
}
