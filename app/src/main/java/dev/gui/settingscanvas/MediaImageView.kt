package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.view.View
import android.widget.ImageView

class MediaImageView(c: Context) : ImageView(c) {
    var playbackEnabled = true
    var respectPowerSaver = true
    private var active = true
    private val visibleRect = Rect()
    override fun setImageDrawable(drawable: Drawable?) {
        (this.drawable as? Animatable)?.stop()
        super.setImageDrawable(drawable)
        post { updatePlayback(active) }
    }
    fun updatePlayback(allow: Boolean = true) {
        active = allow
        val media = drawable as? Animatable ?: return
        val saver = respectPowerSaver && context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val play = active && playbackEnabled && !saver && isAttachedToWindow && windowVisibility == View.VISIBLE && isShown && getGlobalVisibleRect(visibleRect) && visibleRect.width() > 0 && visibleRect.height() > 0
        if (play) { if (!media.isRunning) media.start() } else if (media.isRunning) media.stop()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post { updatePlayback(active) } }
    override fun onDetachedFromWindow() { (drawable as? Animatable)?.stop(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); updatePlayback(active) }
}
