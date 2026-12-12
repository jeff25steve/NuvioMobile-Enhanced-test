package com.nuvio.app.features.addons

import kotlinx.coroutines.Job

/**
 * Tracks one refresh job per addon manifest.
 *
 * A cancelled or superseded job may finish after a replacement is installed.
 * Completion cleanup is identity-checked so the old job cannot remove the
 * replacement's slot.
 */
internal class AddonRefreshJobs {
    private val lock = Any()
    private val jobs = mutableMapOf<String, Job>()

    fun start(manifestKey: String, job: Job): Boolean {
        val registered = synchronized(lock) {
            val existing = jobs[manifestKey]
            if (existing != null && !existing.isCompleted) {
                false
            } else {
                jobs[manifestKey] = job
                true
            }
        }

        if (!registered) {
            job.cancel()
            return false
        }

        job.invokeOnCompletion {
            synchronized(lock) {
                if (jobs[manifestKey] === job) {
                    jobs.remove(manifestKey)
                }
            }
        }
        job.start()
        return true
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
