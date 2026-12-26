package app.doomscrollers

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class PetView(context: Context) : View(context) {
    private val paint = Paint().apply { isFilterBitmap = false }
    private val destination = Rect()
    private var art: PetArt? = null
    private var pet = Pet.Doomcat
    private var pose = Pose.IDLE
    private var allowBlink = false
    var frame = Pose.IDLE
        private set
    private var load: Job? = null
    private var blink: Job? = null

    init {
        // Older hardware canvases force bilinear sampling even when filtering is off.
        if (Build.VERSION.SDK_INT <= 27) setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun show(pet: Pet, pose: Pose, allowBlink: Boolean) {
        if (this.pet == pet && this.pose == pose && this.allowBlink == allowBlink) return
        if (this.pet != pet) {
            this.pet = pet
            if (isAttachedToWindow) loadArt()
        }
        this.pose = pose
        this.allowBlink = allowBlink
        updateFrame()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loadArt()
        updateFrame()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateFrame()
    }

    override fun onDetachedFromWindow() {
        load?.cancel()
        blink?.cancel()
        art = null
        super.onDetachedFromWindow()
    }

    private fun loadArt() {
        load?.cancel()
        art = null
        load = CoroutineScope(Dispatchers.Main.immediate).launch {
            art = PetArt.load(context.assets, pet)
            invalidate()
        }
    }

    private fun updateFrame() {
        blink?.cancel()
        drawFrame(pose)
        if (!isAttachedToWindow || windowVisibility != VISIBLE) return
        if (allowBlink && pose == Pose.IDLE && ValueAnimator.areAnimatorsEnabled()) {
            blink = CoroutineScope(Dispatchers.Main.immediate).launch { blinkWhileIdle(::drawFrame) }
        }
    }

    private fun drawFrame(pose: Pose) {
        frame = pose
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val sheet = art ?: return
        destination.set(0, 0, width, height)
        canvas.drawBitmap(sheet.bitmap, sheet.source(frame), destination, paint)
    }
}

@Composable
internal fun PetSprite(pet: Pet, pose: Pose, allowBlink: Boolean, modifier: Modifier) {
    AndroidView(factory = ::PetView, modifier = modifier) { it.show(pet, pose, allowBlink) }
}
