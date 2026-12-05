package com.example.psp_app

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import java.io.File

class EmulatorActivity : AppCompatActivity() {
    private lateinit var retroView: GLRetroView
    private lateinit var stateFile: File
    private var romPfd: ParcelFileDescriptor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rawPath = intent.getStringExtra("ROM_PATH") ?: return finish()
        val resolvedGamePath = if (rawPath.startsWith("content://")) {
            romPfd = contentResolver.openFileDescriptor(Uri.parse(rawPath), "r")
            val fd = romPfd?.fd ?: return finish()
            "/proc/self/fd/$fd"
        } else {
            rawPath
        }

        val romKey = rawPath.hashCode().toString()
        val corePath = File(applicationInfo.nativeLibraryDir, "libppsspp_libretro.so").absolutePath
        val systemDir = File(filesDir, "system").apply { mkdirs() }
        val savesDir = File(filesDir, "saves").apply { mkdirs() }
        val statesDir = File(filesDir, "states").apply { mkdirs() }
        stateFile = File(statesDir, "$romKey.state")

        val resolution = intent.getStringExtra("RESOLUTION") ?: "960x544"
        val frameskip = intent.getStringExtra("FRAMESKIP") ?: "0"
        val autoFrameskip = intent.getStringExtra("AUTO_FRAMESKIP") ?: "disabled"

        val data = GLRetroViewData(this).apply {
            coreFilePath = corePath
            gameFilePath = resolvedGamePath
            systemDirectory = systemDir.absolutePath
            savesDirectory = savesDir.absolutePath
            variables = arrayOf(
                Variable("ppsspp_internal_resolution", resolution),
                Variable("ppsspp_frameskip", frameskip),
                Variable("ppsspp_auto_frameskip", autoFrameskip)
            )
        }

        retroView = GLRetroView(this, data)
        lifecycle.addObserver(retroView)

        val rootLayout = FrameLayout(this)
        rootLayout.addView(retroView)
        addTouchControls(rootLayout)

        setContentView(rootLayout)
    }

    override fun onDestroy() {
        super.onDestroy()
        romPfd?.close()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createPadButton(label: String, keyCode: Int): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(110, 40, 40, 40))
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> retroView.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        retroView.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
                }
                true
            }
        }
    }

    private fun saveQuickState() {
        try {
            val bytes = retroView.serializeState()
            stateFile.writeBytes(bytes)
            Toast.makeText(this, "تم حفظ اللعبة بنجاح", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "فشل الحفظ: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadQuickState() {
        if (!stateFile.exists()) {
            Toast.makeText(this, "لا يوجد حفظ سابق لهذه اللعبة", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val bytes = stateFile.readBytes()
            val ok = retroView.unserializeState(bytes)
            val msg = if (ok) "تمت استعادة اللعبة" else "تعذرت استعادة الحالة"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "خطأ في الاستعادة: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addTouchControls(root: FrameLayout) {
        val lBtn = createPadButton("L", KeyEvent.KEYCODE_BUTTON_L1)
        root.addView(lBtn, FrameLayout.LayoutParams(220, 110, Gravity.TOP or Gravity.START).apply {
            setMargins(40, 30, 0, 0)
        })

        val rBtn = createPadButton("R", KeyEvent.KEYCODE_BUTTON_R1)
        root.addView(rBtn, FrameLayout.LayoutParams(220, 110, Gravity.TOP or Gravity.END).apply {
            setMargins(0, 30, 40, 0)
        })

        val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val saveBtn = Button(this).apply {
            text = "حفظ"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(130, 20, 120, 60))
            setOnClickListener { saveQuickState() }
        }
        val loadBtn = Button(this).apply {
            text = "استعادة"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(130, 30, 90, 160))
            setOnClickListener { loadQuickState() }
        }
        topBar.addView(saveBtn)
        topBar.addView(loadBtn)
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
        root.addView(dpad, FrameLayout.LayoutParams(340, 340, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            setMargins(30, 0, 0, 0)
        })

        val analogStick = AnalogStickView(this) { x, y ->
            retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y)
        }
        root.addView(analogStick, FrameLayout.LayoutParams(260, 260, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(80, 0, 0, 30)
        })

        val actions = GridLayout(this).apply { rowCount = 3; columnCount = 3 }
        actions.addView(createPadButton("△", KeyEvent.KEYCODE_BUTTON_Y), GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(1)))
        actions.addView(createPadButton("□", KeyEvent.KEYCODE_BUTTON_X), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(0)))
        actions.addView(createPadButton("○", KeyEvent.KEYCODE_BUTTON_B), GridLayout.LayoutParams(GridLayout.spec(1), GridLayout.spec(2)))
        actions.addView(createPadButton("✕", KeyEvent.KEYCODE_BUTTON_A), GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(1)))
        root.addView(actions, FrameLayout.LayoutParams(380, 380, Gravity.BOTTOM or Gravity.END).apply {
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
