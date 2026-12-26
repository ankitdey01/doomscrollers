package app.doomscrollers

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AtlasTest {
    @Test
    fun pressingDuringTheBlinkKeepsThePressedTile() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        val interrupted = CountDownLatch(1)
        val settled = CountDownLatch(1)
        lateinit var view: PetView
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val size = (56 * activity.resources.displayMetrics.density).toInt()
                view = PetView(activity)
                activity.addContentView(view, ViewGroup.LayoutParams(size, size))
                view.show(Pet.Doomcat, Pose.IDLE, true)
                view.viewTreeObserver.addOnPreDrawListener {
                    if (view.frame == Pose.BLINK) {
                        view.show(Pet.Doomcat, Pose.PRESSED, true)
                        interrupted.countDown()
                        view.postDelayed({ settled.countDown() }, 250)
                    }
                    true
                }
            }
            assertTrue(interrupted.await(10, TimeUnit.SECONDS))
            assertTrue(settled.await(2, TimeUnit.SECONDS))
            scenario.onActivity {
                assertEquals(Pose.PRESSED, view.frame)
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                assertTrue(image.getPixel(view.width / 2, view.height / 2) ushr 24 > 128)
            }
        }
    }

    @Test
    fun allTilesMatchTheManifestAndRenderAtOverlaySize() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val assets = context.assets
        val map = assets.open("atlas.json").bufferedReader().use { JSONObject(it.readText()) }
        val size = (56 * context.resources.displayMetrics.density).toInt()
        val target = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        val pixels = IntArray(size * size)
        assertEquals(Pet.entries.size, map.getJSONArray("pets").length())
        assertEquals(Pose.entries.size, map.getJSONArray("frames").length())
        assertEquals(Pet.Doomcat.id, map.getString("default"))
        for (pet in Pet.entries) {
            assertEquals(pet.id, map.getJSONArray("pets").getString(pet.ordinal))
            val sheet = PetArt.load(assets, pet)
            assertEquals(pet, sheet.pet)
            assertEquals(1408, sheet.bitmap.width)
            assertEquals(1408, sheet.bitmap.height)
            assertEquals(176, PetArt.thumbnail(assets, pet).width)
            for (pose in Pose.entries) {
                val index = pose.ordinal
                assertEquals(pose.name.lowercase(), map.getJSONArray("frames").getString(index))
                val col = index % map.getInt("columns")
                val row = index / map.getInt("columns")
                val tile = map.getInt("frameSize")
                val source = Rect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile)
                assertEquals(source, sheet.source(pose))
                target.eraseColor(0)
                canvas.drawBitmap(sheet.bitmap, source, Rect(0, 0, size, size), null)
                target.getPixels(pixels, 0, size, 0, 0, size, size)
                assertTrue("$pet $pose", pixels.any { it ushr 24 > 128 })
                assertEquals(0, pixels.first() ushr 24)
                assertEquals(0, pixels.last() ushr 24)
            }
        }
    }
}
