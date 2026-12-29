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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import dev.koballistics.core.Aim
import dev.koballistics.core.Air
import dev.koballistics.core.Calibration
import dev.koballistics.core.LatLon
import dev.koballistics.core.MapPoint
import dev.koballistics.core.Wind
import dev.koballistics.core.toMap
import dev.koballistics.core.worldWidthM
import dev.koballistics.data.Area
import dev.koballistics.data.Field
import dev.koballistics.data.MapStyle
import dev.koballistics.data.Mount
import dev.koballistics.data.Overlay
import dev.koballistics.data.Preset
import dev.koballistics.data.STARTER_PRESETS
import dev.koballistics.data.Settings
import dev.koballistics.data.Store
import dev.koballistics.data.TestShot
import dev.koballistics.data.presetsFromJson
import dev.koballistics.net.Maps
import dev.koballistics.net.Tile
import dev.koballistics.net.Tiles
import dev.koballistics.net.WindReport
import dev.koballistics.sensors.Fix
import dev.koballistics.sensors.LocationAccess
import dev.koballistics.ui.Actions
import dev.koballistics.ui.KoballisticsApp
import dev.koballistics.ui.KoballisticsTheme
import dev.koballistics.ui.TiltMemory
import dev.koballistics.ui.parsePlace
import dev.koballistics.ui.tilesIn
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import kotlin.math.abs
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
        savePreset = { p ->
            val all = state.presets
            val new = p.calibrated()
            state = solved(state.copy(presets = if (all.any { it.id == p.id }) all.map { if (it.id == p.id) new else it } else all + new))
        },
        saveField = { f -> state = state.copy(fields = FieldsState(listOf(FieldState(f, 3, 14)), downloading = f.id)) },
        deleteField = { state = state.copy(fields = FieldsState()) },
        saveOverlay = { o -> state = state.copy(overlays = state.overlays.copy(list = state.overlays.list.map { if (it.id == o.id) o else it })) },
        deleteOverlay = { state = state.copy(overlays = OverlaysState()) },
        deletePreset = { p -> state = solved(state.copy(presets = state.presets - p)) },
    )

    private fun solved(s: UiState) = s.copy(solution = solve(s.aim, s.preset, s.settings, s.wind))

    private fun show(tiles: Tiles = Tiles(fetch = ::fakeTile), actions: Actions = this.actions) = compose.setContent {
        KoballisticsTheme(state.settings.daylight) { KoballisticsApp(state, Maps(tiles, Tiles(fetch = ::fakeTile), Tiles(fetch = ::fakeTile)), actions) }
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
        val bitmap = drawn()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun drawn(): Bitmap {
        compose.waitForIdle()
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun waitForTiles(tiles: Tiles) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle() // Robolectric only runs the main thread when told to.
        tiles.arrivals >= 12
    }

    @Test fun `map shows the landing point`() {
        val tiles = Tiles(fetch = ::fakeTile)
        show(tiles)
        waitForTiles(tiles)
        picture("map")
        compose.onNodeWithText("NE 043°  ·  up 3.2°", substring = true).assertIsDisplayed()
        compose.onNodeWithText("350 fps on 0.20 g  ·  firing 0.25 g").assertIsDisplayed()
    }

    @Test fun `wind moves the landing point once switched on`() {
        val tiles = Tiles(fetch = ::fakeTile)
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
        compose.onNodeWithText("Wind left out: could not reach the NWS. You can set it by hand in Settings.").assertIsDisplayed()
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

    @Test @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun `calibrating on the range changes the prediction`() {
        // This rifle has more lift than the app supposes.
        val truth = STARTER_PRESETS[1].copy(hop = 1.4)
        val before = state.solution!!.flight.landing.distanceM
        show()
        compose.onNodeWithContentDescription("Choose a preset").performClick()
        compose.onNodeWithText("Calibrate Rifle").performClick()
        for ((i, pitch) in listOf(0.0, 5.0, 10.0).withIndex()) {
            state = solved(state.copy(aim = Aim(pitch, 0.0)))
            compose.waitForIdle()
            Thread.sleep(1_300) // The mark is taken from the second before the tap.
            compose.onNodeWithContentDescription("Mark a shot at this angle").performClick()
            val feet = solve(Aim(pitch, 0.0), truth, Settings(), WindState())!!.flight.landing.distanceM / 0.3048
            compose.onAllNodes(hasSetTextAction() and hasText("Landed (ft)"))[i].performScrollTo().performTextReplacement("%.1f".format(feet))
        }
        picture("calibrate")
        val rifle = state.presets.first { it.name == "Rifle" }
        assertEquals(listOf(0.0, 5.0, 10.0), rifle.tests.map { it.pitchDeg })
        val aim = Aim(3.2, 43.0)
        val real = solve(aim, truth, Settings(), WindState())!!.flight.landing.distanceM
        val found = solve(aim, rifle, Settings(), WindState())!!.flight.landing.distanceM
        assertEquals(real, found, 1.0)
        assertTrue(abs(before - real) > 2)
        // Taking one away leaves too few, and the others keep their numbers.
        compose.onNodeWithContentDescription("Remove shot 1").performScrollTo().performClick()
        assertNull(state.presets.first { it.name == "Rifle" }.calibration)
        assertEquals(listOf(5.0, 10.0), state.presets.first { it.name == "Rifle" }.tests.map { it.pitchDeg })
    }

    @Test fun `changing the BB drops a calibration, and renaming does not`() {
        val tests = listOf(0.0, 5.0, 10.0).map { TestShot(it, 50.0 + it, 1.5, Air()) }
        val calibrated = STARTER_PRESETS[1].copy(tests = tests).calibrated()
        state = solved(state.copy(presets = listOf(calibrated, STARTER_PRESETS[2])))
        show()
        fun edit(change: () -> Unit) {
            compose.onNodeWithText("Rifle", substring = true).performScrollTo().performClick()
            change()
            compose.onNodeWithContentDescription("Save").performScrollTo().performClick()
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        edit { compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Rifle II") }
        assertEquals(calibrated.calibration, state.presets[0].calibration)
        edit { compose.onNodeWithText("0.28").performScrollTo().performClick() }
        assertNull(state.presets[0].calibration)
        assertTrue(state.presets[0].tests.isEmpty())
    }

    @Test fun `a mark ignores the nudge of the tap`() {
        val memory = TiltMemory()
        assertNull(memory.before(0))
        for (t in 0L..1000L step 20) memory.add(t, if (t < 800) 5.0 else 9.0)
        assertEquals(5.0, memory.before(1000)!!, 0.0)
        // Held perfectly still, there are no more readings, and the last one counts for ever longer.
        assertEquals(9.0, memory.before(3000)!!, 0.0)
    }

    @Test fun `a field is framed, downloaded and deleted`() {
        // As at home, indoors, with no fix.
        state = solved(state.copy(fix = null))
        show()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Add field").performScrollTo().performClick()
        compose.onNodeWithText("That is too much to download. Zoom in.").assertIsDisplayed()
        compose.onNodeWithText("Go to latitude, longitude").performTextReplacement("40.05, -83.6")
        compose.onNodeWithContentDescription("Go").performClick()
        compose.onNodeWithContentDescription("Download").assertIsNotEnabled()
        compose.onNodeWithText("Field name").performTextReplacement("Mossy Hollow")
        picture("add-field")
        compose.onNodeWithContentDescription("Download").performClick()
        val field = state.fields.list.single().field
        assertEquals(40.05, field.area.centre.toLatLon().lat, 1e-6)
        // The box was some 640 m across.
        assertEquals(640.0, field.area.half * 2 * LatLon(40.05, -83.6).worldWidthM(), 60.0)
        assertEquals(MapStyle.Aerial, state.settings.mapStyle)
        compose.onNodeWithText("Downloading: 3 of 14").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show Mossy Hollow").performScrollTo().performClick()
        compose.onNodeWithText("USGS, USDA, The National Map").assertIsDisplayed()
        compose.onNodeWithText("Downloading Mossy Hollow: 3 of 14").assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Delete Mossy Hollow").performScrollTo().performClick()
        assertTrue(state.fields.list.isEmpty())
    }

    @Test fun `a picture is matched to the map and drawn over it`() {
        val drawn = Bitmap.createBitmap(1200, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        val overlay = Overlay(5, "Mossy Hollow", 1200, 1000)
        state = state.copy(overlays = OverlaysState(listOf(overlay), mapOf(5L to drawn.asImageBitmap())))
        show()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Not on the map yet").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Place Mossy Hollow").performScrollTo().performClick()

        // The middle of the picture on the middle of the map.
        compose.onNodeWithContentDescription("Match").performClick()
        val first = state.overlays.list.single().pins.single()
        assertEquals(600.0, first.x, 0.01)
        assertEquals(500.0, first.y, 0.01)
        // Without moving, a second match is no use.
        compose.onNodeWithContentDescription("Match").performClick()
        compose.onNodeWithText("Those are the same spot", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Undo the last match").performClick()

        // Drag both the same way: the picture lies upright.
        fun drag(on: String) = compose.onNodeWithContentDescription(on).performTouchInput {
            swipe(Offset(centerX + 100, centerY + 50), Offset(centerX - 100, centerY + 50), 500)
        }
        drag("Picture to match"); drag("Map to match")
        compose.onNodeWithContentDescription("Match").performClick()
        val pins = state.overlays.list.single().pins
        assertTrue(pins[1].x > first.x + 50)
        assertEquals(first.y, pins[1].y, 1.0)
        assertTrue(pins[1].place.x > pins[0].place.x)
        compose.onNodeWithText("Placed.", substring = true).assertIsDisplayed()
        picture("place")

        compose.onNodeWithContentDescription("Done").performClick()
        compose.onNodeWithContentDescription("Go to Mossy Hollow").performScrollTo().performClick()
        assertEquals("solid", Color.MAGENTA, pixelOfMap())
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Hidden").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        assertTrue("hidden", pixelOfMap() != Color.MAGENTA)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Delete Mossy Hollow").performScrollTo().performClick()
        assertTrue(state.overlays.list.isEmpty())
    }

    /** From a little left of the middle, clear of the shooter and the buttons. */
    private fun pixelOfMap(): Int {
        val bitmap = drawn()
        return bitmap.getPixel(bitmap.width / 2 - 60, bitmap.height / 2)
    }

    @Test fun `wind can be set by hand`() {
        val calm = state.solution!!.flight.landing
        show()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("By hand").performScrollTo().performClick()
        compose.onNodeWithText("Wind speed (mph)").performScrollTo().performTextReplacement("10")
        compose.onNodeWithText("Coming from", substring = true).performScrollTo().performTextReplacement("315")
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        compose.onNodeWithText("10 mph from NW  ·  set by hand").assertIsDisplayed()
        assertTrue(state.solution!!.flight.landing.distanceTo(calm) > 1)
    }

    @Test fun `places are read as people paste them`() {
        assertEquals(LatLon(40.05, -83.6), parsePlace(" 40.05, -83.6 "))
        assertEquals(LatLon(40.0, -83.0), parsePlace("40 -83"))
        assertNull(parsePlace("95, 10"))
        assertNull(parsePlace("Ohio"))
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
        val settings = Settings(false, true, Mount.Back, 1.5, -2.5, true, true, 3.0, 45.0, MapStyle.Aerial, 1.2, 25.0, 300.0, 1.1, 9)
        val tests = listOf(TestShot(5.0, 61.5, 1.5, Air(20.0, 100.0)), TestShot(0.0, null, 1.5, Air()))
        val presets = listOf(Preset(9, "Ünïcode \"quoted\"", 111.1, 0.36, false, 1.25, tests, Calibration(1.2, 0.9, 1.5)))
        val fields = listOf(Field(3, "Mossy Hollow", Area(MapPoint(0.25, 0.5), 0.001)))
        Store(app).run {
            assertEquals(STARTER_PRESETS, loadPresets())
            save(settings)
            save(presets)
            saveFields(fields)
        }
        assertEquals(settings, Store(app).loadSettings())
        assertEquals(presets, Store(app).loadPresets())
        assertEquals(fields, Store(app).loadFields())
    }

    @Test fun `presets from the first version still load`() {
        val old = """[{"id":2,"name":"Rifle","speed_mps":106.68,"bb_g":0.25,"chrono_bb":true,"hop":1}]"""
        assertEquals(Preset(2, "Rifle", 106.68, 0.25), presetsFromJson(old).single())
    }
}
