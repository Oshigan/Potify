package com.music.spotui.data.preferences

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppIconPrefTest {
    @Test
    fun switchesAliasesAndTracksSelection() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager

        // Every launcher alias referenced by AppIconPref must resolve in the merged manifest.
        for (variant in AppIconPref.Variant.entries) {
            val comp = ComponentName(ctx.packageName, "app.myspoti.engine" + variant.aliasSuffix)
            val info = pm.getActivityInfo(comp, PackageManager.MATCH_DISABLED_COMPONENTS)
            assertNotNull(info)
        }

        assertEquals(AppIconPref.Variant.CHRISTMAS, AppIconPref.current(ctx))

        AppIconPref.apply(ctx, AppIconPref.Variant.OG)
        assertEquals(AppIconPref.Variant.OG, AppIconPref.current(ctx))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherOg")),
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherChristmas")),
        )

        AppIconPref.apply(ctx, AppIconPref.Variant.SPOTIFY)
        assertEquals(AppIconPref.Variant.SPOTIFY, AppIconPref.current(ctx))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherSpotify")),
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherOg")),
        )

        AppIconPref.apply(ctx, AppIconPref.Variant.DEFAULT)
        assertEquals(AppIconPref.Variant.DEFAULT, AppIconPref.current(ctx))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherGreen")),
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherSpotify")),
        )
    }

    @Test
    fun upgradesDefaultIconToChristmasOnce() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        ctx.getSharedPreferences("app_icon_pref", Context.MODE_PRIVATE).edit().clear().commit()
        pm.setComponentEnabledSetting(
            ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherGreen"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        AppIconPref.applySeasonalDefaultIfNeeded(ctx)
        assertEquals(AppIconPref.Variant.CHRISTMAS, AppIconPref.current(ctx))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "app.myspoti.engine.ui.LauncherGreen")),
        )
        // Switching back to DEFAULT afterward must stick and not flip back to Christmas.
        AppIconPref.apply(ctx, AppIconPref.Variant.DEFAULT)
        AppIconPref.applySeasonalDefaultIfNeeded(ctx)
        assertEquals(AppIconPref.Variant.DEFAULT, AppIconPref.current(ctx))
    }
}
