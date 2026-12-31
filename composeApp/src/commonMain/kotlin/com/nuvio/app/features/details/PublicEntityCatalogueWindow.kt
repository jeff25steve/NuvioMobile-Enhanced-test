package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityBrowseData
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbEntityRail
import com.nuvio.app.features.tmdb.TmdbEntityRailType

internal enum class PublicEntityPageAction { NEXT, PREVIOUS, FIRST, RETRY }

private const val PUBLIC_ENTITY_PAGE_SIZE = 100
private const val PUBLIC_ENTITY_CURSOR_HISTORY = 128

internal data class PublicEntityPageIntent(
    val page: PublicCreditPageRequest,
    val history: List<PublicCreditPageCursor?>,
    val historyTruncated: Boolean,
)

/** Only the current bounded remote page is retained. The initial local rail remains unchanged. */
internal data class PublicEntityWindow(
    val initialInfo: PublicCreditPageInfo?,
    val items: List<MetaPreview>? = null,
    val currentAfter: PublicCreditPageCursor? = null,
    val nextCursor: PublicCreditPageCursor? = initialInfo?.nextCursor,
    val canNext: Boolean = initialInfo == null || initialInfo.nextCursor != null,
    val history: List<PublicCreditPageCursor?> = emptyList(),
    val historyTruncated: Boolean = false,
    val failedIntent: PublicEntityPageIntent? = null,
) {
    val failed: Boolean get() = failedIntent != null
    val exhausted: Boolean get() = !canNext && !failed
    val canPrevious: Boolean get() = items != null && (history.isNotEmpty() || !historyTruncated)
    val canFirst: Boolean get() = items != null
    val initialUnknown: Boolean get() = items == null && initialInfo == null

    companion object {
        fun initial(info: PublicCreditPageInfo?) = PublicEntityWindow(info)
    }
}

/** An in-flight request is an exact identity, not merely an equal cursor. */
internal class PublicEntityNavigationRequest(
    val media: PublicCreditMedia,
    val intent: PublicEntityPageIntent,
) {
    val page: PublicCreditPageRequest get() = intent.page
}

internal data class PublicEntityNavigationAdmission(
    val catalogue: PublicEntityCatalogue,
    val request: PublicEntityNavigationRequest?,
)

