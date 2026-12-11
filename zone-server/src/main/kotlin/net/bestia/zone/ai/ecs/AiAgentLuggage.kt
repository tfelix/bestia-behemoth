package net.bestia.zone.ai.ecs

/** What an [AiAgent] takes to another node: what it was built from, and what it remembers. */
class AiAgentLuggage(val origin: AiAgentOrigin, val facts: List<CarriedFact>)
