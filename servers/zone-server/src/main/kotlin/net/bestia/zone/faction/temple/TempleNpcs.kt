package net.bestia.zone.faction.temple

import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The people serving at the standing temples. Like the temples, they are not stored: every boot raises them again.
 * One who is killed comes back an hour later while its temple stands; all leave when it is razed. Tick thread only.
 */
@Service
class TempleNpcs(
  private val temples: TempleRegistry,
  private val bestias: BestiaCatalogue,
  /** `@Lazy`, because the spawner reaches the skills through the AI, and the Order's skills reach the temples. */
  @Lazy private val spawner: BestiaEntitySpawner,
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** Who stands at one post now, or when a fallen one comes back. */
  private class Post(var entityId: EntityId?, var backAt: Instant? = null)

  private val posts = HashMap<TempleNpc, Post>()

  fun raise(world: World, temple: Temple) {
    for (role in TempleNpc.Role.entries) {
      val npc = TempleNpc(temple.siteStructureId, role)
      posts[npc] = Post(spawn(world, temple, npc))
    }
  }

  /** Marks who fell, and calls back those whose time is up. */
  fun watch(world: World) {
    val now = clock.instant()

    for ((npc, post) in posts) {
      val standing = post.entityId
      if (standing != null && (!world.isAlive(standing) || world.has(standing, Dead::class))) {
        post.entityId = null
        post.backAt = now.plus(Duration.ofMinutes(config.temples.npcReturnMinutes))
      }
      val temple = temples.of(npc.siteStructureId)?.takeIf { it.standing } ?: continue
      if (post.backAt?.isAfter(now) == false) {
        post.entityId = spawn(world, temple, npc)
        post.backAt = null
      }
    }
  }

  /** The temple is simulated by another node now: [watch] must not call its people back here. */
  fun forget(siteStructureId: Long) {
    posts.keys.removeIf { it.siteStructureId == siteStructureId }
  }

  /** The temple was razed: its people leave with it. */
  fun dismiss(world: World, siteStructureId: Long) {
    val leaving = posts.keys.filter { it.siteStructureId == siteStructureId }
    for (npc in leaving) {
      posts.remove(npc)?.entityId?.let { if (world.isAlive(it)) world.destroy(it) }
    }
  }

  private fun spawn(world: World, temple: Temple, npc: TempleNpc): EntityId {
    val id = spawner.spawnMob(world, bestias.byIdentifier(npc.role.species).id, npc.role.standingAt(temple), persistent = false)
    world.add(id, npc)
    world.add(id, OrderNpc)
    world.add(id, FactionOwned(temple.faction))
    world.add(id, ScriptComponent(scriptOf(npc.role)))

    return id
  }

  private fun scriptOf(role: TempleNpc.Role): String {
    val script = when (role) {
      TempleNpc.Role.PRIEST -> PriestScript::class
      TempleNpc.Role.QUARTERMASTER -> QuartermasterScript::class
    }

    return checkNotNull(script.simpleName)
  }
}
