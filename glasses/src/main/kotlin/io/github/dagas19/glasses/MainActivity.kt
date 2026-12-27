package io.github.dagas19.glasses

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.MoveJoiner
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.lens.startedHere
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Shows the picture of the lens and hands on the moves. */
class MainActivity : Activity(), LensWindow {
    private val glasses get() = (application as GlassesApp).glasses
    private val joiner = MoveJoiner()
    private lateinit var view: SceneView
    private var keysCountFrom = 0L
    private var touchStart = 0f

    /** The system sends this once a minute and only while the display is on. */
    private val minute = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tellTime()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = SceneView(this, glasses.letters.paint)
        setContentView(view)
        @Suppress("DEPRECATION")
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        view.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        // Asked for from a visible screen each time: only then the system lets the service hear.
        startForegroundService(Intent(this, GlassesService::class.java))
        registerReceiver(minute, IntentFilter(Intent.ACTION_TIME_TICK))
        glasses.shown(this)
        tellTime()
    }

    override fun onResume() {
        super.onResume()
        keysCountFrom = SystemClock.uptimeMillis()
    }

    override fun onStop() {
        unregisterReceiver(minute)
        glasses.hidden(this)
        super.onStop()
    }

    override fun draw(scene: Scene) {
        view.scene = scene
    }

    override fun light(on: Boolean, brightness: Float) {
        view.visibility = if (on) View.VISIBLE else View.INVISIBLE
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) window.addFlags(keepOn) else window.clearFlags(keepOn)
        window.attributes = window.attributes.apply { screenBrightness = if (on) brightness else 0f }
    }

    override fun askForMicrophone() = requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)

    /** No answer means the question was cut off, for example by a fold. */
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) =
        glasses.microphoneAnswer(results.firstOrNull() == PackageManager.PERMISSION_GRANTED)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val time = if (event.eventTime == 0L) SystemClock.uptimeMillis() else event.eventTime
        val move = joiner.key(event.keyCode, event.action == KeyEvent.ACTION_DOWN, time)
        if (move != null && startedHere(event.downTime, keysCountFrom)) glasses.moved(move)
        // The glasses send this one at every touch, before the real key.
        val ours = MoveJoiner.moveOf(event.keyCode) != null || event.keyCode == KeyEvent.KEYCODE_NOTIFICATION
        return ours || super.dispatchKeyEvent(event)
    }

    /** The glasses send keys only. This is for trying the app on a phone. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) touchStart = event.x
        if (event.action == MotionEvent.ACTION_UP) {
            val way = event.x - touchStart
            glasses.moved(if (abs(way) < SWIPE_FROM) Move.TAP else if (way > 0) Move.FORWARD else Move.BACK)
        }
        return true
    }

    private fun tellTime() = glasses.time(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")))

    private companion object {
        const val SWIPE_FROM = 40
    }
}
