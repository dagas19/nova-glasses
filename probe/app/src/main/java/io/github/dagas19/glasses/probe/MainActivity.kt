package io.github.dagas19.glasses.probe

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.system.exitProcess

class MainActivity : Activity(), Host {
    override lateinit var report: Report
    override val context: Context get() = this
    override var onScreen = false
        private set
    override val address: String? get() = server.address

    private lateinit var view: SceneView
    private lateinit var server: ReportServer
    private lateinit var pages: List<Page>
    private val handler = Handler(Looper.getMainLooper())
    private val joiner = MoveJoiner()
    private var number = 0
    private var failure: String? = null
    private var lastInput = 0L
    private var keysCountFrom = 0L
    private var touchStart = 0f

    private val page get() = pages[number]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = openReport(this)
        saveCrashes()
        report.add(
            "app_created", "pid" to Process.myPid(), "restored" to (savedInstanceState != null),
            "version" to packageManager.getPackageInfo(packageName, 0).versionName,
        )
        openedCount++
        server = ReportServer(applicationContext, report) { runOnUiThread { redraw() } }
        view = SceneView(this, ::fill)
        setContentView(view)
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        view.requestFocus()

        pages = listOf(
            AboutPage(this), MicPage(this), SpeakerPage(this), TouchPage(this), EdgesPage(this),
            SizesPage(this), MirrorPage(this), WifiPage(this), WearPage(this), ResultPage(this),
        )
        number = load(KEY_PAGE)?.toIntOrNull()?.takeIf { it in pages.indices } ?: 0
        val crash = load(KEY_CRASH)
        save(KEY_CRASH, null)
        if (crash == null) openPage() else fail(crash)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openedCount++
        report.add("app_opened_again")
    }

    override fun onStart() {
        super.onStart()
        try {
            server.start()
        } catch (e: Exception) {
            report.add("server_failed", "why" to e)
        }
    }

    override fun onResume() {
        super.onResume()
        onScreen = true
        shownAt = SystemClock.elapsedRealtime()
        lastInput = shownAt
        keysCountFrom = SystemClock.uptimeMillis()
        report.add("screen_ours", "yes" to true)
        if (failure == null) guard { page.onShown() }
        handler.post(ticker)
    }

    override fun onPause() {
        onScreen = false
        handler.removeCallbacks(ticker)
        report.add("screen_ours", "yes" to false)
        super.onPause()
    }

    override fun onStop() {
        try {
            server.stop()
        } catch (e: Exception) {
            report.add("server_stop_failed", "why" to e)
        }
        super.onStop()
    }

    override fun onDestroy() {
        closePage()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // Keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val name = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
        logInput(
            "key", "${event.keyCode} $name ${if (down) "down" else "up"}",
            "code" to event.keyCode, "name" to name, "down" to down, "repeat" to event.repeatCount,
        )
        val time = if (event.eventTime == 0L) SystemClock.uptimeMillis() else event.eventTime
        val move = joiner.key(event.keyCode, down, time)
        if (move != null && startedHere(event.downTime, keysCountFrom)) onMove(move)
        val ours = MoveJoiner.moveOf(event.keyCode) != null || event.keyCode == KeyEvent.KEYCODE_NOTIFICATION
        return ours || super.dispatchKeyEvent(event)
    }

    /** The touchpad is said to send keys only. If it sends touches after all, nobody gets stuck. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) touchStart = event.x
        if (event.action == MotionEvent.ACTION_UP) {
            val way = event.x - touchStart
            logInput("touch", "touch, way ${way.toInt()}", "way" to way.toInt())
            val move = if (abs(way) < 40) Move.TAP else if (way > 0) Move.FORWARD else Move.BACK
            joiner.join(move, event.eventTime)?.let(::onMove)
        }
        return true
    }

    private fun logInput(event: String, text: String, vararg values: Pair<String, Any?>) {
        val now = SystemClock.elapsedRealtime()
        report.add(event, "page" to page.name, *values, "ms_since_last" to now - lastInput)
        lastInput = now
        if (failure == null) guard { page.onRawKey(text) }
    }

    private fun onMove(move: Move) {
        report.add("move", "page" to page.name, "move" to move.name)
        when {
            failure != null -> if (move == Move.TAP || move == Move.DOUBLE_TAP) finish("stopped: $failure")
            move == Move.DOUBLE_TAP && page.doubleTapSkips -> finish("skipped")
            else -> guard { page.onMove(move) }
        }
    }

    // Pages

    private fun openPage() {
        failure = null
        save(KEY_PAGE, number.toString())
        report.add("page", "name" to page.name, "number" to number + 1)
        view.realPixels = page.realPixels
        page.open = true
        guard { page.enter() }
        redraw()
    }

    private fun closePage() {
        val old = page
        if (!old.open) return
        old.open = false
        try {
            old.leave()
        } catch (e: Exception) {
            report.add("leave_failed", "page" to old.name, "why" to e)
        }
    }

    override fun finish(summary: String) {
        report.add("page_done", "page" to page.name, "summary" to summary)
        closePage()
        if (number == pages.lastIndex) {
            finish()
            return
        }
        save(KEY_SUMMARY + number, summary)
        number++
        openPage()
    }

    override fun startAgain() {
        closePage()
        report.add("start_again")
        number = 0
        openPage()
    }

    private fun fail(why: String) {
        failure = why
        report.add("page_failed", "page" to page.name, "why" to why)
        closePage()
        view.realPixels = false
        redraw()
    }

    /** Errors too, not only exceptions: a missing system method must not end the whole test. */
    private fun guard(work: () -> Unit) {
        try {
            work()
        } catch (e: Throwable) {
            fail(e.toString())
        }
    }

    private fun fill(scene: Scene) {
        val why = failure
        if (why != null) {
            drawFailure(scene, why)
            if (page.hasFooter) scene.footer("${number + 1} of 9")
            return
        }
        try {
            page.draw(scene)
            if (page.hasFooter) scene.footer(footer(number, page))
        } catch (e: Exception) {
            handler.post { fail(e.toString()) }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (failure == null) guard { page.tick() }
            val inUse = SystemClock.elapsedRealtime() - lastInput < SCREEN_ON_MS
            view.keepScreenOn = page.keepsScreenOn && inUse
            if (onScreen) handler.postDelayed(this, 200)
        }
    }

    // What pages may ask for

    override fun redraw() = view.invalidate()

    override fun fontCanShow(text: String) = view.fontCanShow(text)

    override fun background(owner: Page, work: () -> Unit) {
        thread(isDaemon = true) {
            try {
                work()
            } catch (e: Throwable) {
                handler.post { if (owner.open) fail(e.toString()) }
            }
        }
    }

    override fun ui(owner: Page, work: () -> Unit) {
        handler.post { if (owner.open) guard(work) }
    }

    override fun askForMicrophone() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            page.onMicrophoneAnswer(true)
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        // No answer means the question was cut off, for example by a fold: the next tap asks again.
        if (results.isEmpty() || !page.open) return
        guard { page.onMicrophoneAnswer(results[0] == PackageManager.PERMISSION_GRANTED) }
    }

    override fun load(key: String): String? = store(this).getString(key, null)

    @SuppressLint("ApplySharedPref") // The system may kill the app a moment later.
    override fun save(key: String, value: String?) {
        store(this).edit().putString(key, value).commit()
    }

    private fun saveCrashes() {
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            report.add("crash", "why" to e, "where" to e.stackTrace.take(5))
            save(KEY_CRASH, e.toString())
            exitProcess(1)
        }
    }

    companion object {
        const val KEY_SUMMARY = "summary_"
        private const val KEY_PAGE = "page"
        private const val KEY_CRASH = "crash"
        private const val SCREEN_ON_MS = 10 * 60_000L

        /** How often the screen was opened in this process: more than once means it was not kept. */
        var openedCount = 0
            private set

        /** Time since boot when our screen last came to the front, for the boot check. */
        @Volatile
        var shownAt = 0L
            private set

        fun store(context: Context) = context.getSharedPreferences("state", MODE_PRIVATE)!!

        private var shared: Report? = null

        /** One writer for the whole process, so lines never mix. */
        @Synchronized
        fun openReport(context: Context): Report = shared ?: Report(
            context.filesDir.resolve("report.jsonl"),
            System::currentTimeMillis,
            SystemClock::elapsedRealtime,
        ).also { shared = it }
    }
}

fun drawFailure(scene: Scene, why: String) {
    scene.title("This page stopped")
    scene.block(230, why.take(200))
    scene.now("Tap to go on.")
}
