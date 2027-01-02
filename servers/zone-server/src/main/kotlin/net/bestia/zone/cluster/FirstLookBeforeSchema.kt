package net.bestia.zone.cluster

import org.springframework.boot.autoconfigure.orm.jpa.EntityManagerFactoryDependsOnPostProcessor
import org.springframework.stereotype.Component

/** The earlier the first look, the less of the watch is left when the node id is claimed. */
@Component
class FirstLookBeforeSchema : EntityManagerFactoryDependsOnPostProcessor(FirstLookAtNode::class.java)
