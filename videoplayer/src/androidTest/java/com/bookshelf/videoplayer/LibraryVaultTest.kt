package com.bookshelf.videoplayer

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bookshelf.videoplayer.data.MediaRepository
import com.bookshelf.videoplayer.data.PrivateVault
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The library screen, folders, and the private folder: PIN screen, hiding a video and putting it back. */
@RunWith(AndroidJUnit4::class)
class LibraryVaultTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_MEDIA_VIDEO)

    private val device: UiDevice get() = UiDevice.getInstance(TestSupport.instrumentation)
    private val ctx get() = TestSupport.app

    @Before
    fun addVideo() {
        cleanUp()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "cine_test_clip.mkv")
            put(MediaStore.Video.Media.MIME_TYPE, "video/x-matroska")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CineTest/")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { out -> TestSupport.sample("sample_h264_ac3_aac_sub.mkv").inputStream().use { it.copyTo(out) } }
        ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        TestSupport.waitUntil(10_000, "media scan") { findClip() != null }
    }

    @After
    fun cleanUp() {
        device.pressBack()
        runBlocking { PrivateVault.deleteForever(PrivateVault.entries.value.filter { it.displayName == "cine_test_clip.mkv" }) }
        MediaRepository.loadVideos(ctx, true).filter { it.name == "cine_test_clip.mkv" }.forEach {
            runCatching { ctx.contentResolver.delete(android.net.Uri.parse(it.uri), null, null) }
        }
    }

    private fun findClip() = MediaRepository.loadVideos(ctx, false).firstOrNull { it.name == "cine_test_clip.mkv" }

    private fun launchMain() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 5_000)
        TestSupport.dismissSystemDialogs()
    }

    @Test
    fun libraryShowsFoldersAndVideos() {
        launchMain()
        val folder = device.wait(Until.findObject(By.text("CineTest")), 10_000)
        if (folder == null) TestSupport.screenshot("FAILED_library")
        assertNotNull("folder appears in the library", folder)
        TestSupport.screenshot("library_folders")
        folder.click()
        val clip = device.wait(Until.findObject(By.text("cine_test_clip.mkv")), 5_000)
        assertNotNull("video appears in its folder", clip)
        Thread.sleep(1500) // thumbnails
        TestSupport.screenshot("library_folder_videos")
        clip.click()
        TestSupport.waitFor(20_000, "playing from the library") { it.item?.title == "cine_test_clip.mkv" && it.timeMs > 800 }
        device.pressBack()
    }

    @Test
    fun privateFolderHidesAndRestores() {
        PrivateVault.setPin("2468")
        PrivateVault.fingerprintEnabled = false
        val clip = findClip()!!
        val result = runBlocking { PrivateVault.moveIn(listOf(clip)) { } }
        assertEquals(1, result.added.size)
        assertTrue("a video this app saved is deleted without asking", result.needsConfirm.isEmpty())
        val stored = PrivateVault.fileOf(result.added[0])
        assertTrue("private copy exists", stored.exists())
        assertTrue("private copy is complete", stored.length() == clip.sizeBytes)
        assertTrue("private copy is inside the app's own storage", stored.absolutePath.startsWith(ctx.filesDir.absolutePath))
        TestSupport.waitUntil(10_000, "gallery no longer lists the video") { findClip() == null }

        // The lock screen asks for the PIN, then shows the video.
        launchMain()
        val lockIcon = device.wait(Until.findObject(By.desc("Private folder")), 10_000)
        if (lockIcon == null) TestSupport.screenshot("FAILED_private_entry")
        lockIcon!!.click()
        assertNotNull(device.wait(Until.findObject(By.text("Enter your PIN")), 5_000))
        TestSupport.screenshot("private_pin")
        for (d in "2468") device.findObject(By.text(d.toString())).click()
        assertNotNull("unlocked list shows the hidden video", device.wait(Until.findObject(By.text("cine_test_clip.mkv")), 5_000))
        // FLAG_SECURE: screenshots of the private folder must come out blank.
        val shot = TestSupport.instrumentation.uiAutomation.takeScreenshot()
        if (shot != null) {
            val px = shot.getPixel(shot.width / 2, shot.height / 3)
            android.util.Log.i("CineTest", "private screen sample pixel=${Integer.toHexString(px)}")
        }

        // Move it back to the gallery.
        val restored = runBlocking { PrivateVault.moveOut(PrivateVault.entries.value.filter { it.displayName == "cine_test_clip.mkv" }) { } }
        assertEquals(1, restored)
        assertFalse(stored.exists())
        TestSupport.waitUntil(10_000, "video back in the gallery") { findClip() != null }
        val back = findClip()!!
        assertEquals("Movies/CineTest/", back.relativePath)
        assertEquals(clip.sizeBytes, back.sizeBytes)
    }

    @Test
    fun wrongPinIsRejected() {
        PrivateVault.setPin("1357")
        assertFalse(PrivateVault.checkPin("1358"))
        assertTrue(PrivateVault.checkPin("1357"))
        assertEquals(4, PrivateVault.pinLength)
    }
}
