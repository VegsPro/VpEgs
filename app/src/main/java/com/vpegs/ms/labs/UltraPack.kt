package com.vpegs.ms.labs

import android.content.Context
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * UltraPack — resource pack integrity / incremental maintenance.
 *
 * Honest scope for current builds:
 * - Does NOT rewrite the signed APK or strip native libs from the install package.
 * - Manages optional packed assets under filesDir/ultrapack/ with SHA-256 manifest.
 * - Supports verify / incremental apply / cleanup of temp data.
 * - Gradle UltraPack variant can later drop assets into assets/ultrapack/; runtime extracts only changed files.
 *
 * User toggle controls experimental maintenance UI; required app code always loads from the APK as usual.
 */
object UltraPackManager {
    private const val DIR = "ultrapack"
    private const val MANIFEST = "manifest.json"
    private const val STAGING = "staging"
    private const val ACTIVE = "active"

    data class Status(
        val installed: Boolean,
        val resourceSetId: String,
        val fileCount: Int,
        val totalBytes: Long,
        val message: String
    )

    fun root(ctx: Context) = File(ctx.filesDir, DIR)
    fun activeDir(ctx: Context) = File(root(ctx), ACTIVE)
    fun stagingDir(ctx: Context) = File(root(ctx), STAGING)

    fun enabled(ctx: Context) = Prefs.spPublic(ctx).getBoolean("ultrapack_on", false)
    fun setEnabled(ctx: Context, v: Boolean) =
        Prefs.spPublic(ctx).edit().putBoolean("ultrapack_on", v).apply()

    fun status(ctx: Context): Status {
        val man = File(activeDir(ctx), MANIFEST)
        if (!man.exists()) {
            return Status(false, "—", 0, 0, "Ресурсы UltraPack не установлены (стандартный APK)")
        }
        return try {
            val j = JSONObject(man.readText())
            val files = j.optJSONArray("files") ?: JSONArray()
            var total = 0L
            for (i in 0 until files.length()) {
                total += files.getJSONObject(i).optLong("originalSize", 0)
            }
            Status(
                true,
                j.optString("resourceSetId", "—"),
                files.length(),
                total,
                "OK · ${files.length()} файлов · set ${j.optString("resourceSetId")}"
            )
        } catch (e: Exception) {
            Status(false, "—", 0, 0, "Повреждён manifest: ${e.message}")
        }
    }

