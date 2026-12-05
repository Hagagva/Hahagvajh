package com.example.psp_app

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import java.io.File

class EmulatorActivity : AppCompatActivity() {
    private var retroView: GLRetroView? = null
    private lateinit var statesDir: File
    private var romKey: String = "default"
    private var currentSlot: Int = 1
    private var isFastForward: Boolean = false

    private var touchOpacity: Float = 0.5f
    private var touchScale: Float = 1.0f

    private var fpsTextView: TextView? = null
    private var frameCount = 0
    private var lastFpsTime = 0L
    private var isActivityActive = false

    private val fpsCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isActivityActive) return
            if (lastFpsTime == 0L) lastFpsTime = frameTimeNanos
            frameCount++
            val elapsed = frameTimeNanos - lastFpsTime
            if (elapsed >= 1_000_000_000L) {
                val fps = (frameCount * 1_000_000_000L / elapsed).toInt()
                fpsTextView?.text = "FPS: $fps"
                frameCount = 0
                lastFpsTime = frameTimeNanos
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rawPath = intent.getStringExtra("ROM_PATH")
        if (rawPath == null) {
            showError("مسار اللعبة فارغ (ROM_PATH is null)")
            return
        }

        touchOpacity = intent.getFloatExtra("TOUCH_OPACITY", 0.5f).coerceIn(0.15f, 1.0f)
        touchScale = intent.getFloatExtra("TOUCH_SCALE", 1.0f).coerceIn(0.7f, 1.4f)

        val coreFile = File(applicationInfo.nativeLibraryDir, "libppsspp_libretro.so")
        if (!coreFile.exists()) {
            showError("ملف النواة غير موجود في:\n${coreFile.absolutePath}")
            return
        }

        showLoading("جاري تجهيز ملفات النظام واللعبة...")
        Thread {
            try {
                val systemDir = File(filesDir, "system").apply { mkdirs() }
                ensurePpssppAssets(systemDir)

                val gamePath = if (rawPath.startsWith("content://")) {
                    copySafToCache(Uri.parse(rawPath)).absolutePath
                } else {
                    rawPath
                }

                runOnUiThread {
                    startEmulator(gamePath, coreFile.absolutePath, systemDir, rawPath)
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    showError("فشل تجهيز اللعبة:\n${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        isActivityActive = true
        lastFpsTime = 0L
        frameCount = 0
        Choreographer.getInstance().postFrameCallback(fpsCallback)
    }

    override fun onPause() {
        super.onPause()
        isActivityActive = false
        Choreographer.getInstance().removeFrameCallback(fpsCallback)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && isGamepadEvent(event)) {
            retroView?.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && isGamepadEvent(event)) {
            retroView?.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        if (event != null &&
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE
        ) {
            val lx = event.getAxisValue(MotionEvent.AXIS_X)
            val ly = event.getAxisValue(MotionEvent.AXIS_Y)
            retroView?.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, lx, ly)

            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            retroView?.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, hatX, hatY)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun isGamepadEvent(event: KeyEvent): Boolean {
        val src = event.source
        return (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    private fun ensurePpssppAssets(systemDir: File) {
        val targetDir = File(systemDir, "PPSSPP")
        val marker = File(targetDir, ".assets_ready")
        if (marker.exists()) return
        copyAssetFolder("PPSSPP", targetDir)
        marker.writeText("ok")
    }

    private fun copyAssetFolder(assetPath: String, outDir: File) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            outDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                outDir.outputStream().use { output -> input.copyTo(output) }
            }
        } else {
            outDir.mkdirs()
            for (item in list) {
                copyAssetFolder("$assetPath/$item", File(outDir, item))
            }
        }
    }

    private fun copySafToCache(uri: Uri): File {
        val doc = DocumentFile.fromSingleUri(this, uri)
        val name = doc?.name ?: "game.iso"
        val dotIndex = name.lastIndexOf('.')
        val ext = if (dotIndex != -1) name.substring(dotIndex).lowercase() else ".iso"
        val cacheGame = File(cacheDir, "active_game_${uri.toString().hashCode()}$ext")

        if (cacheGame.exists() && doc != null && cacheGame.length() == doc.length()) {
            return cacheGame
        }

        cacheDir.listFiles()?.forEach {
            if (it.name.startsWith("active_game_")) it.delete()
        }

        contentResolver.openInputStream(uri)?.use { input ->
            cacheGame.outputStream().use { output ->
                input.copyTo(output, bufferSize = 1024 * 1024)
            }
        } ?: throw IllegalStateException("تعذر فتح ملف اللعبة من SAF")

        return cacheGame
    }

    private fun startEmulator(gamePath: String, corePath: String, systemDir: File, romKeySource: String) {
        try {
            romKey = romKeySource.hashCode().toString()
            val savesDir = File(filesDir, "saves").apply { mkdirs() }
            statesDir = File(filesDir, "states").apply { mkdirs() }

            val resolution = intent.getStringExtra("RESOLUTION") ?: "960x544"
            val frameskip = intent.getStringExtra("FRAMESKIP") ?: "0"
            val autoFrameskip = intent.getStringExtra("AUTO_FRAMESKIP") ?: "disabled"
            val cheats = intent.getStringExtra("CHEATS") ?: "disabled"

            val data = GLRetroViewData(this).apply {
                coreFilePath = corePath
                gameFilePath = gamePath
                systemDirectory = systemDir.absolutePath
                savesDirectory = savesDir.absolutePath
                variables = arrayOf(
                    Variable("ppsspp_internal_resolution", resolution),
                    Variable("ppsspp_frameskip", frameskip),
                    Variable("ppsspp_auto_frameskip", autoFrameskip),
                    Variable("ppsspp_cheats", cheats)
                )
            }

            val view = GLRetroView(this, data)
            retroView = view
            lifecycle.addObserver(view)

            val rootLayout = FrameLayout(this)
            rootLayout.addView(view)
            addTouchControls(rootLayout)

            setContentView(rootLayout)
        } catch (e: Throwable) {
            showError("خطأ أثناء تشغيل المحاكي:\n${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun currentStateFile(): File = File(statesDir, "${romKey}_slot$currentSlot.state")

    private fun saveQuickState() {
        try {
            val bytes = retroView?.serializeState() ?: return
            currentStateFile().writeBytes(bytes)
            Toast.makeText(this, "تم الحفظ في الخانة $currentSlot", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "فشل الحفظ: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadQuickState() {
        val file = currentStateFile()
        if (!file.exists()) {
            Toast.makeText(this, "لا يوجد حفظ في الخانة $currentSlot", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val ok = retroView?.unserializeState(file.readBytes()) ?: false
            val msg = if (ok) "تمت الاستعادة من الخانة $currentSlot" else "تعذرت الاستعادة"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "خطأ في الاستعادة: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showLoading(msg: String) {
        val tv = TextView(this).apply {
            text = msg
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
        }
        setContentView(tv)
    }

    private fun showError(msg: String) {
        val tv = TextView(this).apply {
            text = msg
            setTextColor(Color.RED)
            setBackgroundColor(Color.BLACK)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
        }
        setContentView(tv)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createPadButton(label: String, keyCode: Int): Button {
        val alphaVal = (touchOpacity * 255).toInt().coerceIn(35, 255)
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            alpha = touchOpacity
            setBackgroundColor(Color.argb(alphaVal, 40, 40, 40))
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> retroView?.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        retroView?.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
                }
                true
            }
        }
    }

    private fun sc(size: Int): Int = (size * touchScale).toInt()

    private fun addTouchControls(root: FrameLayout) {
        fpsTextView = TextView(this).apply {
            text = "FPS: --"
            setTextColor(Color.GREEN)
            setBackgroundColor(Color.argb(130, 0, 0, 0))
            textSize = 13f
            setPadding(14, 6, 14, 6)
        }
        root.addView(fpsTextView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(40, sc(110) + 40, 0, 0) })

        val lBtn = createPadButton("L", KeyEvent.KEYCODE_BUTTON_L1)
        root.addView(lBtn, FrameLayout.LayoutParams(sc(220), sc(110), Gravity.TOP or Gravity.START).apply {
            setMargins(40, 30, 0, 0)
        })

        val rBtn = createPadButton("R", KeyEvent.KEYCODE_BUTTON_R1)
        root.addView(rBtn, FrameLayout.LayoutParams(sc(220), sc(110), Gravity.TOP or Gravity.END).apply {
            setMargins(0, 30, 40, 0)
        })

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            alpha = (touchOpacity + 0.2f).coerceAtMost(1.0f)
        }

        val slotBtn = Button(this).apply {
            text = "خانة $currentSlot"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 90, 60, 140))
            setOnClickListener {
                currentSlot = if (currentSlot >= 5) 1 else currentSlot + 1
                text = "خانة $currentSlot"
            }
        }
        val saveBtn = Button(this).apply {
            text = "حفظ"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 20, 120, 60))
            setOnClickListener { saveQuickState() }
        }
        val loadBtn = Button(this).apply {
            text = "استعادة"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 30, 90, 160))
            setOnClickListener { loadQuickState() }
        }
        val ffBtn = Button(this).apply {
            text = "1x"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 150, 90, 20))
            setOnClickListener {
                isFastForward = !isFastForward
                retroView?.frameSpeed = if (isFastForward) 2 else 1
                text = if (isFastForward) "2x >>" else "1x"
            }
        }

        topBar.addView(slotBtn)
        topBar.addView(saveBtn)
        topBar.addView(loadBtn)
        topBar.addView(ffBtn)

        root.addView(topBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { setMargins(0, 20, 0, 0) })

        val dpad = GridLayout(this).apply { rowCount = 3; columnCount = 3 }
        dpad.addView(createPadButton("▲", KeyEvent.KEYCODE_DPAD_UP), GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(1)))
        dpad.addView(createPadButton("◀", KeyEvent.KEYCODE_DPAD_LEFT), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(0)))
        dpad.addView(createPadButton("▶", KeyEvent.KEYCODE_DPAD_RIGHT), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(2)))
        dpad.addView(createPadButton("▼", KeyEvent.KEYCODE_DPAD_DOWN), GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(1)))
        root.addView(dpad, FrameLayout.LayoutParams(sc(340), sc(340), Gravity.CENTER_VERTICAL or Gravity.START).apply {
            setMargins(30, 0, 0, 0)
        })

        val analogStick = AnalogStickView(this) { x, y ->
            retroView?.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y)
        }.apply { alpha = touchOpacity }
        root.addView(analogStick, FrameLayout.LayoutParams(sc(260), sc(260), Gravity.BOTTOM or Gravity.START).apply {
            setMargins(80, 0, 0, 30)
        })

        val actions = GridLayout(this).apply { rowCount = 3; columnCount = 3 }
        actions.addView(createPadButton("△", KeyEvent.KEYCODE_BUTTON_Y), GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(1)))
        actions.addView(createPadButton("□", KeyEvent.KEYCODE_BUTTON_X), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(0)))
        actions.addView(createPadButton("○", KeyEvent.KEYCODE_BUTTON_B), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(2)))
        actions.addView(createPadButton("✕", KeyEvent.KEYCODE_BUTTON_A), GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(1)))
        root.addView(actions, FrameLayout.LayoutParams(sc(380), sc(380), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, 40, 40)
        })

        val bottomBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomBar.addView(createPadButton("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT))
        bottomBar.addView(createPadButton("START", KeyEvent.KEYCODE_BUTTON_START))
        root.addView(bottomBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { setMargins(0, 0, 0, 25) })
    }
}
