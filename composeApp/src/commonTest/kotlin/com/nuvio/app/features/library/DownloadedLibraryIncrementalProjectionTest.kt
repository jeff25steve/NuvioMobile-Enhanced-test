package com.nuvio.app.features.library
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import kotlin.test.*
import kotlin.random.Random

class DownloadedLibraryIncrementalProjectionTest {
    private fun title(id: String, type: String = "series") =
        LibraryItem(id, type, id, savedAtEpochMs = 1L)

    private fun download(id: String, parent: String, status: DownloadStatus, ep: Int? = null, type: String = if (ep == null) "movie" else "series") =
        DownloadItem(id=id, contentType="video", parentMetaId=parent, parentMetaType=type,
            videoId=id, title=parent, seasonNumber=ep?.let { 1 }, episodeNumber=ep,
            streamTitle="stream", providerName="fixture", fileName="$id.mkv",
            status=status, downloadedBytes=25L,totalBytes=100L,createdAtEpochMs=1L,updatedAtEpochMs=1L)

    @Test fun progressChangesOnlyExactAffectedTitleAndRetainsOtherCards() {
        val sections=listOf(LibrarySection("a","A",listOf(title("one"),title("two"),title("movie","movie"),title("done"))))
        val values=listOf(download("a","one",DownloadStatus.Downloading,2),
            download("b","one",DownloadStatus.Completed,1),download("c","two",DownloadStatus.Paused,1),
            download("d","movie",DownloadStatus.Failed),download("e","done",DownloadStatus.Completed,1))
        val cache=DownloadedLibraryProjectionCache()
        cache.updateDownloads(values)
        val before=cache.project(sections)
        val next=values.toMutableList().also { it[0]=it[0].copy(downloadedBytes=75L,updatedAtEpochMs=2L) }
        cache.updateDownloads(next)
        val after=cache.project(sections)
        assertEquals(projectDownloadedLibrary(sections,next),after)
        assertNotSame(before.activeEntries[0],after.activeEntries[0])
        assertSame(before.activeEntries[1],after.activeEntries[1])
        assertSame(before.activeEntries[2],after.activeEntries[2])
        assertSame(next[3],after.activeEntries[2].activeCard.movieDownload)
        assertSame(before.completedSections,after.completedSections)
        assertEquals(listOf(1f, 0.75f),after.activeEntries[0].activeCard.segmentProgresses)
        assertSame(after.activeEntries,cache.project(sections).activeEntries)
    }

    @Test fun oversizedProjectionUsesExactUncachedFallback() {
        val sections=listOf(LibrarySection("a","A",listOf(title("one"),title("two"))))
        val values=listOf(download("a","one",DownloadStatus.Downloading,1),download("b","two",DownloadStatus.Paused,1))
        val cache=DownloadedLibraryProjectionCache(maxMemoTitles=1)
        cache.updateDownloads(values)
        val first=cache.project(sections)
        val next=values.toMutableList().also { it[0]=it[0].copy(downloadedBytes=80L) }
        cache.updateDownloads(next)
        val after=cache.project(sections)
        assertEquals(projectDownloadedLibrary(sections,next),after)
        assertNotSame(first.activeEntries[1],after.activeEntries[1])
    }

    @Test fun hiddenRetirementAndSourceReplacementDoNotReassociateOldRows() {
        val original=title("shared","movie")
        val sections=listOf(LibrarySection("a","A",listOf(original,title("completed"))))
        val old=download("shared-id","shared",DownloadStatus.Downloading)
        val complete=download("done","completed",DownloadStatus.Completed,1)
        val cache=DownloadedLibraryProjectionCache()
        cache.updateDownloads(listOf(old,complete))
        val previous=cache.project(sections)
        // No project call between successive hidden-tab inventory changes.
        cache.updateDownloads(listOf(old.copy(downloadedBytes=80L),complete))
        cache.updateDownloads(listOf(complete))
        val replacement=old.copy(downloadedBytes=4L,status=DownloadStatus.Failed)
        cache.updateDownloads(listOf(replacement,complete))
        val replacementTitle=original.copy(name="Replacement",poster="new-artwork")
        val replacementSections=listOf(LibrarySection("a","A",listOf(replacementTitle,title("completed"))))
        val next=cache.project(replacementSections)
        assertSame(replacementTitle,next.activeEntries.single().libraryItem)
        assertSame(replacement,next.activeEntries.single().activeCard.movieDownload)
        assertEquals("new-artwork",next.activeEntries.single().activeCard.poster)
        assertSame(old,previous.activeEntries.single().activeCard.movieDownload)
        assertSame(original,previous.activeEntries.single().libraryItem)
        val freshOwner=DownloadedLibraryProjectionCache()
        freshOwner.updateDownloads(emptyList())
        assertTrue(freshOwner.project(replacementSections).activeEntries.isEmpty())
    }

    @Test fun replacementOrderRetirementAndAliasChangesMatchCanonicalProjection() {
        val random=Random(471)
        val types=listOf("movie","series","tv","anime","film")
        var sections=listOf(LibrarySection("a","A",List(30){title("id"+it%10,types[it%types.size])}),
            LibrarySection("b","B",List(10){title("id"+it,types[it%types.size])}))
        var next=List(35){i->download("d"+i,"id"+i%10,DownloadStatus.entries.random(random),
            if(i%3==0)null else i%7,types[i%types.size])}
        val cache=DownloadedLibraryProjectionCache()
        repeat(300){step->
            next=when(step%8) {
                0->next.shuffled(random)
                1->next.map { it.copy() }
                2->if(next.isEmpty())next else next.drop(1)
                3->next+download("new"+step,"id"+random.nextInt(10),DownloadStatus.Downloading,1,types.random(random))
                4->next.mapIndexed { i,d->if(i==0)d.copy(parentMetaId="id"+random.nextInt(10),parentMetaType=types.random(random)) else d }
                5->next.mapIndexed { i,d->if(i==0)d.copy(status=DownloadStatus.entries.random(random),downloadedBytes=step.toLong()) else d }
                6->next.mapIndexed { i,d->if(i==0)d.copy(episodeNumber=random.nextInt(10),seasonNumber=1,title="Changed") else d }
                else->next
            }
            if(step%17==0)sections=sections.reversed().map { it.copy(items=it.items.shuffled(random)) }
            cache.updateDownloads(next)
            if(step%11==0) return@repeat
            assertEquals(projectDownloadedLibrary(sections,next),cache.project(sections),"step $step")
        }
        cache.updateDownloads(emptyList())
        assertEquals(projectDownloadedLibrary(sections,emptyList()),cache.project(sections))
    }
}
