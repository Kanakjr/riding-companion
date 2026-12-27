package bike.phone

import android.content.Context
import android.net.Uri
import android.os.Build
import bike.shared.Verdicts
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Export {
    fun write(context: Context, to: Uri) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val note = context.getSharedPreferences("bridge", Context.MODE_PRIVATE).getString("note", "")
        val summary = buildString {
            appendLine("Bike companion · ${time.format(Date())} · phone ${Build.MODEL}, API ${Build.VERSION.SDK_INT}")
            appendLine("Note: $note")
            for (r in Verdicts.all(Events.list, System.currentTimeMillis())) {
                appendLine("\n${r.status}  ${r.test}\n${r.detail}")
            }
        }
        context.contentResolver.openOutputStream(to)!!.use { out ->
            ZipOutputStream(out).use { zip ->
                fun add(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                }
                add("summary.txt", summary.toByteArray())
                add("log.txt", Events.list.sortedBy { it.long("t") ?: 0 }.joinToString("") { e ->
                    time.format(Date(e.long("t") ?: 0)) + "  " + e["src"] + "  " + e.type + "  " +
                        (e.f - "t" - "src").entries.joinToString(" ") { "${it.key}=${it.value}" } + "\n"
                }.toByteArray())
                Events.dir.listFiles()?.filter { it.isFile && (it.name.endsWith(".log") || it.name.endsWith(".txt")) }
                    ?.forEach { add("raw/${it.name}", it.readBytes()) }
                File(Events.dir, "icons").listFiles()?.forEach { add("icons/${it.name}", it.readBytes()) }
            }
        }
    }
}
