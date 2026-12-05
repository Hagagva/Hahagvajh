package com.example.psp_app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.documentfile.provider.DocumentFile
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

class MainActivity : FlutterActivity() {
    private val CHANNEL = "com.example.psp_app/emulator"
    private val REQUEST_CODE_OPEN_TREE = 1001
    private var pendingResult: MethodChannel.Result? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        copyPpssppAssetsIfNeeded()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "pickSafFolder" -> {
                        pendingResult = result
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                        }
                        startActivityForResult(intent, REQUEST_CODE_OPEN_TREE)
                    }

                    "listSafGames" -> {
                        val treeUriStr = call.argument<String>("treeUri")
                        if (treeUriStr != null) {
                            result.success(scanSafFolder(Uri.parse(treeUriStr)))
                        } else {
                            result.success(emptyList<Map<String, String>>())
                        }
                    }

                    "launchGame" -> {
                        val romPath = call.argument<String>("romPath")
                        if (romPath != null) {
                            val intent = Intent(this, EmulatorActivity::class.java).apply {
                                putExtra("ROM_PATH", romPath)
                                putExtra("RESOLUTION", call.argument<String>("resolution") ?: "960x544")
                                putExtra("FRAMESKIP", call.argument<String>("frameskip") ?: "0")
                                putExtra("AUTO_FRAMESKIP", call.argument<String>("autoFrameskip") ?: "disabled")
                            }
                            startActivity(intent)
                            result.success(true)
                        } else {
                            result.error("INVALID_PATH", "مسار اللعبة غير صالح", null)
                        }
                    }

                    else -> result.notImplemented()
                }
            }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_OPEN_TREE) {
            val uri = data?.data
            if (resultCode == Activity.RESULT_OK && uri != null) {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                pendingResult?.success(uri.toString())
            } else {
                pendingResult?.success(null)
            }
            pendingResult = null
        }
    }

    private fun scanSafFolder(treeUri: Uri): List<Map<String, String>> {
        val games = mutableListOf<Map<String, String>>()
        val rootDir = DocumentFile.fromTreeUri(this, treeUri) ?: return games

        fun walk(dir: DocumentFile) {
            for (file in dir.listFiles()) {
                if (file.isDirectory) {
                    walk(file)
                } else {
                    val name = file.name ?: continue
                    val lower = name.lowercase()
                    if (lower.endsWith(".iso") || lower.endsWith(".cso")) {
                        games.add(
                            mapOf(
                                "name" to name,
                                "uri" to file.uri.toString(),
                                "size" to file.length().toString()
                            )
                        )
                    }
                }
            }
        }
        walk(rootDir)
        return games
    }

    private fun copyPpssppAssetsIfNeeded() {
        val targetDir = File(filesDir, "system/PPSSPP")
        if (targetDir.exists() && targetDir.listFiles()?.isNotEmpty() == true) return

        fun copyAssetFolder(assetPath: String, outDir: File) {
            outDir.mkdirs()
            val list = assets.list(assetPath) ?: return
            for (name in list) {
                val fullAssetPath = if (assetPath.isEmpty()) name else "$assetPath/$name"
                val subList = assets.list(fullAssetPath)
                val outFile = File(outDir, name)
                if (subList != null && subList.isNotEmpty()) {
                    copyAssetFolder(fullAssetPath, outFile)
                } else {
                    assets.open(fullAssetPath).use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }

        Thread { copyAssetFolder("PPSSPP", targetDir) }.start()
    }
}
