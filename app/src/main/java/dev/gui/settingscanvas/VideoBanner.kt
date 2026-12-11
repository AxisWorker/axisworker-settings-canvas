package dev.gui.settingscanvas

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import android.view.View
import java.io.File

internal class VideoBanner(c: Context, private val saver: Boolean) : TextureView(c), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private val clip = android.graphics.Rect()
    private var active = true
    private var prepared = false
    private var frameReady = false
    private val power = c.getSystemService(PowerManager::class.java)

    init {
        isOpaque = false
        surfaceTextureListener = this
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        release()
        val media = MediaPlayer()
        player = media
        runCatching {
            requireNotNull(context.contentResolver.openFileDescriptor(Config.VIDEO, "r")).use {
                media.setDataSource(it.fileDescriptor)
            }
            Surface(texture).useSurface { media.setSurface(it) }
            media.setVolume(0f, 0f)
            media.isLooping = true
            media.setOnVideoSizeChangedListener { _, _, _ -> fit() }
            media.setOnPreparedListener {
                if (player === media) { prepared = true; fit(); update(active) }
            }
            media.setOnInfoListener { _, what, _ ->
                if (player === media && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    frameReady = true
                    alpha = 1f
                }
                false
            }
            media.setOnErrorListener { _, _, _ -> release(); true }
            media.prepareAsync()
        }.onFailure { release() }
    }

    private inline fun Surface.useSurface(block: (Surface) -> Unit) {
        try { block(this) } finally { release() }
    }

    private fun fit() {
        val video = player ?: return
        if (!prepared || width <= 0 || height <= 0 || video.videoWidth <= 0 || video.videoHeight <= 0) return
        val videoRatio = video.videoWidth.toFloat() / video.videoHeight
        val viewRatio = width.toFloat() / height
        val matrix = android.graphics.Matrix().apply {
            setScale(maxOf(1f, videoRatio / viewRatio), maxOf(1f, viewRatio / videoRatio), width / 2f, height / 2f)
        }
        setTransform(matrix)
    }

    fun update(allow: Boolean) {
        active = allow
        val media = player ?: return
        if (!prepared) return
        val visible = allow && isShown && windowVisibility == View.VISIBLE && getGlobalVisibleRect(clip) &&
            (!saver || power?.isPowerSaveMode != true)
        runCatching {
            if (visible && !media.isPlaying) media.start()
            else if (!visible && media.isPlaying) media.pause()
            if (frameReady) alpha = if (visible) 1f else 0f
        }
    }

    fun release() {
        val media = player
        player = null
        prepared = false
        frameReady = false
        alpha = 0f
        runCatching { media?.release() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) { fit() }
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); update(active) }

    companion object {
        fun validate(file: File) {
            require(file.length() in 1..(24L * 1024 * 1024))
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(file.absolutePath)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                require(mime == "video/mp4" && duration in 1..30_000 && width in 1..1920 && height in 1..1920)
            }
        }

        fun import(c: Context, uri: Uri) {
            val staged = File.createTempFile("video-", ".mp4", c.filesDir)
            try {
                copyBounded(c, uri, staged, 24 * 1024 * 1024)
                validate(staged)
                check(staged.renameTo(File(c.filesDir, "banner.mp4")))
                Config.prefs(c).edit().putBoolean("videoEnabled", true).putLong("videoVersion", System.currentTimeMillis()).apply()
                Config.notify(c)
            } finally { staged.delete() }
        }
    }
}

internal fun copyBounded(context: Context, uri: Uri, file: File, maximum: Int) {
    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        file.outputStream().use { output ->
            val buffer = ByteArray(32_768)
            var total = 0
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                total += size
                require(total <= maximum)
                output.write(buffer, 0, size)
            }
        }
    }
}
