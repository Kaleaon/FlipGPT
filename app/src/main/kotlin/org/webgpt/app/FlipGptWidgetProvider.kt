package org.webgpt.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews

/**
 * Home-screen widget: New chat and Settings in plain sight.
 *
 * Declared in the manifest with the APPWIDGET_UPDATE intent;
 * launchers that support widgets offer it in their widget
 * picker, others simply never show it. The widget carries no
 * state and never refreshes itself (updatePeriodMillis=0) —
 * it is two buttons. New chat sends MainActivity the same
 * action as the launcher shortcut and Quick Settings tile, so
 * a cold launch starts fresh without forgetting the remembered
 * chat and a warm one closes popups/fullscreen first; Settings
 * names its activity directly, as its shortcut does.
 *
 * Which button opens what, the request codes that keep the
 * two pending intents distinct, and the flags each Android
 * version gets are [HomeWidget]'s decisions.
 */
class FlipGptWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        widgetIds: IntArray,
    ) {
        for (id in widgetIds) {
            manager.updateAppWidget(id, views(context))
        }
    }

    private fun views(context: Context): RemoteViews {
        val views = RemoteViews(
            context.packageName,
            R.layout.widget_flipgpt,
        )
        views.setOnClickPendingIntent(
            R.id.widget_new_chat,
            pending(context, HomeWidget.Target.NEW_CHAT),
        )
        views.setOnClickPendingIntent(
            R.id.widget_settings,
            pending(context, HomeWidget.Target.SETTINGS),
        )
        return views
    }

    private fun pending(
        context: Context,
        target: HomeWidget.Target,
    ): PendingIntent {
        val activity = when (target) {
            HomeWidget.Target.NEW_CHAT -> MainActivity::class.java
            HomeWidget.Target.SETTINGS -> SettingsActivity::class.java
        }
        val intent = Intent(context, activity).apply {
            action = HomeWidget.actionFor(target)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        return PendingIntent.getActivity(
            context,
            HomeWidget.requestCode(target),
            intent,
            HomeWidget.pendingFlags(Build.VERSION.SDK_INT),
        )
    }
}
