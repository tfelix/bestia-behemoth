package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.geometry.Vec3L

/** What [AiAgentFactory] built an agent from. Enough to build the same agent on another node. */
data class AiAgentOrigin(
  val profileId: String,
  val defaultAttack: DefaultAttack,
  val aspd: Int,
  val home: Vec3L,
  val config: AiConfig?,
)
