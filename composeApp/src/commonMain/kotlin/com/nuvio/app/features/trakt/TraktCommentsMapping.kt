package com.nuvio.app.features.trakt

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val INLINE_SPOILER_REGEX = Regex(
    "(?is)\\[spoiler\\].*?\\[/spoiler\\]"
)
private val INLINE_SPOILER_TAG_REGEX = Regex("\\[/?spoiler\\]", RegexOption.IGNORE_CASE)
private val COMMENT_WHITESPACE_REGEX = Regex("\\s+")

/**
 * The caller already runs in a suspend context. Resolve the localized anonymous label only when
 * a displayable comment actually needs it, and at most once per page; do not block the caller
 * or repeat a resource lookup for each anonymous author.
 */
internal suspend fun mapDisplayableTraktComments(
    comments: List<TraktCommentDto>,
    anonymousDisplayName: suspend () -> String,
): List<TraktCommentReview> {
    currentCoroutineContext().ensureActive()
    var fallbackName: String? = null
    val reviews = ArrayList<TraktCommentReview>()
    for (dto in comments) {
        if (dto.comment.isNullOrBlank()) continue
        val authorDisplayName = dto.user?.name?.takeIf { it.isNotBlank() }
            ?: dto.user?.username?.takeIf { it.isNotBlank() }
            ?: (fallbackName ?: anonymousDisplayName().also { fallbackName = it })
        reviews += toReviewModel(dto, authorDisplayName)
    }
    currentCoroutineContext().ensureActive()
    return reviews
}

private fun containsInlineSpoilers(comment: String?): Boolean {
    if (comment.isNullOrBlank()) return false
    return INLINE_SPOILER_REGEX.containsMatchIn(comment)
}

private fun stripInlineSpoilerMarkup(comment: String?): String {
    if (comment.isNullOrBlank()) return ""
    return comment
        .replace(INLINE_SPOILER_TAG_REGEX, "")
        .replace(COMMENT_WHITESPACE_REGEX, " ")
        .trim()
}

private fun toReviewModel(dto: TraktCommentDto, authorDisplayName: String): TraktCommentReview =
    TraktCommentReview(
        id = dto.id,
        authorDisplayName = authorDisplayName,
        authorUsername = dto.user?.username?.takeIf { it.isNotBlank() },
        comment = stripInlineSpoilerMarkup(dto.comment),
        spoiler = dto.spoiler == true,
        containsInlineSpoilers = containsInlineSpoilers(dto.comment),
        review = dto.review == true,
        likes = dto.likes ?: 0,
        rating = dto.userStats?.rating,
        createdAt = dto.createdAt,
        updatedAt = dto.updatedAt,
    )
