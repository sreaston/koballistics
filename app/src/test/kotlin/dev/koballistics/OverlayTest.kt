package dev.koballistics

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.koballistics.core.LatLon
import dev.koballistics.core.Pin
import dev.koballistics.core.Spot
import dev.koballistics.core.toMap
import dev.koballistics.data.Overlay
import dev.koballistics.data.OverlayPictures
import dev.koballistics.data.Store
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 35])
class OverlayTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun saved(width: Int, height: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return folder.newFile("Game map.png").apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun `a picture is copied, and outlasts the original`() {
        val pictures = OverlayPictures(File(folder.root, "copies"))
        val original = saved(400, 300)
        val overlay = pictures.import(app.contentResolver, Uri.fromFile(original), 7)
        original.delete()
        assertEquals(400 to 300, overlay.width to overlay.height)
        val copy = pictures.load(7)!!
        assertEquals(400 to 300, copy.width to copy.height)
        assertTrue(Color.red(copy.getPixel(200, 150)) > 230)
        pictures.delete(7)
        assertNull(pictures.load(7))
    }

    @Test fun `a huge picture is made smaller, in proportion`() {
        val overlay = OverlayPictures(File(folder.root, "copies")).import(app.contentResolver, Uri.fromFile(saved(5000, 2500)), 8)
        assertTrue("${overlay.width}", overlay.width in 1024..2048)
        assertEquals(overlay.width / 2.0, overlay.height.toDouble(), 1.0)
    }

    @Test fun `what is no picture is refused`() {
        val text = folder.newFile("notes.txt").apply { writeText("Mossy Hollow, Sunday") }
        assertThrows(IOException::class.java) {
            OverlayPictures(File(folder.root, "copies")).import(app.contentResolver, Uri.fromFile(text), 9)
        }
    }

    @Test fun `overlays survive a restart`() {
        val place = LatLon(40.05, -83.6)
        val overlay = Overlay(
            3, "Mossy \"Hollow\"", 1000, 800,
            listOf(Pin(0.0, 0.0, place.toMap()), Pin(1000.0, 0.0, place.offset(Spot(250.0, 0.0)).toMap())), shown = false, faint = true,
        )
        Store(app).saveOverlays(listOf(overlay))
        assertEquals(listOf(overlay), Store(app).loadOverlays())
    }
}
