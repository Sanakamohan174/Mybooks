package com.bookshelf.videoplayer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private fun v(name: String, folder: String = "/storage/emulated/0/Movies", size: Long = 1, date: Long = 0, dur: Long = 0) =
        VideoItem(name.hashCode().toLong(), "content://media/$name", name, "$folder/$name", folder, folder.substringAfterLast('/'), dur, size, date, 1920, 1080)

    @Test
    fun naturalOrderPutsEpisode2BeforeEpisode10() {
        val names = listOf("Episode 10.mkv", "episode 2.mkv", "Episode 1.mkv", "Episode 02.mkv", "Bonus.mp4")
        val sorted = names.sortedWith { a, b -> Library.naturalCompare(a, b) }
        assertEquals(listOf("Bonus.mp4", "Episode 1.mkv", "episode 2.mkv", "Episode 02.mkv", "Episode 10.mkv"), sorted)
    }

    @Test
    fun naturalCompareIsConsistent() {
        assertTrue(Library.naturalCompare("a1", "a1") == 0)
        assertTrue(Library.naturalCompare("a", "a1") < 0)
        assertTrue(Library.naturalCompare("S01E09", "S01E10") < 0)
        assertTrue(Library.naturalCompare("Video 999999999999999999999", "Video 1000000000000000000000") < 0)
    }

    @Test
    fun groupsByFolderAndSorts() {
        val list = listOf(
            v("b.mp4", "/s/Camera", size = 10),
            v("a.mp4", "/s/Camera", size = 20),
            v("x.mkv", "/s/Download", size = 500),
        )
        val folders = Library.groupByFolder(list)
        assertEquals(2, folders.size)
        val byName = Library.sortFolders(folders, SortOrder(SortKey.NAME, true))
        assertEquals(listOf("Camera", "Download"), byName.map { it.name })
        val bySize = Library.sortFolders(folders, SortOrder(SortKey.SIZE, false))
        assertEquals("Download", bySize.first().name)
        assertEquals(2, byName.first().count)
        assertEquals(30L, byName.first().totalBytes)
    }

    @Test
    fun sortsVideosEveryWay() {
        val list = listOf(v("c", size = 3, date = 1, dur = 9), v("a", size = 1, date = 3, dur = 7), v("b", size = 2, date = 2, dur = 8))
        assertEquals(listOf("a", "b", "c"), Library.sortVideos(list, SortOrder(SortKey.NAME, true)).map { it.name })
        assertEquals(listOf("a", "b", "c"), Library.sortVideos(list, SortOrder(SortKey.DATE, false)).map { it.name })
        assertEquals(listOf("c", "b", "a"), Library.sortVideos(list, SortOrder(SortKey.SIZE, false)).map { it.name })
        assertEquals(listOf("a", "b", "c"), Library.sortVideos(list, SortOrder(SortKey.LENGTH, true)).map { it.name })
    }

    @Test
    fun searchMatchesAllWordsInNameOrFolder() {
        val list = listOf(v("Holiday Goa 2024.mp4", "/s/Camera"), v("Interstellar.mkv", "/s/Movies"), v("goa beach.mp4", "/s/WhatsApp Video"))
        assertEquals(2, Library.search(list, "goa").size)
        assertEquals(1, Library.search(list, "goa  whatsapp").size)
        assertEquals(1, Library.search(list, "INTER").size)
        assertEquals(3, Library.search(list, "  ").size)
    }

    @Test
    fun qualityAndSizeLabels() {
        assertEquals("1080p", Library.qualityLabel(1920, 1080))
        assertEquals("1080p", Library.qualityLabel(1080, 1920))
        assertEquals("4K", Library.qualityLabel(3840, 2160))
        assertEquals("720p", Library.qualityLabel(1280, 720))
        assertEquals("480p", Library.qualityLabel(854, 480))
        assertEquals("360p", Library.qualityLabel(640, 360))
        assertEquals("", Library.qualityLabel(0, 0))
        assertEquals("1.5 GB", Library.formatSize(1_500_000_000))
        assertEquals("700 MB", Library.formatSize(700_000_000))
        assertEquals("512 B", Library.formatSize(512))
    }

    @Test
    fun folderNameFallback() {
        assertEquals("Movies", Library.folderNameOf("/storage/emulated/0/Movies/"))
        assertEquals("Internal storage", Library.folderNameOf("/"))
    }
}
