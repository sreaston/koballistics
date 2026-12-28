package dev.koballistics

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import dev.koballistics.core.Aim
import dev.koballistics.core.LatLon
import dev.koballistics.core.Wind
import dev.koballistics.core.toMap
import dev.koballistics.data.Mount
import dev.koballistics.data.Preset
import dev.koballistics.data.STARTER_PRESETS
import dev.koballistics.data.Settings
import dev.koballistics.data.Store
import dev.koballistics.net.Tile
import dev.koballistics.net.Tiles
import dev.koballistics.net.WindReport
import dev.koballistics.sensors.Fix
import dev.koballistics.sensors.LocationAccess
import dev.koballistics.ui.Actions
import dev.koballistics.ui.KoballisticsApp
import dev.koballistics.ui.KoballisticsTheme
import dev.koballistics.ui.tilesIn
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createComposeRule()

    private val field = LatLon(47.6062, -122.3321)
    private var state by mutableStateOf(
        solved(UiState(presets = STARTER_PRESETS, access = LocationAccess.Precise, fix = Fix(field, 4.0, 50.0), aim = Aim(3.2, 43.0))),
    )
    private val actions = Actions(
        setSettings = { state = solved(state.copy(settings = it)) },
        savePreset = { p -> state = solved(state.copy(presets = state.presets.filter { it.id != p.id } + p)) },
        deletePreset = { p -> state = solved(state.copy(presets = state.presets - p)) },
    )

    private fun solved(s: UiState) = s.copy(solution = solve(s.aim, s.preset, s.settings, s.wind))

    private fun show(tiles: Tiles = Tiles(::fakeTile), actions: Actions = this.actions) = compose.setContent {
        KoballisticsTheme(state.settings.daylight) { KoballisticsApp(state, tiles, actions) }
    }

    /** Colours borrowed from OpenStreetMap's style, to judge the recolouring by. */
    private fun fakeTile(tile: Tile): ByteArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { isAntiAlias = true }
        Canvas(bitmap).apply {
            fun box(colour: String, l: Float, t: Float, r: Float, b: Float) = drawRect(l, t, r, b, paint.apply { color = Color.parseColor(colour) })
            box("#F2EFE9", 0f, 0f, 256f, 256f)
            if (tile.x % 2 == 0) box("#ADD19E", 0f, 0f, 120f, 256f)
            if (tile.y % 2 == 0) box("#AAD3DF", 150f, 170f, 256f, 256f)
            box("#BBBBBB", 0f, 128f, 256f, 152f); box("#FFFFFF", 0f, 130f, 256f, 150f)
            box("#C4B6AB", 158f, 28f, 232f, 92f); box("#D9D0C9", 160f, 30f, 230f, 90f)
            paint.color = Color.parseColor("#333333"); paint.textSize = 14f
            drawText("Mossy Lane", 60f, 145f, paint)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Pictures land in app/build/screens for looking over by eye. */
    private fun picture(name: String) {
        compose.waitForIdle()
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitForTiles(tiles: Tiles) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle() // Robolectric only runs the main thread when told to.
        tiles.arrivals >= 12
    }

    @Test fun `map shows the landing point`() {
        val tiles = Tiles(::fakeTile)
        show(tiles)
        waitForTiles(tiles)
        picture("map")
        compose.onNodeWithText("NE 043°  ·  up 3.2°", substring = true).assertIsDisplayed()
        compose.onNodeWithText("350 fps on 0.20 g  ·  firing 0.25 g").assertIsDisplayed()
    }

    @Test fun `wind moves the landing point once switched on`() {
        val tiles = Tiles(::fakeTile)
        val report = WindReport(Wind(6.0, 315.0), 9.0, "KBFI", Instant.now().minusSeconds(720))
        state = solved(state.copy(wind = WindState(report), settings = Settings(daylight = true)))
        val calm = state.solution!!.flight.landing
        show(tiles)
        waitForTiles(tiles)
        compose.onNodeWithText("Wind off").performClick()
        assertTrue(state.solution!!.flight.landing.distanceTo(calm) > 1)
        compose.onNodeWithText("13 mph from NW, gusts 20  ·  KBFI, 12 min ago").assertIsDisplayed()
        picture("map-daylight-wind")
        state = state.copy(wind = WindState(problem = "could not reach the NWS"))
        compose.onNodeWithText("Wind left out: could not reach the NWS.").assertIsDisplayed()
    }

    @Test fun `a preset can be picked`() {
        show()
        compose.onNodeWithContentDescription("Choose a preset").performClick()
        compose.onNodeWithText("Sniper").performClick()
        assertEquals("Sniper", state.preset!!.name)
    }

    @Test fun `a preset added from the map is chosen`() {
        show()
        compose.onNodeWithContentDescription("Choose a preset").performClick()
        compose.onNodeWithText("+ Add preset").performClick()
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Grub's blunderbuss")
        compose.onNode(hasSetTextAction() and hasText("Muzzle speed", substring = true)).performTextReplacement("400")
        compose.onNodeWithText("0.28").performScrollTo().performClick()
        picture("add-preset")
        compose.onNodeWithContentDescription("Save").performScrollTo().performClick()
        val preset = state.preset!!
        assertEquals("Grub's blunderbuss", preset.name)
        assertEquals(121.92, preset.speedMps, 1e-6)
        assertEquals(0.28, preset.bbMassGrams, 0.0)
        compose.onNodeWithText("400 fps on 0.20 g  ·  firing 0.28 g").assertIsDisplayed()
    }

    @Test fun `presets are edited, added and deleted in settings`() {
        show()
        compose.onNodeWithContentDescription("Settings").performClick()
        picture("settings")
        compose.onNodeWithText("DMR").performScrollTo().performClick()
        compose.onNodeWithText("450").performTextReplacement("440")
        compose.onNodeWithContentDescription("Save").performScrollTo().performClick()
        assertEquals(134.112, state.presets.first { it.name == "DMR" }.speedMps, 1e-6)
        // Editing in settings leaves the chosen preset alone.
        assertEquals("Rifle", state.preset!!.name)
        compose.onNodeWithText("Pistol").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Delete").performScrollTo().performClick()
        assertNull(state.presets.firstOrNull { it.name == "Pistol" })
        compose.onNodeWithContentDescription("Add preset").performScrollTo().performClick()
        compose.onNodeWithContentDescription("new preset").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w411dp-h2300dp-xhdpi")
    fun `levelling cancels a crooked mount`() {
        show()
        compose.onNodeWithContentDescription("Settings").performClick()
        picture("settings-long")
        compose.onNodeWithContentDescription("It is level now").performClick()
        assertEquals(-3.2, state.settings.pitchTrimDeg, 1e-9)
        compose.onNodeWithText("-3.2").assertIsDisplayed()
    }

    @Test fun `first run asks for location`() {
        var asked = false
        state = UiState(presets = STARTER_PRESETS)
        show(actions = Actions(allowLocation = { asked = true }))
        picture("first-run")
        compose.onNodeWithContentDescription("Allow location").performClick()
        assertTrue(asked)
    }

    @Test fun `dragging leaves the shooter and pinching does not`() {
        show()
        val map = compose.onNodeWithContentDescription("Map.", substring = true)
        map.performTouchInput { pinch(center, center - Offset(200f, 0f), center + Offset(20f, 0f), center + Offset(200f, 0f)) }
        compose.onNodeWithContentDescription("Follow me").assertDoesNotExist()
        map.performTouchInput { swipeRight() }
        compose.onNodeWithContentDescription("Follow me").performClick()
        compose.onNodeWithContentDescription("Follow me").assertDoesNotExist()
    }

    @Test fun `tiles cover the screen`() {
        val zoom = 18
        val world = 256.0 * (1 shl zoom)
        val tiles = tilesIn(IntSize(512, 256), field.toMap(), world, zoom)
        assertEquals(3, tiles.map { it.x }.distinct().size)
        assertEquals(2, tiles.map { it.y }.distinct().size)
    }

    @Test fun `barrel follows the mount`() {
        // Lying flat, screen up, top edge to the north.
        val flat = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        assertArrayEquals(doubleArrayOf(0.0, 1.0, 0.0), barrelDirection(flat, Mount.TopEdge), 0.0)
        // Upright, with the screen facing a shooter who looks north: x is east, y is up, z is south.
        val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertArrayEquals(doubleArrayOf(0.0, 1.0, 0.0), barrelDirection(upright, Mount.Back), 0.0)
    }

    @Test fun `settings and presets survive a restart`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val settings = Settings(false, true, Mount.Back, 1.5, -2.5, true, 1.2, 25.0, 300.0, 1.1, 9)
        val presets = listOf(Preset(9, "Ünïcode \"quoted\"", 111.1, 0.36, false, 1.25))
        Store(app).run {
            assertEquals(STARTER_PRESETS, loadPresets())
            save(settings)
            save(presets)
        }
        assertEquals(settings, Store(app).loadSettings())
        assertEquals(presets, Store(app).loadPresets())
    }
}
