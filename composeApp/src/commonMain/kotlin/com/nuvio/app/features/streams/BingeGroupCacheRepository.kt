package com.nuvio.app.features.streams

object BingeGroupCacheRepository {

    fun save(contentId: String, bingeGroup: String, filename: String? = null, infoHash: String? = null) {
        BingeGroupCacheStorage.update(
            mapOf(
                hashedKey(contentId) to bingeGroup,
                filenameHashedKey(contentId) to filename?.takeIf { it.isNotBlank() },
                infoHashHashedKey(contentId) to infoHash?.takeIf { it.isNotBlank() },
            ),
        )
    }

    fun get(contentId: String): String? {
        return BingeGroupCacheStorage.load(hashedKey(contentId))
    }

    fun getFilename(contentId: String): String? {
        return BingeGroupCacheStorage.load(filenameHashedKey(contentId))
    }

    fun getInfoHash(contentId: String): String? {
        return BingeGroupCacheStorage.load(infoHashHashedKey(contentId))
    }

    fun remove(contentId: String) {
        BingeGroupCacheStorage.update(
            mapOf(
                hashedKey(contentId) to null,
                filenameHashedKey(contentId) to null,
                infoHashHashedKey(contentId) to null,
            ),
        )
    }

    private fun hashedKey(contentId: String): String {
        val hash = contentId.fold(0L) { acc, c -> acc * 31 + c.code }.toULong()
        return "binge_group_$hash"
    }

    private fun filenameHashedKey(contentId: String): String {
        val hash = contentId.fold(0L) { acc, c -> acc * 31 + c.code }.toULong()
        return "binge_group_fn_$hash"
    }

    private fun infoHashHashedKey(contentId: String): String {
        val hash = contentId.fold(0L) { acc, c -> acc * 31 + c.code }.toULong()
        return "binge_group_ih_$hash"
    }
}
