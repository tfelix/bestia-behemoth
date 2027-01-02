package net.bestia.zone.boot

import net.bestia.zone.sync.dirtyableComponentTypes
import org.springframework.beans.factory.config.BeanFactoryPostProcessor
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.stereotype.Component
import kotlin.concurrent.thread

/**
 * Scans for the syncable component types while Spring starts. The scan takes about a second, and the beans that
 * need it come seconds later; one that comes too early waits for it.
 */
@Component
class SyncTypeScanAhead : BeanFactoryPostProcessor {

  override fun postProcessBeanFactory(beanFactory: ConfigurableListableBeanFactory) {
    thread(name = "sync-type-scan", isDaemon = true) { dirtyableComponentTypes }
  }
}
