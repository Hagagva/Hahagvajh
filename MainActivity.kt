package com.example.psp_app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Junrar
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File

class MainActivity : FlutterActivity() {
    private val CHANNEL = "com.example.psp_app/emulator"
    private val PICK_FOLDER_REQUEST = 1001
    private var pendingFolderResult: MethodChannel.Result? = null

    private val supportedExtensions = listOf(".iso", ".cso", ".chd", ".pbp", ".elf", ".prx")

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            when (call.method) {
                "launchGame" -> {
                    val path = call.argument<String>("path")
                    val resolution = call.argument<String>("resolution") ?: "960x544"
                    val frameskip = call.argument<String>("frameskip") ?: "0"
                    val autoFrameskip = call.argument<String>("autoFrameskip") ?: "disabled"
                    val cheats = call.argument<String>("cheats") ?: "disabled"
                    val touchOpacity = call.argument<Double>("touchOpacity") ?: 0.5
                    val touchScale = call.argument<Double>("touchScale") ?: 1.0

                    if (path != null) {
                        val intent = Intent(this, EmulatorActivity::class.java).apply {
                            putExtra("ROM_PATH", path)
                            putExtra("RESOLUTION", resolution)
                            putExtra("FRAMESKIP", frameskip)
                            putExtra("AUTO_FRAMESKIP", autoFrameskip)
                            putExtra("CHEATS", cheats)
                            putExtra("TOUCH_OPACITY", touchOpacity.toFloat())
                            putExtra("TOUCH_SCALE", touchScale.toFloat())
                        }
                        startActivity(intent)
                        result.success(true)
                    } else {
                        result.error("INVALID_PATH", "مسار اللعبة غير صالح", null)
                    }
                }

                "pickFolder" -> {
                    pendingFolderResult = result
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                        addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        )
                    }
                    startActivityForResult(intent, PICK_FOLDER_REQUEST)
                }

                "scanFolder" -> {
                    val uriStr = call.argument<String>("uri")
                    if (uriStr == null) {
                        result.success(ArrayList<Any>())
                        return@setMethodCallHandler
                    }
                    Thread {
                        try {
                            val games = scanSafFolder(Uri.parse(uriStr))
                            runOnUiThread { result.success(games) }
                        } catch (e: Exception) {
                            runOnUiThread { result.error("SCAN_ERROR", e.message, null) }
                        }
                    }.start()
                }

                "extractArchive" -> {
                    val path = call.argument<String>("path")
                    val outDir = File(filesDir, "games").apply { mkdirs() }
                    if (path == null) {
                        result.error("ARG_ERROR", "المسار فارغ", null)
                        return@setMethodCallHandler
                    }
                    Thread {
                        try {
                            val file = File(path)
                            val lower = file.name.lowercase()
                            val extracted = when {
                                lower.endsWith(".7z") -> extract7z(file, outDir)
                                lower.endsWith(".rar") -> extractRar(file, outDir)
                                else -> throw IllegalArgumentException("صيغة غير مدعومة")
                            }
                            runOnUiThread { result.success(extracted) }
                        } catch (e: Exception) {
                            runOnUiThread { result.error("EXTRACT_ERROR", e.message, null) }
                        }
                    }.start()
                }

                else -> result.notImplemented()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FOLDER_REQUEST) {
            val uri = data?.data
            if (resultCode == Activity.RESULT_OK && uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                pendingFolderResult?.success(uri.toString())
            } else {
                pendingFolderResult?.success(null)
            }
            pendingFolderResult = null
        }
    }

    private fun scanSafFolder(treeUri: Uri): List<Any> {
        val resultList = ArrayList<Any>()
        val rootDoc = DocumentFile.fromTreeUri(this, treeUri) ?: return resultList

        fun traverse(dir: DocumentFile) {
            for (file in dir.listFiles()) {
                if (file.isDirectory) {
                    traverse(file)
                } else {
                    val name = file.name ?: continue
                    if (supportedExtensions.any { name.lowercase().endsWith(it) }) {
                        val gameMap = HashMap<String, Any>()
                        gameMap["name"] = name
                        gameMap["path"] = file.uri.toString()
                        gameMap["size"] = file.length()
                        resultList.add(gameMap)
                    }
                }
            }
        }

        traverse(rootDoc)
        return resultList
    }

    private fun extract7z(archiveFile: File, destDir: File): List<String> {
        val extracted = ArrayList<String>()
        SevenZFile.builder().setFile(archiveFile).get().use { sevenZ ->
            var entry = sevenZ.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val outFile = File(destDir, File(entry.name).name)
                    outFile.outputStream().use { out ->
                        val buffer = ByteArray(1024 * 1024)
                        var len: Int
                        while (sevenZ.read(buffer).also { len = it } > 0) {
                            out.write(buffer, 0, len)
                        }
                    }
                    extracted.add(outFile.absolutePath)
                }
                entry = sevenZ.nextEntry
            }
        }
        return extracted
    }

    private fun extractRar(archiveFile: File, destDir: File): List<String> {
        val files = Junrar.extract(archiveFile, destDir)
        return files.filter { it.isFile }.map { it.absolutePath }
    }
}
