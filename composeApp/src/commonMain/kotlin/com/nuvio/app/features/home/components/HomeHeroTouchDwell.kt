package com.nuvio.app.features.home.components

/** A gesture invalidates an already scheduled dwell even if down and up coalesce into one frame. */
internal data class HomeHeroTouchDwell(
    val touching: Boolean = false,
    val generation: Long = 0L,
) {
    fun withTouch(touching: Boolean): HomeHeroTouchDwell =
        if (this.touching == touching) this else HomeHeroTouchDwell(touching, generation + 1L)

    /** Renew dwell for a direct indicator selection, including non-touch accessibility actions. */
    fun restart(): HomeHeroTouchDwell = copy(generation = generation + 1L)

    fun canAdvance(scheduledGeneration: Long): Boolean =
        !touching && generation == scheduledGeneration
}
