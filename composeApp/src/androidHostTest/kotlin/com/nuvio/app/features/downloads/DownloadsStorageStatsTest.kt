package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadsStorageStatsTest {
    @Test
    fun primaryVolumeIdIsExtractedFromTreeDocumentId() {
        assertEquals("primary", externalStorageVolumeId("primary:Download"))
        assertEquals("primary", externalStorageVolumeId("PRIMARY:Movies"))
    }

    @Test
    fun removableVolumeUuidIsPreserved() {
        assertEquals("ABCD-1234", externalStorageVolumeId("ABCD-1234:Movies/Film"))
    }

    @Test
    fun malformedOrPathLikeVolumeIdsAreRejected() {
        assertNull(externalStorageVolumeId(""))
        assertNull(externalStorageVolumeId("primary"))
        assertNull(externalStorageVolumeId(":Download"))
        assertNull(externalStorageVolumeId("../primary:Download"))
        assertNull(externalStorageVolumeId("primary/../../private:Download"))
        assertNull(externalStorageVolumeId("volume id:Download"))
    }
}
