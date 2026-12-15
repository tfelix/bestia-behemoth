package net.bestia.zone.entity.observe

/**
 * A thing or a person in the world, named so that the name outlives the entity: an entity id is new on every
 * boot. [key] is whatever names one of its [kind] for good.
 */
data class WorldTarget(val kind: Kind, val key: String) {

  enum class Kind { PROP, POI, TOWNSFOLK, GRAVE, CACHE, SETTLEMENT, ENVOY, TEMPLE, LAIR, MASTER, REMAINS, SEAL, SHADE, IDOL, SANCTUARY }

  companion object {

    /** A player's master, by its master id. */
    fun master(masterId: Long): WorldTarget {
      return WorldTarget(Kind.MASTER, masterId.toString())
    }

    /** A world boss, by the feature id of the lair it lives in. */
    fun lair(featureId: Long): WorldTarget {
      return WorldTarget(Kind.LAIR, featureId.toString())
    }

    /** [propId] of a `WorldObjectIdentity`. */
    fun prop(propId: Long): WorldTarget {
      return WorldTarget(Kind.PROP, propId.toString())
    }

    /** By kind name, so a reordered catalogue cannot point at another POI. */
    fun poi(kindName: String, instanceId: Int): WorldTarget {
      return WorldTarget(Kind.POI, "$kindName/$instanceId")
    }

    /** The named grave of a figure of the chronicle, by the figure's index. */
    fun grave(figure: Int): WorldTarget {
      return WorldTarget(Kind.GRAVE, figure.toString())
    }

    /** A fallen soldier on a battlefield or by a ruin, by the site and his number on it. */
    fun remains(site: Int, order: Int): WorldTarget {
      return WorldTarget(Kind.REMAINS, "$site/$order")
    }

    /** The seal a world boss is bound in, by the boss's index in the chronicle. */
    fun seal(monster: Int): WorldTarget {
      return WorldTarget(Kind.SEAL, monster.toString())
    }

    /** The idol in the temple of a town. */
    fun idol(settlement: Int): WorldTarget {
      return WorldTarget(Kind.IDOL, settlement.toString())
    }

    /** The idol at the sanctuary of a cult of the chronicle, by the cult's index. */
    fun sanctuary(cult: Int): WorldTarget {
      return WorldTarget(Kind.SANCTUARY, cult.toString())
    }

    /** The shade of who slew a figure, on the field they fell on, by the fallen figure's index. */
    fun shade(slain: Int): WorldTarget {
      return WorldTarget(Kind.SHADE, slain.toString())
    }

    /** A treasure cache, by the id the world generator gave it. */
    fun cache(cacheId: Long): WorldTarget {
      return WorldTarget(Kind.CACHE, cacheId.toString())
    }

    /** A settlement, by its index in the chronicle. */
    fun settlement(index: Int): WorldTarget {
      return WorldTarget(Kind.SETTLEMENT, index.toString())
    }

    /** An Order's Envoy, by the Order's name and the settlement it stands in. */
    fun envoy(factionName: String, settlementIndex: Int): WorldTarget {
      return WorldTarget(Kind.ENVOY, "$factionName/$settlementIndex")
    }

    /** An Order's temple, by the structure row of its site. */
    fun temple(siteStructureId: Long): WorldTarget {
      return WorldTarget(Kind.TEMPLE, siteStructureId.toString())
    }

    /** [identity] of a `TownsfolkIdentity`. */
    fun townsfolk(identity: Long): WorldTarget {
      return WorldTarget(Kind.TOWNSFOLK, identity.toString())
    }
  }
}
