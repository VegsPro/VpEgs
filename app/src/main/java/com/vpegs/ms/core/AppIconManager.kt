package com.vpegs.ms.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.vpegs.ms.R
import com.vpegs.ms.data.Prefs

/**
 * Switches launcher icon via activity-alias components.
 * Only one alias is enabled at a time.
 */
object AppIconManager {

    data class IconStyle(
        val id: String,
        val title: String,
        /** Full-color preview / large icon */
        val previewRes: Int,
        /** Launcher mipmap */
        val launcherRes: Int,
        /** White silhouette for notification small icon */
        val statRes: Int,
        /** Component class suffix for alias: .MainActivityAlias_xxx */
        val aliasSuffix: String
    )

    val STYLES: List<IconStyle> = listOf(
        IconStyle("blue_cyan", "Синий cyan", R.drawable.app_icon_blue_cyan, R.mipmap.ic_launcher_blue_cyan, R.drawable.ic_stat_blue_cyan, "MainActivityAlias_blue_cyan"),
        IconStyle("violet", "Фиолетовый", R.drawable.app_icon_violet, R.mipmap.ic_launcher_violet, R.drawable.ic_stat_violet, "MainActivityAlias_violet"),
        IconStyle("neon_green", "Неон green", R.drawable.app_icon_neon_green, R.mipmap.ic_launcher_neon_green, R.drawable.ic_stat_neon_green, "MainActivityAlias_neon_green"),
        IconStyle("silver", "Серебро", R.drawable.app_icon_silver, R.mipmap.ic_launcher_silver, R.drawable.ic_stat_silver, "MainActivityAlias_silver"),
        IconStyle("electric_blue", "Электрик", R.drawable.app_icon_electric_blue, R.mipmap.ic_launcher_electric_blue, R.drawable.ic_stat_electric_blue, "MainActivityAlias_electric_blue"),
        IconStyle("minimal_blue", "Минимал", R.drawable.app_icon_minimal_blue, R.mipmap.ic_launcher_minimal_blue, R.drawable.ic_stat_minimal_blue, "MainActivityAlias_minimal_blue"),
        IconStyle("cyber", "Кибер", R.drawable.app_icon_cyber, R.mipmap.ic_launcher_cyber, R.drawable.ic_stat_cyber, "MainActivityAlias_cyber"),
        IconStyle("glass_blue", "Glass", R.drawable.app_icon_glass_blue, R.mipmap.ic_launcher_glass_blue, R.drawable.ic_stat_glass_blue, "MainActivityAlias_glass_blue"),
        IconStyle("lava", "Лава", R.drawable.app_icon_lava, R.mipmap.ic_launcher_lava, R.drawable.ic_stat_lava, "MainActivityAlias_lava"),
    )

    const val DEFAULT_ID = "blue_cyan"

    fun styleById(id: String): IconStyle =
        STYLES.find { it.id == id } ?: STYLES.first { it.id == DEFAULT_ID }

    fun currentId(ctx: Context): String {
        val saved = Prefs.loadAppIconId(ctx)
        return if (STYLES.any { it.id == saved }) saved else DEFAULT_ID
    }

    fun current(ctx: Context): IconStyle = styleById(currentId(ctx))

    fun notificationIconRes(ctx: Context): Int = current(ctx).statRes

    fun largeIconRes(ctx: Context): Int = current(ctx).previewRes

    /**
     * Enable the alias for [id], disable all others.
     * Never disables all aliases.
     */
    fun applyIcon(ctx: Context, id: String): Boolean {
        val target = styleById(id)
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        try {
            // Enable target first, then disable others — never leave zero launchers
            val targetCn = ComponentName(pkg, "$pkg.${target.aliasSuffix}")
            pm.setComponentEnabledSetting(
                targetCn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            for (s in STYLES) {
                if (s.id == target.id) continue
                val cn = ComponentName(pkg, "$pkg.${s.aliasSuffix}")
                pm.setComponentEnabledSetting(
                    cn,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            // Disable default MainActivity launcher filter if it was left enabled
            // (MainActivity itself stays enabled — aliases point to it)
            Prefs.saveAppIconId(ctx, target.id)
            DebugLog.i("appIcon → ${target.id}")
            return true
        } catch (e: Exception) {
            DebugLog.e("appIcon apply", e)
            // recovery: force default on
            try {
                val def = styleById(DEFAULT_ID)
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, "$pkg.${def.aliasSuffix}"),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            } catch (_: Exception) {}
            return false
        }
    }

    /** Sync aliases with saved preference at cold start. */
    fun syncOnLaunch(ctx: Context) {
        val id = currentId(ctx)
        applyIcon(ctx, id)
    }
}
