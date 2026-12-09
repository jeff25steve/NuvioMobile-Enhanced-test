package com.nuvio.app.features.calendar

private const val AMBIGUOUS_SIBLING_ID = "__ambiguous__"

internal fun validCalendarSiblingIds(
    siblingsById: Map<String, Set<String>>,
    contentId: String,
): Set<String> {
    val siblings = siblingsById[contentId].orEmpty()
    if (AMBIGUOUS_SIBLING_ID in siblings) return setOf(contentId)
    return siblings.asSequence()
        .filter { siblingId ->
            siblingId != AMBIGUOUS_SIBLING_ID &&
                AMBIGUOUS_SIBLING_ID !in siblingsById[siblingId].orEmpty()
        }
        .toMutableSet()
        .apply { add(contentId) }
}
