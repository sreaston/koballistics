package dev.koballistics

import dev.koballistics.core.LatLon
import dev.koballistics.core.toMap
import dev.koballistics.data.Area
import dev.koballistics.data.Field
import dev.koballistics.net.Aerial
import dev.koballistics.net.AerialLayer
import dev.koballistics.net.AerialPicture
import dev.koballistics.net.Tile
import dev.koballistics.net.pictures
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AerialTest {
    @get:Rule val folder = TemporaryFolder()

    private val picture = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
    private var reply: ByteArray? = picture
    private var downloads = 0
    private val aerial by lazy {
        Aerial(folder.newFolder("saved"), folder.newFolder("passing")) {
            downloads++
            reply ?: throw IOException("No signal")
        }
    }
    private val detail = AerialPicture(AerialLayer.Detail, Tile(16, 17546, 24760))
    private val area = Area(LatLon(40.05, -83.6).toMap(), 1e-5)

    @Test fun `a saved field needs no signal`() {
        area.pictures().forEach(aerial::save)
        reply = null
        area.pictures().forEach { assertArrayEquals(picture, aerial.get(it)) }
        assertThrows(IOException::class.java) { aerial.get(AerialPicture(AerialLayer.Detail, Tile(16, 1, 1))) }
    }

    @Test fun `what was looked at is not downloaded twice, but is not saved either`() {
        aerial.get(detail)
        aerial.get(detail)
        assertEquals(1, downloads)
        assertFalse(aerial.isSaved(detail))
        aerial.save(detail)
        assertEquals(1, downloads)
        assertTrue(aerial.isSaved(detail))
    }

    @Test fun `an apology is not a picture`() {
        reply = "<html>Sorry</html>".toByteArray()
        assertThrows(IOException::class.java) { aerial.save(detail) }
        assertFalse(aerial.isSaved(detail))
    }

    @Test fun `deleting a field spares what its neighbour shares`() {
        val next = area.copy(centre = area.centre.copy(x = area.centre.x + 1.5e-5))
        (area.pictures() + next.pictures()).forEach(aerial::save)
        aerial.keepOnly(listOf(Field(1, "Next", next)))
        assertTrue(next.pictures().all(aerial::isSaved))
        assertFalse(area.pictures().all(aerial::isSaved))
    }

    @Test fun `detail is asked for by its corners`() {
        // The whole world, one tile across, is a square of twice 20037508 metres.
        val url = AerialLayer.Detail.url(Tile(0, 0, 0))
        assertTrue(url, "bbox=-20037508.3428,-20037508.3428,20037508.3428,20037508.3428&" in url)
    }
}
