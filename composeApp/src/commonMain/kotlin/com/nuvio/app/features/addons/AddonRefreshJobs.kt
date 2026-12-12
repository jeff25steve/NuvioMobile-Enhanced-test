package com.nuvio.app.features.addons

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Job

/**
 * Tracks one refresh job per addon manifest.
 *
 * A cancelled or superseded job may finish after a replacement is installed.
 * Completion cleanup is identity-checked so the old job cannot remove the
 * replacement's slot.
 */
internal class AddonRefreshJobs {
    private val lock = SynchronizedObject()
    private val jobs = mutableMapOf<String, Job>()

    fun register(manifestKey: String, job: Job): Boolean {
        var attachCompletionHandler = false
        val registered = synchronized(lock) {
            val existing = jobs[manifestKey]
            when {
                job.isCompleted -> false
                existing === job -> true
                existing != null && !existing.isCompleted -> false
                else -> {
                    jobs[manifestKey] = job
                    attachCompletionHandler = true
                    true
                }
            }
        }

        if (!registered) {
            job.cancel()
            return false
        }

        if (attachCompletionHandler) {
            job.invokeOnCompletion {
                synchronized(lock) {
                    if (jobs[manifestKey] === job) {
                        jobs.remove(manifestKey)
                    }
                }
            }
        }
        return true
    }

    fun start(manifestKey: String, job: Job): Boolean {
        if (!register(manifestKey, job)) return false
        return job.start()
    }

    fun cancelAll() {
        val active = synchronized(lock) {
            jobs.values.toList().also { jobs.clear() }
        }
        active.forEach(Job::cancel)
    }

    fun isCurrent(manifestKey: String, job: Job): Boolean = synchronized(lock) {
        jobs[manifestKey] === job && job.isActive
    }
}
