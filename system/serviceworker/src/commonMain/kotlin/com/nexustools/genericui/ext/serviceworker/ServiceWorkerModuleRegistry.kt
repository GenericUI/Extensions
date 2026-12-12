package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe global registry of composable [ServiceWorkerModule] factories and instances.
 */
object ServiceWorkerModuleRegistry {

    private val lock = KNodePlatformLock()
    private val factoriesById = linkedMapOf<String, () -> ServiceWorkerModule>()

    fun register(module: ServiceWorkerModule) {
        val id = module.moduleId.trim()
        require(id.isNotEmpty()) { "ServiceWorkerModule.moduleId must not be blank." }
        lock.withLock {
            factoriesById[id] = { module }
        }
    }

    fun registerFactory(id: String, factory: () -> ServiceWorkerModule) {
        val normalizedId = id.trim()
        require(normalizedId.isNotEmpty()) { "ServiceWorkerModule id must not be blank." }
        lock.withLock {
            factoriesById[normalizedId] = factory
        }
    }

    fun unregister(moduleId: String): Boolean {
        val normalizedId = moduleId.trim()
        if (normalizedId.isEmpty()) return false
        return lock.withLock {
            factoriesById.remove(normalizedId) != null
        }
    }

    fun createModules(): List<ServiceWorkerModule> {
        val snapshot = lock.withLock { factoriesById.entries.map { it.key to it.value } }
        val modules = ArrayList<ServiceWorkerModule>(snapshot.size)
        for ((registeredId, factory) in snapshot) {
            val module = factory()
            require(module.moduleId.trim() == registeredId) {
                "Factory registered under '$registeredId' produced module with mismatched moduleId '${module.moduleId}'."
            }
            modules.add(module)
        }
        return modules
    }

    fun registeredModuleIds(): List<String> = lock.withLock {
        factoriesById.keys.toList()
    }

    fun clearForTesting() {
        lock.withLock {
            factoriesById.clear()
        }
    }
}