internal data class PublicEntityCatalogue(
    val source: CreditSource,
    val kind: CreditKind,
    val windows: Map<PublicCreditMedia, PublicEntityWindow>,
    val inFlight: PublicEntityNavigationRequest? = null,
) {
    fun begin(media: PublicCreditMedia, action: PublicEntityPageAction): PublicEntityNavigationAdmission? {
        if (inFlight != null) return null
        val window = windows[media] ?: return null
        if (action == PublicEntityPageAction.FIRST ||
            action == PublicEntityPageAction.PREVIOUS && window.history.isEmpty() && !window.historyTruncated
        ) {
            if (window.items == null) return null
            return PublicEntityNavigationAdmission(withWindow(media, PublicEntityWindow.initial(window.initialInfo)), null)
        }
        val intent = when (action) {
            PublicEntityPageAction.NEXT -> {
                if (!window.canNext || window.failed) return null
                val history = if (window.items == null) window.history else window.history + listOf(window.currentAfter)
                PublicEntityPageIntent(
                    PublicCreditPageRequest(PUBLIC_ENTITY_PAGE_SIZE, media, window.nextCursor),
                    history.takeLast(PUBLIC_ENTITY_CURSOR_HISTORY),
                    window.historyTruncated || history.size > PUBLIC_ENTITY_CURSOR_HISTORY,
                )
            }
            PublicEntityPageAction.PREVIOUS -> {
                if (!window.canPrevious || window.history.isEmpty()) return null
                PublicEntityPageIntent(
                    PublicCreditPageRequest(PUBLIC_ENTITY_PAGE_SIZE, media, window.history.last()),
                    window.history.dropLast(1),
                    window.historyTruncated,
                )
            }
            PublicEntityPageAction.RETRY -> window.failedIntent ?: return null
            PublicEntityPageAction.FIRST -> return null
        }
        val request = PublicEntityNavigationRequest(media, intent)
        return PublicEntityNavigationAdmission(
            withWindow(media, window.copy(failedIntent = null)).copy(inFlight = request),
            request,
        )
    }

    fun finish(request: PublicEntityNavigationRequest, page: PublicCreditPage?): PublicEntityCatalogue {
        if (inFlight !== request) return this
        val window = windows[request.media] ?: return copy(inFlight = null)
        val valid = page?.takeIf { candidate ->
            candidate.credits.titles.all { it.type == request.media.type } &&
                candidate.credits.titles.size <= request.page.size &&
                (candidate.nextCursor == null || candidate.nextCursor.isValid() &&
                    (request.page.after == null || publicCreditCursorOrder.compare(candidate.nextCursor, request.page.after) > 0))
        }
        if (valid == null) return withWindow(request.media, window.copy(failedIntent = request.intent)).copy(inFlight = null)
        val updated = window.copy(
            items = valid.credits.titles.distinctBy { it.id },
            currentAfter = request.page.after,
            nextCursor = valid.nextCursor,
            canNext = valid.nextCursor != null,
            history = request.intent.history,
            historyTruncated = request.intent.historyTruncated,
            failedIntent = null,
        )
        return withWindow(request.media, updated).copy(inFlight = null)
    }

    fun cancel(request: PublicEntityNavigationRequest): PublicEntityCatalogue =
        if (inFlight === request) copy(inFlight = null) else this

    private fun withWindow(media: PublicCreditMedia, window: PublicEntityWindow): PublicEntityCatalogue =
        copy(windows = windows + (media to window))
}

/** Exact current page publication and exact current item, not an earlier equal-looking page. */
internal fun admitPublicEntityWindowItem(
    current: PublicEntityWindow?,
    rendered: PublicEntityWindow,
    requested: MetaPreview,
): MetaPreview? =
    if (current === rendered) current.items?.firstOrNull { it === requested } else null

internal fun TmdbEntityMediaType.publicCreditMedia(): PublicCreditMedia =
    if (this == TmdbEntityMediaType.MOVIE) PublicCreditMedia.MOVIE else PublicCreditMedia.SERIES

private fun PublicCreditMedia.entityMediaType(): TmdbEntityMediaType =
    if (this == PublicCreditMedia.MOVIE) TmdbEntityMediaType.MOVIE else TmdbEntityMediaType.TV

/** Preserve the existing featured rails. Mark or expose only their typed all-title route. */
internal fun PublicEntityCatalogue.featuredData(data: TmdbEntityBrowseData): TmdbEntityBrowseData {
    if (data.header.id != 0) return data
    val rails = data.rails.map { rail ->
        if (rail.railType == TmdbEntityRailType.RECENT) {
            rail.copy(hasMore = windows[rail.mediaType.publicCreditMedia()]?.canNext == true)
        } else rail
    }.toMutableList()
    for ((media, window) in windows) {
        if (window.canNext && rails.none { it.railType == TmdbEntityRailType.RECENT && it.mediaType == media.entityMediaType() }) {
            // A saturated/failed first page must not hide an entire requested
            // media type; the explicit catalogue action can still verify it.
            rails.add(TmdbEntityRail(media.entityMediaType(), TmdbEntityRailType.RECENT, emptyList(), hasMore = true))
        }
    }
    return data.copy(rails = rails)
}

internal fun mergeInitialPublicEntitySupplement(base: PublicCredits, newer: PublicCredits): PublicCredits {
    val occupied = base.titles.mapTo(mutableSetOf()) { it.type to it.id }
    return base.copy(
        titles = base.titles + newer.titles.filter { occupied.add(it.type to it.id) },
        description = base.description ?: newer.description,
        place = base.place ?: newer.place,
    )
}