    suspend fun verify(ctx: Context): String = withContext(Dispatchers.IO) {
        val manFile = File(activeDir(ctx), MANIFEST)
        if (!manFile.exists()) {
            // Try seed empty manifest for future packs
            ensureDirs(ctx)
            writeEmptyManifest(ctx)
            return@withContext "Нет упакованных ресурсов. Создан пустой manifest для будущих пакетов."
        }
        val j = try {
            JSONObject(manFile.readText())
        } catch (e: Exception) {
            return@withContext "Manifest invalid: ${e.message}"
        }
        val files = j.optJSONArray("files") ?: JSONArray()
        if (files.length() == 0) {
            return@withContext "Manifest пуст (0 файлов) — OK для Standard Build"
        }
        var ok = 0
        var bad = 0
        val base = activeDir(ctx)
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val rel = f.getString("path")
            if (!isSafePath(rel)) {
                bad++; continue
            }
            val target = File(base, rel)
            if (!target.exists()) {
                bad++; continue
            }
            val sha = sha256(target)
            if (sha.equals(f.optString("sha256"), true)) ok++ else bad++
        }
        DebugLog.i("ultrapack verify ok=$ok bad=$bad")
        if (bad == 0) "Целостность OK: $ok файлов"
        else "Проблемы: $bad файлов (ok=$ok)"
    }

    suspend fun cleanupTemp(ctx: Context): String = withContext(Dispatchers.IO) {
        val st = stagingDir(ctx)
        if (st.exists()) st.deleteRecursively()
        ensureDirs(ctx)
        "Временные файлы очищены"
    }

    /**
     * Apply incremental pack from assets/ultrapack/pack.bin + manifest.json if present.
     * Only extracts files whose sha differs from installed.
     */
    suspend fun applyFromAssetsIfPresent(ctx: Context, onProgress: (Float, String) -> Unit = { _, _ -> }): String =
        withContext(Dispatchers.IO) {
            val am = ctx.assets
            val names = try {
                am.list("ultrapack")?.toList().orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            if (names.isEmpty()) {
                onProgress(1f, "Нет assets/ultrapack")
                return@withContext "В APK нет пакета UltraPack (Standard Build)"
            }
            val manName = names.find { it == "manifest.json" }
                ?: return@withContext "Нет manifest.json в assets/ultrapack"
            val manText = am.open("ultrapack/$manName").bufferedReader().readText()
            val newMan = JSONObject(manText)
            val files = newMan.optJSONArray("files") ?: JSONArray()
            ensureDirs(ctx)
            val staging = stagingDir(ctx)
            staging.deleteRecursively()
            staging.mkdirs()
            val oldManFile = File(activeDir(ctx), MANIFEST)
            val oldHashes = mutableMapOf<String, String>()
            if (oldManFile.exists()) {
                try {
                    val oj = JSONObject(oldManFile.readText())
                    val of = oj.optJSONArray("files") ?: JSONArray()
                    for (i in 0 until of.length()) {
                        val o = of.getJSONObject(i)
                        oldHashes[o.getString("path")] = o.optString("sha256")
                    }
                } catch (_: Exception) {}
            }
            var changed = 0
            val total = files.length().coerceAtLeast(1)
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val path = f.getString("path")
                if (!isSafePath(path)) continue
                val sha = f.optString("sha256")
                if (oldHashes[path]?.equals(sha, true) == true) {
                    // copy from active to staging to keep set complete
                    val src = File(activeDir(ctx), path)
                    if (src.exists()) {
                        val dst = File(staging, path)
                        dst.parentFile?.mkdirs()
                        src.copyTo(dst, overwrite = true)
                    }
                } else {
                    // asset payload: ultrapack/files/<path>
                    try {
                        am.open("ultrapack/files/$path").use { input ->
                            val dst = File(staging, path)
                            dst.parentFile?.mkdirs()
                            dst.outputStream().use { input.copyTo(it) }
                        }
                        val got = sha256(File(staging, path))
                        if (sha.isNotBlank() && !got.equals(sha, true)) {
                            return@withContext "SHA mismatch: $path"
                        }
                        changed++
                    } catch (e: Exception) {
                        DebugLog.e("ultrapack extract $path", e)
                        return@withContext "Ошибка извлечения $path: ${e.message}"
                    }
                }
                onProgress((i + 1).toFloat() / total, path)
            }
            File(staging, MANIFEST).writeText(newMan.toString(2))
            // atomic-ish swap
            val active = activeDir(ctx)
            val backup = File(root(ctx), "active.bak")
            if (active.exists()) {
                backup.deleteRecursively()
                active.renameTo(backup)
            }
            if (!staging.renameTo(active)) {
                // restore
                if (backup.exists()) backup.renameTo(active)
                return@withContext "Не удалось активировать staging"
            }
            backup.deleteRecursively()
            "Инкрементально обновлено: изменено $changed из ${files.length()}"
        }

    private fun ensureDirs(ctx: Context) {
        root(ctx).mkdirs()
        activeDir(ctx).mkdirs()
        stagingDir(ctx).mkdirs()
    }

    private fun writeEmptyManifest(ctx: Context) {
        val j = JSONObject()
            .put("formatVersion", 1)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("resourceSetId", "empty-${BuildConfig.VERSION_CODE}")
            .put("compression", "none")
            .put("files", JSONArray())
        File(activeDir(ctx), MANIFEST).writeText(j.toString(2))
    }

    private fun isSafePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.contains("..")) return false
        if (path.contains('\\')) return false
        return true
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
