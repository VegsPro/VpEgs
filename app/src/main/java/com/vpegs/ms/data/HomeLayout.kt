package com.vpegs.ms.data

import org.json.JSONArray
import org.json.JSONObject

/** Stable types for home-screen building blocks. */
enum class HomeElementType {
    STATUS,
    POWER,
    SERVER,
    PING,
    IP,
    SUB_TRAFFIC,
    STATS_UP,
    STATS_DOWN,
    SPEED_UP,
    SPEED_DOWN,
    DURATION,
    UPDATE_BANNER,
    BEST_HINT,
    ACTIONS
}

enum class HomeSizeMode { COMPACT, NORMAL, LARGE }
enum class HomeWidthMode { FULL, CONTENT }
enum class HomeAlign { START, CENTER, END }

data class HomeElementConfig(
    val id: String,
    val type: HomeElementType,
    val order: Int,
    val visible: Boolean = true,
    val sizeMode: HomeSizeMode = HomeSizeMode.NORMAL,
    val widthMode: HomeWidthMode = HomeWidthMode.FULL,
    val alignment: HomeAlign = HomeAlign.CENTER,
    val backgroundEnabled: Boolean = true,
    val borderEnabled: Boolean = true,
    val cornerRadius: Int = 16,
    val showTitle: Boolean = true
)

data class HomeLayoutConfig(
    val version: Int = 1,
    val elements: List<HomeElementConfig> = defaultElements(),
    val presetId: String = "standard"
) {
    fun sortedVisible(): List<HomeElementConfig> =
        elements.filter { it.visible }.sortedBy { it.order }

    fun sortedAll(): List<HomeElementConfig> =
        elements.sortedBy { it.order }

    companion object {
        fun defaultElements(): List<HomeElementConfig> = listOf(
            HomeElementConfig("el_update", HomeElementType.UPDATE_BANNER, 0),
            HomeElementConfig("el_status", HomeElementType.STATUS, 1, backgroundEnabled = false, borderEnabled = false),
            HomeElementConfig("el_power", HomeElementType.POWER, 2, backgroundEnabled = false, borderEnabled = false, sizeMode = HomeSizeMode.LARGE),
            HomeElementConfig("el_actions", HomeElementType.ACTIONS, 3, backgroundEnabled = false, borderEnabled = false),
            HomeElementConfig("el_server", HomeElementType.SERVER, 4),
            HomeElementConfig("el_sub", HomeElementType.SUB_TRAFFIC, 5),
            HomeElementConfig("el_ip", HomeElementType.IP, 6),
            HomeElementConfig("el_stats_up", HomeElementType.STATS_UP, 7),
            HomeElementConfig("el_stats_down", HomeElementType.STATS_DOWN, 8),
            HomeElementConfig("el_speed_up", HomeElementType.SPEED_UP, 9),
            HomeElementConfig("el_speed_down", HomeElementType.SPEED_DOWN, 10),
            HomeElementConfig("el_duration", HomeElementType.DURATION, 11),
            HomeElementConfig("el_ping", HomeElementType.PING, 12, visible = false),
            HomeElementConfig("el_hint", HomeElementType.BEST_HINT, 13, backgroundEnabled = true)
        )

        fun preset(id: String): HomeLayoutConfig {
            val base = defaultElements()
            return when (id) {
                "minimal" -> HomeLayoutConfig(
                    elements = base.map {
                        when (it.type) {
                            HomeElementType.STATUS, HomeElementType.POWER, HomeElementType.SERVER, HomeElementType.DURATION ->
                                it.copy(visible = true)
                            HomeElementType.UPDATE_BANNER -> it.copy(visible = true)
                            else -> it.copy(visible = false)
                        }
                    },
                    presetId = "minimal"
                )
                "stats_focus" -> HomeLayoutConfig(
                    elements = base.map {
                        when (it.type) {
                            HomeElementType.POWER -> it.copy(order = 0)
                            HomeElementType.DURATION -> it.copy(order = 1, visible = true)
                            HomeElementType.SPEED_UP, HomeElementType.SPEED_DOWN -> it.copy(order = 2 + it.order % 2, visible = true)
                            HomeElementType.STATS_UP, HomeElementType.STATS_DOWN -> it.copy(visible = true)
                            HomeElementType.STATUS -> it.copy(order = 20)
                            else -> it
                        }
                    }.sortedBy { it.order }.mapIndexed { i, e -> e.copy(order = i) },
                    presetId = "stats_focus"
                )
                "compact" -> HomeLayoutConfig(
                    elements = base.map {
                        it.copy(
                            sizeMode = HomeSizeMode.COMPACT,
                            visible = it.type !in setOf(HomeElementType.BEST_HINT, HomeElementType.PING)
                        )
                    },
                    presetId = "compact"
                )
                else -> HomeLayoutConfig(elements = base, presetId = "standard")
            }
        }

        fun toJson(cfg: HomeLayoutConfig): String {
            val arr = JSONArray()
            cfg.elements.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("type", e.type.name)
                        .put("order", e.order)
                        .put("visible", e.visible)
                        .put("size", e.sizeMode.name)
                        .put("width", e.widthMode.name)
                        .put("align", e.alignment.name)
                        .put("bg", e.backgroundEnabled)
                        .put("border", e.borderEnabled)
                        .put("radius", e.cornerRadius)
                        .put("title", e.showTitle)
                )
            }
            return JSONObject()
                .put("version", cfg.version)
                .put("preset", cfg.presetId)
                .put("elements", arr)
                .toString()
        }

        fun fromJson(raw: String?): HomeLayoutConfig {
            if (raw.isNullOrBlank()) return HomeLayoutConfig()
            return try {
                val o = JSONObject(raw)
                val arr = o.optJSONArray("elements") ?: return HomeLayoutConfig()
                val list = mutableListOf<HomeElementConfig>()
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val type = try {
                        HomeElementType.valueOf(e.optString("type"))
                    } catch (_: Exception) {
                        continue
                    }
                    list.add(
                        HomeElementConfig(
                            id = e.optString("id").ifBlank { "el_$i" },
                            type = type,
                            order = e.optInt("order", i),
                            visible = e.optBoolean("visible", true),
                            sizeMode = try {
                                HomeSizeMode.valueOf(e.optString("size", "NORMAL"))
                            } catch (_: Exception) {
                                HomeSizeMode.NORMAL
                            },
                            widthMode = try {
                                HomeWidthMode.valueOf(e.optString("width", "FULL"))
                            } catch (_: Exception) {
                                HomeWidthMode.FULL
                            },
                            alignment = try {
                                HomeAlign.valueOf(e.optString("align", "CENTER"))
                            } catch (_: Exception) {
                                HomeAlign.CENTER
                            },
                            backgroundEnabled = e.optBoolean("bg", true),
                            borderEnabled = e.optBoolean("border", true),
                            cornerRadius = e.optInt("radius", 16),
                            showTitle = e.optBoolean("title", true)
                        )
                    )
                }
                // merge missing new types from defaults
                val have = list.map { it.type }.toSet()
                val defaults = defaultElements()
                defaults.filter { it.type !in have }.forEach { list.add(it.copy(order = list.size + it.order)) }
                HomeLayoutConfig(
                    version = o.optInt("version", 1),
                    elements = list.sortedBy { it.order }.mapIndexed { i, e -> e.copy(order = i) },
                    presetId = o.optString("preset", "standard")
                )
            } catch (_: Exception) {
                HomeLayoutConfig()
            }
        }
    }
}
