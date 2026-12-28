package com.aura.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Size
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import java.io.File

class AuraWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        val title = prefs.getString(KEY_TITLE, null)
            ?: context.getString(R.string.widget_no_track)
        val artist = prefs.getString(KEY_ARTIST, null)
            ?: context.getString(R.string.widget_tap_to_open)
        val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        val artworkUriStr = prefs.getString(KEY_ARTWORK_URI, null)
        val mediaUriStr = prefs.getString(KEY_MEDIA_URI, null)
        val positionMs = prefs.getLong(KEY_POSITION_MS, 0L)
        val durationMs = prefs.getLong(KEY_DURATION_MS, 0L)
        val trackIndex = prefs.getInt(KEY_TRACK_INDEX, 0)
        val totalTracks = prefs.getInt(KEY_TOTAL_TRACKS, 0)
        val isShuffleOn = prefs.getBoolean(KEY_SHUFFLE, false)
        val repeatMode = prefs.getInt(KEY_REPEAT_MODE, 0)
        val bitmap = loadRoundedArtwork(context, artworkUriStr, mediaUriStr)

        appWidgetIds.forEach { widgetId ->
            val views = buildRemoteViews(
                context = context,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                artworkBitmap = bitmap,
                positionMs = positionMs,
                durationMs = durationMs,
                trackIndex = trackIndex,
                totalTracks = totalTracks,
                isShuffleOn = isShuffleOn,
                repeatMode = repeatMode
            )
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_PLAY_PAUSE,
            ACTION_WIDGET_NEXT,
            ACTION_WIDGET_PREV,
            ACTION_WIDGET_REWIND_10,
            ACTION_WIDGET_FORWARD_10,
            ACTION_WIDGET_REPEAT,
            ACTION_WIDGET_SHUFFLE -> {
                val serviceIntent = Intent(context, PlaybackService::class.java).apply {
                    action = intent.action
                }
                runCatching {
                    context.startService(serviceIntent)
                }.onFailure {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { ContextCompat.startForegroundService(context, serviceIntent) }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_PLAY_PAUSE = "com.aura.player.ACTION_WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "com.aura.player.ACTION_WIDGET_NEXT"
        const val ACTION_WIDGET_PREV = "com.aura.player.ACTION_WIDGET_PREV"
        const val ACTION_WIDGET_REWIND_10 = "com.aura.player.ACTION_WIDGET_REWIND_10"
        const val ACTION_WIDGET_FORWARD_10 = "com.aura.player.ACTION_WIDGET_FORWARD_10"
        const val ACTION_WIDGET_REPEAT = "com.aura.player.ACTION_WIDGET_REPEAT"
        const val ACTION_WIDGET_SHUFFLE = "com.aura.player.ACTION_WIDGET_SHUFFLE"

        private const val WIDGET_PREFS = "aura_widget_prefs"
        private const val KEY_TITLE = "widget_title"
        private const val KEY_ARTIST = "widget_artist"
        private const val KEY_IS_PLAYING = "widget_is_playing"
        private const val KEY_ARTWORK_URI = "widget_artwork_uri"
        private const val KEY_MEDIA_URI = "widget_media_uri"
        private const val KEY_POSITION_MS = "widget_position_ms"
        private const val KEY_DURATION_MS = "widget_duration_ms"
        private const val KEY_TRACK_INDEX = "widget_track_index"
        private const val KEY_TOTAL_TRACKS = "widget_total_tracks"
        private const val KEY_SHUFFLE = "widget_shuffle"
        private const val KEY_REPEAT_MODE = "widget_repeat_mode"

        fun updateAllWidgets(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artworkUri: Uri?,
            positionMs: Long = 0L,
            durationMs: Long = 0L,
            trackIndex: Int = 0,
            totalTracks: Int = 0,
            isShuffleOn: Boolean = false,
            repeatMode: Int = 0,
            mediaUri: Uri? = null
        ) {
            val safeTitle = title.ifBlank { context.getString(R.string.widget_no_track) }
            val safeArtist = artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
            val artworkStr = artworkUri?.toString()
            val mediaStr = mediaUri?.toString()
            val safePos = positionMs.coerceAtLeast(0L)
            val safeDur = durationMs.coerceAtLeast(0L)

            context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TITLE, safeTitle)
                .putString(KEY_ARTIST, safeArtist)
                .putBoolean(KEY_IS_PLAYING, isPlaying)
                .putString(KEY_ARTWORK_URI, artworkStr)
                .putString(KEY_MEDIA_URI, mediaStr)
                .putLong(KEY_POSITION_MS, safePos)
                .putLong(KEY_DURATION_MS, safeDur)
                .putInt(KEY_TRACK_INDEX, trackIndex.coerceAtLeast(0))
                .putInt(KEY_TOTAL_TRACKS, totalTracks.coerceAtLeast(0))
                .putBoolean(KEY_SHUFFLE, isShuffleOn)
                .putInt(KEY_REPEAT_MODE, repeatMode)
                .apply()

            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, AuraWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val bitmap = loadRoundedArtwork(context, artworkStr, mediaStr)
            val views = buildRemoteViews(
                context = context,
                title = safeTitle,
                artist = safeArtist,
                isPlaying = isPlaying,
                artworkBitmap = bitmap,
                positionMs = safePos,
                durationMs = safeDur,
                trackIndex = trackIndex,
                totalTracks = totalTracks,
                isShuffleOn = isShuffleOn,
                repeatMode = repeatMode
            )
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artworkBitmap: Bitmap?,
            positionMs: Long,
            durationMs: Long,
            trackIndex: Int,
            totalTracks: Int,
            isShuffleOn: Boolean,
            repeatMode: Int
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_aura_player)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            val counterText = if (totalTracks > 0) "$trackIndex/$totalTracks" else "0/0"
            views.setTextViewText(R.id.widget_track_counter, counterText)

            val baseTime = SystemClock.elapsedRealtime() - positionMs.coerceAtLeast(0L)
            views.setChronometer(R.id.widget_chronometer, baseTime, null, isPlaying)
            views.setTextViewText(R.id.widget_time_total, " / ${formatWidgetTime(durationMs)}")

            val repeatActive = repeatMode != 0
            val isRepeatOne = repeatMode == 1
            views.setInt(
                R.id.widget_btn_repeat,
                "setColorFilter",
                if (repeatActive) 0xFF00E5FF.toInt() else 0x99FFFFFF.toInt()
            )
            views.setViewVisibility(
                R.id.widget_repeat_one_badge,
                if (isRepeatOne) View.VISIBLE else View.GONE
            )
            views.setInt(
                R.id.widget_btn_shuffle,
                "setColorFilter",
                if (isShuffleOn) 0xFF00E5FF.toInt() else 0x99FFFFFF.toInt()
            )

            if (artworkBitmap != null) {
                views.setImageViewBitmap(R.id.widget_cover, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_launcher_foreground)
            }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_cover, openAppPending)
            views.setOnClickPendingIntent(R.id.widget_info_container, openAppPending)

            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                createActionPendingIntent(context, ACTION_WIDGET_PREV, 101)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                createActionPendingIntent(context, ACTION_WIDGET_PLAY_PAUSE, 102)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                createActionPendingIntent(context, ACTION_WIDGET_NEXT, 103)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_rew10,
                createActionPendingIntent(context, ACTION_WIDGET_REWIND_10, 104)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_fwd10,
                createActionPendingIntent(context, ACTION_WIDGET_FORWARD_10, 105)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_repeat,
                createActionPendingIntent(context, ACTION_WIDGET_REPEAT, 106)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_shuffle,
                createActionPendingIntent(context, ACTION_WIDGET_SHUFFLE, 107)
            )
            return views
        }

        private fun formatWidgetTime(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val min = totalSec / 60L
            val sec = totalSec % 60L
            return String.format("%02d:%02d", min, sec)
        }

        private fun createActionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, AuraWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun loadRoundedArtwork(
            context: Context,
            artworkUriString: String?,
            mediaUriString: String?
        ): Bitmap? {
            val raw = decodeFromArtworkUri(context, artworkUriString)
                ?: decodeEmbeddedFromMediaUri(context, mediaUriString)
                ?: return null

            return runCatching {
                val size = minOf(raw.width, raw.height)
                if (size <= 0) return null
                val x = (raw.width - size) / 2
                val y = (raw.height - size) / 2
                val squared = Bitmap.createBitmap(raw, x, y, size, size)
                val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val rect = Rect(0, 0, size, size)
                val rectF = RectF(rect)
                val radius = size * 0.28f

                canvas.drawRoundRect(rectF, radius, radius, paint)
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                canvas.drawBitmap(squared, rect, rect, paint)
                output
            }.getOrNull()
        }

        private fun decodeFromArtworkUri(context: Context, uriString: String?): Bitmap? {
            if (uriString.isNullOrBlank()) return null
            val targetSize = 180
            val uri = Uri.parse(uriString)

            // 1. Jika skema file://, baca langsung dari path file
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val file = File(uri.path!!)
                if (file.exists()) {
                    return runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = calculateInSampleSize(bounds, targetSize)
                        }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                    }.getOrNull()
                }
            }

            // 2. Coba openInputStream untuk content://
            val fromStream = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = calculateInSampleSize(bounds, targetSize)
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
            if (fromStream != null) return fromStream

            // 3. Fallback Scoped Storage Android 10+ (API 29+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(targetSize, targetSize), null)
                }.getOrNull()
            }

            return null
        }

        private fun decodeEmbeddedFromMediaUri(context: Context, mediaUriString: String?): Bitmap? {
            if (mediaUriString.isNullOrBlank()) return null
            val targetSize = 180
            val uri = Uri.parse(mediaUriString)

            // Fallback loadThumbnail untuk URI media langsung di Android 10+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
                val thumb = runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(targetSize, targetSize), null)
                }.getOrNull()
                if (thumb != null) return thumb
            }

            // Ekstrak embedded picture (atau frame video) lewat MediaMetadataRetriever
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                val embedded = retriever.embeddedPicture
                if (embedded != null && embedded.isNotEmpty()) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(embedded, 0, embedded.size, bounds)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = calculateInSampleSize(bounds, targetSize)
                    }
                    BitmapFactory.decodeByteArray(embedded, 0, embedded.size, opts)
                } else {
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun calculateInSampleSize(bounds: BitmapFactory.Options, targetSize: Int): Int {
            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > targetSize * 2 ||
                (bounds.outHeight / sampleSize) > targetSize * 2
            ) {
                sampleSize *= 2
            }
            return sampleSize
        }
    }
}
