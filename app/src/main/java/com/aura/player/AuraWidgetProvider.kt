package com.aura.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import androidx.core.content.ContextCompat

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
        val bitmap = artworkUriStr?.let { loadScaledArtwork(context, it) }

        appWidgetIds.forEach { widgetId ->
            val views = buildRemoteViews(context, title, artist, isPlaying, bitmap)
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_PLAY_PAUSE,
            ACTION_WIDGET_NEXT,
            ACTION_WIDGET_PREV -> {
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

        private const val WIDGET_PREFS = "aura_widget_prefs"
        private const val KEY_TITLE = "widget_title"
        private const val KEY_ARTIST = "widget_artist"
        private const val KEY_IS_PLAYING = "widget_is_playing"
        private const val KEY_ARTWORK_URI = "widget_artwork_uri"

        fun updateAllWidgets(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artworkUri: Uri?
        ) {
            val safeTitle = title.ifBlank { context.getString(R.string.widget_no_track) }
            val safeArtist = artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
            val artworkStr = artworkUri?.toString()

            context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TITLE, safeTitle)
                .putString(KEY_ARTIST, safeArtist)
                .putBoolean(KEY_IS_PLAYING, isPlaying)
                .putString(KEY_ARTWORK_URI, artworkStr)
                .apply()

            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, AuraWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val bitmap = artworkStr?.let { loadScaledArtwork(context, it) }
            val views = buildRemoteViews(context, safeTitle, safeArtist, isPlaying, bitmap)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            artworkBitmap: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_aura_player)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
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
            return views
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

        private fun loadScaledArtwork(context: Context, uriString: String): Bitmap? {
            return runCatching {
                val uri = Uri.parse(uriString)
                val targetSize = 144
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                var sampleSize = 1
                while ((bounds.outWidth / sampleSize) > targetSize * 2 ||
                    (bounds.outHeight / sampleSize) > targetSize * 2
                ) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
        }
    }
}
