package com.nuvio.app.core.intelligence

/**
 * Process-scoped owner for local, in-memory intelligence.
 *
 * This deliberately has no persistence, network, account, or media-library dependencies.
 * Its lifetime is the app process; all retained state is bounded by LocalAdaptiveIntelligence.
 */
internal object LocalAdaptiveIntelligenceRuntime {
    val instance: LocalAdaptiveIntelligence = LocalAdaptiveIntelligence()
}
