package net.bestia.zone.cluster

import org.springframework.boot.autoconfigure.orm.jpa.EntityManagerFactoryDependsOnPostProcessor
import org.springframework.stereotype.Component

/** Hibernate updates the schema when it starts, so the boot lock must be held before that. */
@Component
class BootLockBeforeSchema : EntityManagerFactoryDependsOnPostProcessor(BootLock::class.java)
