package com.music.spotui.data.preferences

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.myspoti.engine.R
import kotlin.system.exitProcess

/**
 * Runtime launcher app-icon switcher backed by AndroidManifest `<activity-alias>` entries.
 * Only one launcher alias stays enabled at a time so users can customize their home screen icon
 * without recreating broken shortcuts.
 */
object AppIconPref {
    private const val MANIFEST_NAMESPACE = "app.myspoti.engine"

    enum class Variant(
        val aliasSuffix: String,
        val labelRes: Int,
        val previewRes: Int,
        val isVectorFg: Boolean = false,
    ) {
        DEFAULT(".ui.LauncherGreen", R.string.app_icon_default, R.drawable.ic_launcher_foreground, isVectorFg = true),
        SPOTIFY(".ui.LauncherSpotify", R.string.app_icon_spotify, R.drawable.ic_icon_spotify),
        MINIMALISTIC(".ui.LauncherMinimalistic", R.string.app_icon_minimalistic, R.drawable.ic_icon_minimalistic),
        APPLE_MUSIC(".ui.LauncherAppleMusic", R.string.app_icon_apple_music, R.drawable.ic_icon_apple_music),
        DOOMSDAY(".ui.LauncherDoomsday", R.string.app_icon_doomsday, R.drawable.ic_icon_doomsday),
        DUNE(".ui.LauncherDune", R.string.app_icon_dune, R.drawable.ic_icon_dune),
        GTA_VI(".ui.LauncherGtaVi", R.string.app_icon_gta_vi, R.drawable.ic_icon_gta_vi),
    }

    private fun component(context: Context, variant: Variant): ComponentName =
        ComponentName(context.packageName, MANIFEST_NAMESPACE + variant.aliasSuffix)

    fun current(context: Context): Variant {
        val pm = context.packageManager
        for (v in Variant.entries) {
            val state = pm.getComponentEnabledSetting(component(context, v))
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return v
        }
        return Variant.DEFAULT
    }

    fun apply(context: Context, chosen: Variant) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(
            component(context, chosen),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        for (v in Variant.entries) {
            if (v == chosen) continue
            pm.setComponentEnabledSetting(
                component(context, v),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun restartApp(context: Context, variant: Variant) {
        val launch = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component(context, variant))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val fallback = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) }
        runCatching { context.startActivity(launch) }.onFailure { fallback?.let(context::startActivity) }
        (context as? Activity)?.finishAffinity()
        exitProcess(0)
    }
}
