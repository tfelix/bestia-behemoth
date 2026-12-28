package net.bestia.zone.cluster.presence

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import kotlin.reflect.KClass

/** Sets [component] on the master [accountId] plays, or takes the component of type [removed] off it. */
data class MasterPatch(
  val accountId: AccountId,
  val masterId: Long,
  val component: Component?,
  val removed: String?,
) : ChangeForOwner {

  /** Where the master is played. That may be a copy, whose next image would undo a change made to it alone. */
  fun applyWherePlayed(world: World, masterEntityId: EntityId) {
    applyTo(world, masterEntityId)
    ChangeForOwner.owe(world, masterEntityId, this)
  }

  override fun applyTo(world: World, entityId: EntityId) {
    component?.let { world.add(entityId, it) }
    removed?.let { world.remove(entityId, typeOf(it)) }
  }

  @Suppress("UNCHECKED_CAST")
  private fun typeOf(className: String): KClass<out Component> {
    return Class.forName(className).kotlin as KClass<out Component>
  }

  companion object {

    /** @param component null takes what the master has of [type] off it */
    fun <T : Component> of(accountId: AccountId, masterId: Long, type: KClass<T>, component: T?): MasterPatch {
      return MasterPatch(accountId, masterId, component, removed = type.java.name.takeIf { component == null })
    }
  }
}
