package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.RememberedFact
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.ecs.codec.ComponentPorter
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

/**
 * An agent's goals, actions and plan are code, and every node has the same code. So only its memory travels;
 * the new node builds the agent from its profile and lets it look and plan anew.
 */
@Component
class AiAgentPorter(
  private val profiles: AiProfileRegistry,
  private val factory: AiAgentFactory,
) : ComponentPorter<AiAgent> {

  override val type: KClass<AiAgent> = AiAgent::class

  override fun pack(component: AiAgent): Any {
    val origin = checkNotNull(component.origin) { "Agent '${component.name}' was not built by the factory" }

    return AiAgentLuggage(origin, component.memory.facts().mapNotNull(::carried))
  }

  override fun unpack(world: World, id: EntityId, luggage: Any) {
    luggage as AiAgentLuggage
    val origin = luggage.origin
    val agent = factory.create(profiles.getOrThrow(origin.profileId), origin.defaultAttack, origin.aspd, origin.home, origin.config)

    // After `create`: the profile's own facts are in memory under their real keys, and stay under them.
    luggage.facts.forEach { agent.memory.restore(RememberedFact(it.name, ValueCodec.decode(it.value), it.remainingTime)) }
    world.add(id, agent)
  }

  /** Null for a fact that cannot travel. It is forgotten, and perception finds it again or it was not needed. */
  private fun carried(fact: RememberedFact): CarriedFact? {
    val value = runCatching { ValueCodec.encode(fact.value) }.getOrNull() ?: return null

    return CarriedFact(fact.name, value, fact.remainingTime)
  }
}
