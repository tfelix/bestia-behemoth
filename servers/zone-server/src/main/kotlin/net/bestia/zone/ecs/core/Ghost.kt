package net.bestia.zone.ecs.core

/**
 * On the copy of an entity that another node simulates. The copy stands here so that this node's entities can
 * see and aim at it. Nothing here simulates it: [World.query] and [World.each] leave it out.
 *
 * @property ownerNodeId the node whose entity this is
 */
class Ghost(val ownerNodeId: Int) : Component
