package io.github.mangi.eta.home

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.RemoteViews
import android.widget.Toast
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.MainActivity

/**
 * Home screen widget providing one-tap access to quick chat, voice overlay,
 * full app, and the always-on draggable floating assistant bubble.
 */
class AssistantWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = buildViews(context)
        appWidgetIds.forEach { widgetId ->
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_BUBBLE -> {
                if (!Settings.canDrawOverlays(context)) {
                    Toast.makeText(
                        context,
                        "Allow 'Display over other apps' to turn on the floating bubble.",
                        Toast.LENGTH_LONG,
                    ).show()
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(permIntent) }
                } else {
                    FloatingAssistantService.toggle(context)
                }
            }
        }
    }

    companion object {
        private const val ACTION_TOGGLE_BUBBLE = "io.github.mangi.eta.home.ACTION_TOGGLE_BUBBLE"
        private const val REQ_APP = 7101
        private const val REQ_ASK = 7102
        private const val REQ_MIC = 7103
        private const val REQ_BUBBLE = 7104

        private fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_assistant)
            val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val appIntent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_app_btn,
                PendingIntent.getActivity(context, REQ_APP, appIntent, immutable),
            )

            val askIntent = Intent(context, QuickAssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_ask_btn,
                PendingIntent.getActivity(context, REQ_ASK, askIntent, immutable),
            )

            val micIntent = Intent(context, QuickAssistantActivity::class.java)
                .putExtra(QuickAssistantActivity.EXTRA_START_VOICE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_mic_btn,
                PendingIntent.getActivity(context, REQ_MIC, micIntent, immutable),
            )

            val toggleBubbleIntent = Intent(context, AssistantWidgetProvider::class.java)
                .setAction(ACTION_TOGGLE_BUBBLE)
            views.setOnClickPendingIntent(
                R.id.widget_bubble_btn,
                PendingIntent.getBroadcast(context, REQ_BUBBLE, toggleBubbleIntent, immutable),
            )

            return views
        }
    }
}
