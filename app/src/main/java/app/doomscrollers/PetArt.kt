package app.doomscrollers

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class PetArt private constructor(val pet: Pet, val bitmap: Bitmap, atlas: JSONObject) {
    private val frames = with(atlas) {
        val tile = getInt("frameSize")
        val columns = getInt("columns")
        val names = getJSONArray("frames")
        (0 until names.length()).associate { index ->
            val x = (index % columns) * tile
            val y = (index / columns) * tile
            Pose.valueOf(names.getString(index).uppercase()) to Rect(x, y, x + tile, y + tile)
        }
    }

    fun source(pose: Pose): Rect = frames.getValue(pose)

    companion object {
        private var selected: PetArt? = null
        private val decoding = Mutex()

        suspend fun load(assets: AssetManager, pet: Pet): PetArt = withContext(Dispatchers.IO) {
            decoding.withLock {
                selected?.takeIf { it.pet == pet } ?: decode(assets, pet).also { selected = it }
            }
        }

        private fun decode(assets: AssetManager, pet: Pet): PetArt {
            val options = BitmapFactory.Options().apply { inScaled = false }
            val bitmap = assets.open("${pet.id}.webp").use {
                requireNotNull(BitmapFactory.decodeStream(it, null, options))
            }
            val atlas = assets.open("atlas.json").bufferedReader().use { JSONObject(it.readText()) }
            return PetArt(pet, bitmap, atlas)
        }

        suspend fun thumbnail(assets: AssetManager, pet: Pet): Bitmap = withContext(Dispatchers.IO) {
            assets.open("${pet.id}.webp").use { stream ->
                @Suppress("DEPRECATION")
                val decoder = if (Build.VERSION.SDK_INT >= 31) {
                    BitmapRegionDecoder.newInstance(stream)
                } else {
                    BitmapRegionDecoder.newInstance(stream, false)
                }
                requireNotNull(decoder)
                try {
                    val tile = decoder.width / 4
                    val options = BitmapFactory.Options().apply {
                        inScaled = false
                        inSampleSize = 2
                    }
                    requireNotNull(decoder.decodeRegion(Rect(0, 0, tile, tile), options))
                } finally {
                    decoder.recycle()
                }
            }
        }
    }
}
