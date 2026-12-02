package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import java.io.File
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stale-while-revalidate for screens that read a few notes (kits, chores, habits, deck settings).
 * [MirrorVault] reads through to the real vault, reads each note and folder once per load, and keeps a copy in the
 * app's private cache. [SeedVault] serves that copy and refuses writes, so the same loader code can paint a screen
 * at once; the real read then replaces it. The vault stays the only master copy.
 */
internal object VaultMirror {
    private const val MAX_BYTES = 256 * 1024

    fun dir(ctx: Context) = File(ctx.applicationContext.cacheDir, "vault-mirror")

    internal fun file(dir: File, kind: String, path: String) = File(dir, kind + "_" + URLEncoder.encode(path, "UTF-8"))

    /** Paints with the saved copy (if there is one), then loads for real. [onSeed] runs on the main thread. */
    suspend fun <T> load(ctx: Context, tree: Uri, onSeed: (T) -> Unit, load: (Vault) -> T): T {
        val d = dir(ctx)
        val seed = withContext(Dispatchers.IO) { if (d.isDirectory) runCatching { load(SeedVault(d)) }.getOrNull() else null }
        if (seed != null) onSeed(seed)
        return withContext(Dispatchers.IO) { load(MirrorVault(appVault(ctx, tree), d)) }
    }
}

/** Reads through, once per load, and keeps what it read for [SeedVault]. Writes go straight through and clear the memo. */
internal class MirrorVault(private val real: Vault, private val dir: File) : Vault {
    private val texts = HashMap<String, String?>()
    private val lists = HashMap<String, List<Vault.Entry>>()
    private val entries = HashMap<String, Vault.Entry?>()

    private fun changed() { texts.clear(); lists.clear(); entries.clear() }

    override fun read(path: String, max: Int): String? {
        if (max != Int.MAX_VALUE) return real.read(path, max)
        if (texts.containsKey(path)) return texts[path]
        val t = real.read(path)
        texts[path] = t
        if (t != null && t.length < 256 * 1024) runCatching { dir.mkdirs(); VaultMirror.file(dir, "t", path).writeText(t) }
        return t
    }

    override fun entry(path: String): Vault.Entry? =
        if (entries.containsKey(path)) entries[path] else real.entry(path).also { entries[path] = it }

    override fun list(dir: String): List<Vault.Entry> = lists.getOrPut(dir) {
        real.list(dir).also { l ->
            runCatching {
                this.dir.mkdirs()
                VaultMirror.file(this.dir, "l", dir).writeText(l.joinToString("\n") { "${it.isDir}\t${it.modified}\t${it.size}\t${it.name}" })
            }
        }
    }

    override fun writeOnce(path: String, text: String) { changed(); real.writeOnce(path, text) }
    override fun writeBytes(path: String, bytes: ByteArray) { changed(); real.writeBytes(path, bytes) }
    override fun mkdirs(dir: String) { changed(); real.mkdirs(dir) }
    override fun create(dir: String, base: String, ext: String): String { changed(); return real.create(dir, base, ext) }
    override fun move(path: String, toDir: String): String { changed(); return real.move(path, toDir) }
    override fun delete(path: String) { changed(); real.delete(path) }
    override fun handle(path: String): Any = real.handle(path)
    override fun notes(skip: (String) -> Boolean): List<VaultNote> = real.notes(skip)
}

/** The last copy [MirrorVault] saved. Any write throws, so a loader that wants to change something skips its seed. */
internal class SeedVault(private val dir: File) : Vault {
    override fun read(path: String, max: Int): String? =
        VaultMirror.file(dir, "t", path).takeIf { it.isFile }?.readText()?.let { if (max < it.length) it.take(max) else it }

    override fun list(dir: String): List<Vault.Entry> =
        VaultMirror.file(this.dir, "l", dir).takeIf { it.isFile }?.readLines()?.mapNotNull { line ->
            val p = line.split('\t', limit = 4)
            if (p.size < 4) null else Vault.Entry(p[3], p[0] == "true", p[1].toLongOrNull() ?: 0, p[2].toLongOrNull() ?: 0)
        }.orEmpty()

    override fun entry(path: String): Vault.Entry? {
        if (path.isEmpty()) return Vault.Entry("", true, 0, 0)
        return list(path.substringBeforeLast('/', "")).firstOrNull { it.name == path.substringAfterLast('/') }
            ?: VaultMirror.file(dir, "t", path).takeIf { it.isFile }?.let { Vault.Entry(path.substringAfterLast('/'), false, it.lastModified(), it.length()) }
    }

    private fun no(): Nothing = error("Saved copy is read-only")
    override fun writeOnce(path: String, text: String) = no()
    override fun writeBytes(path: String, bytes: ByteArray) = no()
    override fun mkdirs(dir: String) = no()
    override fun create(dir: String, base: String, ext: String): String = no()
    override fun move(path: String, toDir: String): String = no()
    override fun delete(path: String) = no()
    override fun handle(path: String): Any = no()
    override fun notes(skip: (String) -> Boolean): List<VaultNote> = no()
}
