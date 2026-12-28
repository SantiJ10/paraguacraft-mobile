package net.paraguacraft.mobile

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import net.kdt.pojavlaunch.LauncherActivity
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Portabilidad y backups en 1 toque para Paraguacraft Mobile:
 * - Exportar instancias en formato estándar Modrinth (.mrpack)
 * - Backup comprimido (.zip) de mundos (saves/)
 * - Exportar e importar layouts de controles táctiles (.zip / .json) con validación y protección Zip Slip.
 */
object InstancePortability {
    private const val MAX_CONTROL_JSON_BYTES = 2 * 1024 * 1024 // 2 MB safety cap

    private fun exportDir(): File {
        val dir = File(Tools.DIR_CACHE, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun sanitizeFileName(raw: String): String {
        val clean = raw.trim()
            .replace(Regex("[^a-zA-Z0-9._-]+"), "-")
            .trim('-', '.')
        return if (clean.isEmpty()) "paraguacraft" else clean.take(48)
    }

    private fun dateStamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())

    /**
     * Exporta una instancia como archivo `.mrpack` compatible con Modrinth / Prism / Paraguacraft.
     * Incluye `modrinth.index.json` + `overrides/` (mods, config, resourcepacks, shaderpacks, options.txt).
     */
    @Throws(IOException::class)
    fun exportMrpack(profile: MinecraftProfile, instanceName: String, gameDir: File): File {
        if (!gameDir.isDirectory) {
            throw IOException("La carpeta de la instancia no existe.")
        }
        val outFile = File(exportDir(), "${sanitizeFileName(instanceName)}-${dateStamp()}.mrpack")
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")

        val indexJson = buildModrinthIndex(profile, instanceName)
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpFile))).use { zos ->
                // 1. modrinth.index.json
                zos.putNextEntry(ZipEntry("modrinth.index.json"))
                zos.write(indexJson.toString(2).toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()

                // 2. overrides/ folders & options.txt
                val includeDirs = listOf("mods", "config", "resourcepacks", "shaderpacks")
                for (sub in includeDirs) {
                    val src = File(gameDir, sub)
                    if (src.isDirectory) {
                        zipDirectory(zos, src, "overrides/$sub")
                    }
                }
                val options = File(gameDir, "options.txt")
                if (options.isFile) {
                    zipSingleFile(zos, options, "overrides/options.txt")
                }
            }
            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                throw IOException("No se pudo finalizar el archivo .mrpack")
            }
            return outFile
        } catch (e: Exception) {
            tmpFile.delete()
            if (e is IOException) throw e
            throw IOException("Error al exportar .mrpack: ${e.message}", e)
        }
    }

    private fun buildModrinthIndex(profile: MinecraftProfile, instanceName: String): JSONObject {
        val deps = JSONObject()
        val mcVer = LauncherActivity.mcVersionOf(profile).ifBlank { "1.20.1" }
        deps.put("minecraft", mcVer)

        val vid = (profile.lastVersionId ?: "").lowercase(Locale.ROOT)
        when {
            vid.contains("fabric-loader-") -> {
                val parts = profile.lastVersionId.substringAfter("fabric-loader-").split("-")
                if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                    deps.put("fabric-loader", parts[0])
                }
            }
            vid.contains("quilt-loader-") -> {
                val parts = profile.lastVersionId.substringAfter("quilt-loader-").split("-")
                if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                    deps.put("quilt-loader", parts[0])
                }
            }
            vid.startsWith("neoforge-") -> {
                val nf = profile.lastVersionId.substringAfter("neoforge-")
                if (nf.isNotBlank()) deps.put("neoforge", nf)
            }
            vid.contains("forge-") -> {
                val fg = profile.lastVersionId.substringAfter("forge-")
                if (fg.isNotBlank()) deps.put("forge", fg)
            }
        }

        return JSONObject().apply {
            put("formatVersion", 1)
            put("game", "minecraft")
            put("versionId", dateStamp())
            put("name", instanceName)
            put("summary", "Exportado desde Paraguacraft Mobile")
            put("files", JSONArray())
            put("dependencies", deps)
        }
    }

    /** Comprime todos los mundos (`saves/`) de una instancia en un `.zip` listo para compartir o guardar. */
    @Throws(IOException::class)
    fun backupWorlds(instanceName: String, gameDir: File): File {
        val savesDir = File(gameDir, "saves")
        val worlds = savesDir.listFiles { f -> f.isDirectory && File(f, "level.dat").isFile }
        if (worlds == null || worlds.isEmpty()) {
            throw IOException("Esta instancia no tiene mundos guardados en saves/.")
        }
        val outFile = File(exportDir(), "${sanitizeFileName(instanceName)}-mundos-${dateStamp()}.zip")
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpFile))).use { zos ->
                for (world in worlds) {
                    zipDirectory(zos, world, "saves/${world.name}")
                }
            }
            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                throw IOException("No se pudo guardar el backup de mundos.")
            }
            return outFile
        } catch (e: Exception) {
            tmpFile.delete()
            if (e is IOException) throw e
            throw IOException("Error al crear backup de mundos: ${e.message}", e)
        }
    }

    /** Exporta todos los archivos de controles táctiles (*.json) a un archivo `.zip`. */
    @Throws(IOException::class)
    fun exportControlsBackup(ctx: Context): File {
        ControlScheme.ensureLayoutFiles(ctx)
        val ctrlDir = File(Tools.CTRLMAP_PATH)
        val jsons = ctrlDir.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }
        if (jsons == null || jsons.isEmpty()) {
            throw IOException("No se encontraron diseños de controles para exportar.")
        }
        val outFile = File(exportDir(), "paraguacraft-controles-${dateStamp()}.zip")
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpFile))).use { zos ->
                for (f in jsons) {
                    zipSingleFile(zos, f, f.name)
                }
            }
            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                throw IOException("No se pudo guardar el backup de controles.")
            }
            return outFile
        } catch (e: Exception) {
            tmpFile.delete()
            if (e is IOException) throw e
            throw IOException("Error al exportar controles: ${e.message}", e)
        }
    }

    /**
     * Importa un archivo `.json` de controles o un `.zip` de backup a `Tools.CTRLMAP_PATH`.
     * Devuelve la cantidad de archivos JSON válidos importados.
     */
    @Throws(IOException::class)
    fun importControlsBackup(ctx: Context, uri: Uri): Int {
        val ctrlDir = File(Tools.CTRLMAP_PATH)
        if (!ctrlDir.exists() && !ctrlDir.mkdirs()) {
            throw IOException("No se pudo crear la carpeta de controles.")
        }
        val canonicalRoot = ctrlDir.canonicalPath + File.separator
        val displayName = queryDisplayName(ctx, uri) ?: "imported_controls.json"

        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir el archivo seleccionado.")

        return input.use { stream ->
            if (displayName.endsWith(".zip", ignoreCase = true)) {
                var imported = 0
                ZipInputStream(BufferedInputStream(stream)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                            val baseName = File(entry.name).name
                            val dest = File(ctrlDir, baseName)
                            if (dest.canonicalPath.startsWith(canonicalRoot)) {
                                val bytes = readBounded(zis, MAX_CONTROL_JSON_BYTES)
                                val jsonStr = String(bytes, StandardCharsets.UTF_8)
                                if (isValidControlJson(jsonStr)) {
                                    Tools.write(dest.absolutePath, jsonStr)
                                    imported++
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                if (imported == 0) {
                    throw IOException("El archivo ZIP no contenía diseños de controles válidos.")
                }
                imported
            } else {
                val bytes = readBounded(stream, MAX_CONTROL_JSON_BYTES)
                val jsonStr = String(bytes, StandardCharsets.UTF_8)
                if (!isValidControlJson(jsonStr)) {
                    throw IOException("El archivo no es un diseño de controles JSON válido.")
                }
                val safeName = sanitizeFileName(displayName.removeSuffix(".json")) + ".json"
                val dest = File(ctrlDir, safeName)
                if (!dest.canonicalPath.startsWith(canonicalRoot)) {
                    throw IOException("Nombre de archivo inválido.")
                }
                Tools.write(dest.absolutePath, jsonStr)
                1
            }
        }
    }

    private fun isValidControlJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw)
            obj.has("mControlDataList") || obj.has("version")
        } catch (_: Exception) {
            false
        }
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IOException("El archivo de controles excede el límite permitido (2 MB).")
            }
            bos.write(buf, 0, n)
        }
        return bos.toByteArray()
    }

    private fun queryDisplayName(ctx: Context, uri: Uri): String? {
        return try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun zipDirectory(zos: ZipOutputStream, dir: File, basePath: String) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name == "session.lock" || name.endsWith(".tmp") || name.endsWith(".part")) continue
            val entryName = "$basePath/$name"
            if (child.isDirectory) {
                zipDirectory(zos, child, entryName)
            } else if (child.isFile) {
                zipSingleFile(zos, child, entryName)
            }
        }
    }

    private fun zipSingleFile(zos: ZipOutputStream, file: File, entryName: String) {
        zos.putNextEntry(ZipEntry(entryName))
        BufferedInputStream(FileInputStream(file)).use { bis ->
            val buf = ByteArray(16384)
            while (true) {
                val n = bis.read(buf)
                if (n <= 0) break
                zos.write(buf, 0, n)
            }
        }
        zos.closeEntry()
    }
}
