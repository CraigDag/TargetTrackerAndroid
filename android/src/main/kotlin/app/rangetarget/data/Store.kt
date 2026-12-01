package app.rangetarget.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/** What a restore from a backup added. */
data class RestoreResult(val sessionsAdded: Int, val sessionsAlreadyHere: Int, val kitAdded: Int)

/**
 * Everything the app saves, as JSON files in the app's private folder:
 * settings.json, kit.json and sessions/<id>/session.json beside that
 * session's photos. Nothing leaves the phone unless the shooter exports it.
 */
class Store(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sessionsDir = File(root, "sessions").apply { mkdirs() }

    private val _settings = MutableStateFlow(read("settings.json") ?: Settings())
    val settings: StateFlow<Settings> = _settings
    private val _kit = MutableStateFlow(read("kit.json") ?: Kit())
    val kit: StateFlow<Kit> = _kit
    private val _sessions = MutableStateFlow(loadSessions())
    /** Newest first. */
    val sessions: StateFlow<List<StoredSession>> = _sessions

    val dataRoot: File get() = root

    @Synchronized fun saveSettings(s: Settings) { _settings.value = s; write(File(root, "settings.json"), json.encodeToString(Settings.serializer(), s)) }

    @Synchronized fun saveKit(k: Kit) { _kit.value = k; write(File(root, "kit.json"), json.encodeToString(Kit.serializer(), k)) }

    fun session(id: String): StoredSession? = _sessions.value.firstOrNull { it.id == id }

    fun sessionDir(id: String) = File(sessionsDir, id).apply { mkdirs() }

    @Synchronized fun saveSession(s: StoredSession) {
        write(File(sessionDir(s.id), "session.json"), json.encodeToString(StoredSession.serializer(), s))
        _sessions.value = (_sessions.value.filter { it.id != s.id } + s).sortedByDescending { it.createdAt }
    }

    @Synchronized fun update(id: String, change: (StoredSession) -> StoredSession): StoredSession {
        val s = change(session(id) ?: error("Session not found"))
        saveSession(s)
        return s
    }

    @Synchronized fun deleteSession(id: String) {
        File(sessionsDir, id).deleteRecursively()
        _sessions.value = _sessions.value.filter { it.id != id }
    }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** A file named relative to the data folder, such as a kit photo. */
    fun file(name: String) = File(root, name)

    /**
     * Keeps a copy of [source] as a kit photo: turned upright and made smaller
     * (long side about 1280 px), so kit photos stay small. Returns its name.
     */
    fun saveKitPhoto(id: String, source: File): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= KIT_PHOTO_PX) sample *= 2
        val raw = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Couldn't read that photo")
        val turn = when (runCatching { ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
        }
        val k = minOf(1f, KIT_PHOTO_PX.toFloat() / maxOf(raw.width, raw.height))
        val m = Matrix().apply { postScale(k, k); postRotate(turn) }
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        val name = "$KIT_PHOTOS/$id-${System.currentTimeMillis()}.jpg"
        val f = file(name).apply { parentFile?.mkdirs() }
        f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (out !== raw) out.recycle()
        raw.recycle()
        return name
    }

    /** Removes a kit photo that nothing uses any more. */
    fun deleteKitPhoto(name: String?) {
        if (name == null || !name.startsWith("$KIT_PHOTOS/")) return
        val k = _kit.value
        if ((k.guns + k.ammo + k.targets).none { it.kitPhoto == name }) file(name).delete()
    }

    /**
     * Adds what an "Export everything" backup holds: sessions not already on this
     * phone (with their photos) and kit items not already here. Nothing on the
     * phone is changed or removed; settings stay as they are.
     */
    @Synchronized fun restore(input: InputStream): RestoreResult {
        val tmp = File(root, "restore-tmp").apply { deleteRecursively(); mkdirs() }
        try {
            val base = tmp.canonicalPath + File.separator
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    // Never write outside the temporary folder, whatever the entry's name says.
                    val f = File(tmp, e.name).canonicalFile
                    if (!f.path.startsWith(base)) continue
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zip.copyTo(it) }
                }
            }
            val have = _sessions.value.map { it.id }.toSet()
            var added = 0; var already = 0
            File(tmp, "sessions").listFiles()?.filter { it.isDirectory }?.forEach { d ->
                val s = runCatching { json.decodeFromString(StoredSession.serializer(), File(d, "session.json").readText()) }.getOrNull() ?: return@forEach
                if (s.id != d.name) return@forEach
                if (s.id in have) { already++; return@forEach }
                d.copyRecursively(File(sessionsDir, s.id), overwrite = true)
                added++
            }
            var kitAdded = 0
            runCatching { json.decodeFromString(Kit.serializer(), File(tmp, "kit.json").readText()) }.getOrNull()?.let { inK ->
                val k = _kit.value
                val guns = inK.guns.filter { g -> k.guns.none { it.id == g.id } }
                val ammo = inK.ammo.filter { a -> k.ammo.none { it.id == a.id } }
                val targets = inK.targets.filter { t -> k.targets.none { it.id == t.id } }
                kitAdded = guns.size + ammo.size + targets.size
                // Bring their photos along (only names inside the kit photo folder).
                (guns + ammo + targets).mapNotNull { it.kitPhoto }.filter { it.startsWith("$KIT_PHOTOS/") && !it.contains("..") }.forEach { name ->
                    val from = File(tmp, name)
                    if (from.isFile && !file(name).exists()) from.copyTo(file(name))
                }
                if (kitAdded > 0) saveKit(k.copy(guns = k.guns + guns, ammo = k.ammo + ammo, targets = k.targets + targets))
            }
            _sessions.value = loadSessions()
            return RestoreResult(added, already, kitAdded)
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun gun(id: String?) = id?.let { g -> _kit.value.guns.firstOrNull { it.id == g } }
    fun ammo(id: String?) = id?.let { a -> _kit.value.ammo.firstOrNull { it.id == a } }

    companion object {
        const val KIT_PHOTOS = "kit-photos"
        const val KIT_PHOTO_PX = 1280
    }

    private fun loadSessions(): List<StoredSession> =
        (sessionsDir.listFiles() ?: emptyArray()).mapNotNull { d ->
            runCatching { json.decodeFromString(StoredSession.serializer(), File(d, "session.json").readText()) }.getOrNull()
        }.sortedByDescending { it.createdAt }

    private inline fun <reified T> read(name: String): T? =
        runCatching { json.decodeFromString<T>(File(root, name).readText()) }.getOrNull()

    /** Write to a temporary file and rename, so a crash never leaves half a file. */
    private fun write(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
