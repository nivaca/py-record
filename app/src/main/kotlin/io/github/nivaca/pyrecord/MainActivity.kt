// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La ventana de py-record: arriba el tiempo grabado y lo que ocupa (o el
 * espacio que queda), en el centro los medidores y, sin grabar, la tarjeta
 * de la última grabación; debajo el formato (un toque abre los preajustes),
 * la entrada y los avisos de lo que Android hace con el sonido, y abajo los
 * botones Pausa, Grabar/Parar (parar pide mantenerlo pulsado) y Grabaciones.
 *
 * Sin grabar, los medidores escuchan la entrada solo si el ajuste lo pide
 * (sin escribir nada), para colocar el teléfono antes de grabar. La
 * grabación es de Engine y de su servicio, no de la ventana: sigue con la
 * pantalla apagada o fuera de la app.
 */
package io.github.nivaca.pyrecord

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings as AndroidSettings
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {
    companion object {
        private const val MENU_RECORDINGS = 1
        private const val MENU_SETTINGS = 2
        private const val MENU_LICENCES = 3
        private const val MENU_ABOUT = 4
        private const val ASK_MIC = 1
        private const val ASK_NOTIFICATIONS = 2
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var timeText: TextView
    private lateinit var recText: TextView
    // the clock's own colour, for when nothing records
    private var timeColors: android.content.res.ColorStateList? = null
    private lateinit var sizeText: TextView
    private lateinit var meters: MeterView
    private lateinit var formatText: TextView
    private lateinit var inputText: TextView
    private lateinit var notesText: TextView
    private lateinit var recordButton: ImageButton
    private lateinit var pauseButton: Button
    private lateinit var statusText: TextView
    private lateinit var lastCard: View
    private lateinit var lastName: TextView
    private lateinit var lastDetails: TextView
    private lateinit var emptyText: TextView
    // true once the folder was read, so the empty line does not flash before
    private var latestLoaded = false
    // la grabación más nueva, para su tarjeta (null: no hay ninguna)
    private var latest: Item? = null

    var s = Settings()
        private set
    private var framing = false
    // the notes on the screen now, for their full text when touched
    private var shownNotes = listOf<Note>()
    private var lastFrame = 0L
    private var lastSlow = 0L
    private val handler = Handler(Looper.getMainLooper())

    val comma: Boolean get() = resources.configuration.locales[0].language == "es"

    // --- el ciclo de la ventana

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        // La primera vez: la mejor calidad que da el micrófono del teléfono
        val saved = prefs.getString("settings", null)
        s = if (saved == null) Inputs.firstSettings(this).also { save(it) } else Store.fromJson(saved)
        build()
    }

    private fun build() {
        setContentView(R.layout.main)
        setActionBar(findViewById(R.id.toolbar))
        // De borde a borde (obligatorio desde Android 15): nada queda bajo las barras del sistema
        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        timeText = findViewById(R.id.time)
        recText = findViewById(R.id.rec)
        timeColors = timeText.textColors
        sizeText = findViewById(R.id.size)
        meters = findViewById(R.id.meters)
        formatText = findViewById(R.id.format)
        inputText = findViewById(R.id.input)
        notesText = findViewById(R.id.notes)
        recordButton = findViewById(R.id.record)
        pauseButton = findViewById(R.id.pause)
        statusText = findViewById(R.id.status)
        lastCard = findViewById(R.id.last)
        lastName = findViewById(R.id.last_name)
        lastDetails = findViewById(R.id.last_details)
        emptyText = findViewById(R.id.empty)
        findViewById<Button>(R.id.last_play).setOnClickListener { latest?.let { Actions.play(this, it) } }
        findViewById<Button>(R.id.last_share).setOnClickListener { latest?.let { Actions.share(this, listOf(it)) } }
        findViewById<Button>(R.id.last_rename).setOnClickListener { latest?.let { renameLatest(it) } }

        meters.comma = comma
        // Grabar: un toque; parar: otro toque o, si el ajuste lo pide, mantenerlo pulsado
        recordButton.setOnClickListener {
            if (Engine.recording && s.holdToStop) {
                recordButton.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                holdHint()
            } else {
                toggle()
            }
        }
        recordButton.setOnLongClickListener {
            if (!Engine.recording || !s.holdToStop) return@setOnLongClickListener false
            recordButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            toggle()
            true
        }
        pauseButton.setOnClickListener { Engine.pause(this, !Engine.paused) }
        findViewById<Button>(R.id.recordings).setOnClickListener { openRecordings() }
        formatText.setOnClickListener { choosePreset() }
        inputText.setOnClickListener { openSettings() }
        notesText.setOnClickListener { showNotes() }
        showState()
        showSlow()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        // Otra disposición (vertical u horizontal) sin parar la grabación
        build()
        invalidateOptionsMenu()
    }

    override fun onStart() {
        super.onStart()
        Engine.listener = { runOnUiThread { stateChanged() } }
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devices, handler)
        rescue()
        loadLatest()
        if (hasMic()) listen() else askMic()
        showState()
        framing = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onStop() {
        framing = false
        Choreographer.getInstance().removeFrameCallback(frame)
        Engine.listener = null
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
        // Sin grabar, los medidores dejan el micrófono al salir de la ventana
        if (!isChangingConfigurations) Engine.stopMonitor()
        super.onStop()
    }

    /** A recording started or ended (here, in the notification, or by an error): the window shows it, and
     * once it ended, the meters listen again. */
    private fun stateChanged() {
        showState()
        if (!Engine.recording && framing && hasMic()) listen()
        // (una toma acaba de terminar: la tarjeta pasa a ella)
        if (!Engine.recording) loadLatest()
        showSlow()
    }

    /** Reads the newest recording in the background, for its card. */
    private fun loadLatest() {
        Thread {
            val item = try { Library.latest(applicationContext, comma) } catch (_: Exception) { null }
            runOnUiThread {
                latest = item
                latestLoaded = true
                // «Guardada: …» de un archivo que ya no es el último (borrado o renombrado): fuera
                val saved = Engine.savedName
                if (saved != null && !Engine.recording && item?.name != saved) {
                    if (statusText.text.toString() == getString(R.string.saved, saved)) statusText.text = ""
                    Engine.savedName = null
                }
                showState()
            }
        }.start()
    }

    /** A new name for the last recording; one this app no longer owns is renamed from the list. */
    private fun renameLatest(item: Item) {
        Actions.askName(this, item) { name ->
            try {
                Library.rename(this, item, name)
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.rename_in_list, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
            }
            loadLatest()
        }
    }

    /** Recordings that a crash left half-written: mended and shown, in the background. */
    private fun rescue() {
        if (Engine.recording) return
        Thread {
            val names = Library.recover(applicationContext, Engine.writing)
            if (names.isNotEmpty()) runOnUiThread {
                statusText.text = getString(R.string.recovered, names.joinToString(", "))
            }
        }.start()
    }

    // An input plugged in or out: the meters start again with what is there now
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = devicesChanged()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = devicesChanged()
    }

    private fun devicesChanged() {
        if (!Engine.recording) {
            Engine.stopMonitor()
            if (framing && hasMic()) listen()
        }
        showSlow()
    }

    // --- el micrófono

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askMic() {
        // Negado para siempre: solo queda abrir los ajustes de la app
        if (prefs.getBoolean("asked_mic", false) && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            statusText.text = getString(R.string.mic_denied)
            return
        }
        prefs.edit().putBoolean("asked_mic", true).apply()
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val granted = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (code) {
            ASK_MIC -> if (granted) {
                statusText.text = ""
                listen()
            } else {
                statusText.text = getString(R.string.mic_needed)
            }
            // La notificación se puso antes del permiso, y Android no la muestra: se pone de nuevo
            ASK_NOTIFICATIONS -> if (granted) RecordService.refresh(this)
        }
    }

    /** The meters listen to the input, if nothing records (and the settings want it). */
    private fun listen() {
        if (Engine.recorder != null) return
        // solo mientras se graba: el micrófono no se abre antes
        if (s.metersOnlyRecording) return
        try {
            Engine.monitor(this, Inputs.fit(this, s))
        } catch (e: Exception) {
            statusText.text = getString(R.string.cannot_open, e.message ?: e.javaClass.simpleName)
        }
    }

    // --- grabar

    private fun toggle() {
        if (Engine.recording) {
            Engine.stop(this)
            return
        }
        if (!hasMic()) {
            if (prefs.getBoolean("asked_mic", false) && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                // (denegado para siempre: los ajustes de la app)
                startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            } else {
                askMic()
            }
            return
        }
        val fitted = Inputs.fit(this, s)
        if (fitted != s) change(fitted)
        try {
            Engine.record(this, s)
        } catch (e: Exception) {
            statusText.text = getString(R.string.cannot_record, e.message ?: e.javaClass.simpleName)
            listen()
            return
        }
        meters.reset()
        statusText.text = getString(R.string.recording_into, Engine.output?.name ?: "")
        askNotifications()
    }

    // El aviso «mantenga pulsado» va en la línea de abajo (un toast taparía el botón), y luego se va
    private val hintGone = Runnable {
        if (Engine.recording) statusText.text = getString(R.string.recording_into, Engine.output?.name ?: "")
    }

    private fun holdHint() {
        statusText.text = getString(R.string.hold_to_stop)
        handler.removeCallbacks(hintGone)
        handler.postDelayed(hintGone, 2500)
    }

    /** On Android 13 and later, the notification (with its Stop) needs a permission: asked for once, the first
     * time it records; without it, the recording goes on all the same. */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_NOTIFICATIONS)
    }

    // --- la configuración

    private fun save(v: Settings) = prefs.edit().putString("settings", Store.toJson(v).toString()).apply()

    /** Applies NEW: saves it, and the meters listen again with it. */
    fun change(new: Settings) {
        val v = new.validated()
        if (v == s) return
        s = v
        save(v)
        if (!Engine.recording) {
            Engine.stopMonitor()
            if (hasMic() && framing) listen()
        }
        showState()
        showSlow()
    }

    private fun openSettings() {
        if (Engine.recording) {
            Toast.makeText(this, R.string.stop_first, Toast.LENGTH_SHORT).show()
            return
        }
        Dialogs.settings(this, s) { change(it) }
    }

    /** The presets in a menu under the format line, with the full settings at the end. */
    private fun choosePreset() {
        if (Engine.recording) {
            Toast.makeText(this, R.string.stop_first, Toast.LENGTH_SHORT).show()
            return
        }
        val popup = PopupMenu(this, formatText, Gravity.CENTER_HORIZONTAL)
        Presets.ALL.forEachIndexed { i, p ->
            popup.menu.add(1, i, i, Text.preset(this, p.key)).isChecked = p.key == s.preset
        }
        popup.menu.setGroupCheckable(1, true, true)
        popup.menu.add(2, Presets.ALL.size, Presets.ALL.size, R.string.more_settings)
        popup.setOnMenuItemClickListener { item ->
            val p = Presets.ALL.getOrNull(item.itemId)
            // un preajuste, ajustado a la entrada; o los ajustes completos
            if (p != null) change(Inputs.fit(this, p.on(s))) else openSettings()
            true
        }
        popup.show()
    }

    /** The notes in full, each with its mark. */
    private fun showNotes() {
        if (shownNotes.isEmpty()) return
        val text = shownNotes.joinToString("\n\n") { (if (it.warning) "⚠ " else "ⓘ ") + it.full }
        android.app.AlertDialog.Builder(this).setTitle(R.string.notes_title).setMessage(text)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun openRecordings() = startActivity(Intent(this, RecordingsActivity::class.java))

    // --- el menú

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_RECORDINGS, 0, R.string.recordings)
        menu.add(0, MENU_SETTINGS, 1, R.string.menu_settings)
        menu.add(0, MENU_LICENCES, 2, R.string.menu_licences)
        menu.add(0, MENU_ABOUT, 3, R.string.menu_about)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            MENU_RECORDINGS -> openRecordings()
            MENU_SETTINGS -> openSettings()
            MENU_LICENCES -> Dialogs.licences(this)
            MENU_ABOUT -> Dialogs.about(this)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // The key whose press was seen, waiting for its release
    private var keyDown = 0

    // Con un teclado: el espacio graba o para, y la P pausa
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if ((code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_P) && !event.isCtrlPressed && !event.isAltPressed) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                keyDown = code
                key(code)
            } else if (event.action == KeyEvent.ACTION_UP) {
                // Después de tocar la pantalla, Android se queda con la primera pulsación (para salir del modo
                // táctil) y solo llega la suelta: entonces la tecla actúa al soltarla
                if (keyDown != code) key(code)
                keyDown = 0
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun key(code: Int) {
        if (code == KeyEvent.KEYCODE_SPACE) toggle() else if (Engine.recording) Engine.pause(this, !Engine.paused)
    }

    // --- la pantalla

    /** The buttons, the screen kept on, and the message of a recording that ended. */
    private fun showState() {
        val recording = Engine.recording
        // grabando: disco azul con cuadrado blanco; si no, disco rojo con punto blanco
        recordButton.setImageResource(if (recording) R.drawable.ic_stop_button else R.drawable.ic_record)
        recordButton.setBackgroundResource(if (recording) R.drawable.bg_stop else R.drawable.bg_record)
        recordButton.contentDescription = getString(when {
            !recording -> R.string.record
            s.holdToStop -> R.string.hold_to_stop
            else -> R.string.stop
        })
        recordButton.tooltipText = recordButton.contentDescription
        pauseButton.isEnabled = recording
        // Pausa solo existe mientras se graba (invisible, sin mover los otros botones)
        pauseButton.visibility = if (recording) View.VISIBLE else View.INVISIBLE
        pauseButton.text = getString(if (Engine.paused) R.string.resume else R.string.pause)
        timeText.alpha = if (recording) 1f else 0.4f
        // Grabando: «● REC» y el reloj en rojo; en pausa, en ámbar; si no, el reloj con su color
        val mark = when {
            !recording -> 0
            Engine.paused -> amber()
            else -> red()
        }
        recText.visibility = if (recording) View.VISIBLE else View.INVISIBLE
        if (recording) {
            recText.text = getString(if (Engine.paused) R.string.paused_mark else R.string.rec_mark)
            recText.setTextColor(mark)
            timeText.setTextColor(mark)
        } else {
            timeColors?.let { timeText.setTextColor(it) }
        }
        if (s.keepScreenOn && recording) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Engine.message?.let {
            statusText.text = it
            Engine.message = null
        }
        meters.setChannels((Engine.recorder?.settings ?: s).channels)
        // Los medidores, si se muestran; sin grabar, la última grabación (centrada si no hay medidores)
        meters.visibility = if (recording || !s.metersOnlyRecording) View.VISIBLE else View.GONE
        val last = latest
        lastCard.visibility = if (!recording && last != null) View.VISIBLE else View.GONE
        // Ninguna grabación aún: una línea que dice adónde irán
        emptyText.visibility = if (!recording && latestLoaded && last == null) View.VISIBLE else View.GONE
        if (last != null) {
            lastName.text = last.name
            lastDetails.text = Actions.details(this, last)
        }
        if (!recording) timeText.text = clock(0)
        // (con «▾»: un toque abre los preajustes; mientras graba no se cambian)
        formatText.text = Text.line(this, Engine.recorder?.settings ?: Inputs.fit(this, s)) + if (recording) "" else "  ▾"
    }

    private val night: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // (más claros sobre fondo oscuro, más oscuros sobre claro, para que se lean)
    private fun red() = if (night) Palette.RED else Palette.RECORD
    private fun amber() = if (night) Palette.AMBER else android.graphics.Color.rgb(178, 106, 0)

    /** "0:00:00" for SECONDS. */
    private fun clock(seconds: Long) =
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

    /** What changes slowly: the size and the space left, the input and the notes. */
    private fun showSlow() {
        val r = Engine.recorder
        val used = r?.settings ?: Inputs.fit(this, s)
        val free = try { StatFs(Environment.getExternalStorageDirectory().path).availableBytes } catch (_: Exception) { -1L }
        val left = if (free >= 0) {
            val seconds = free / used.pcm.bytesPerSecond
            // (FLAC ocupa menos: el tiempo es «por lo menos»)
            getString(if (used.format == "flac") R.string.left_at_least else R.string.left_about, Names.duration(seconds))
        } else ""
        sizeText.text = if (Engine.recording && r != null) {
            Names.size(r.frames * r.pcm.frameBytes, comma).let { if (used.format == "flac") "≤ $it" else it } + " · " + left
        } else left
        inputText.text = Text.input(this, used, r?.report)
        val notes = Text.notes(this, used, r).toMutableList()
        if (s.device.isNotEmpty() && Inputs.find(this, s.device) == null) {
            notes.add(0, Text.note(this, R.string.note_missing_input_short, R.string.note_missing_input, true))
        }
        shownNotes = notes
        // Una línea corta por aviso: ⓘ si solo informa, ⚠ en ámbar si es un problema
        val b = SpannableStringBuilder()
        for (n in notes) {
            if (b.isNotEmpty()) b.append('\n')
            val start = b.length
            b.append(if (n.warning) "⚠ " + n.short else "ⓘ " + n.short)
            if (n.warning) b.setSpan(ForegroundColorSpan(amber()), start, b.length, 0)
        }
        notesText.text = b
        notesText.visibility = if (b.isEmpty()) View.GONE else View.VISIBLE
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!framing) return
            tick(frameTimeNanos)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun tick(now: Long) {
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceIn(0f, 0.5f)
        lastFrame = now
        val r = Engine.recorder
        if (r == null) {
            meters.show(null, null, dt)
        } else {
            val (levels, clips) = r.takeLevels()
            meters.show(levels, clips, dt)
            // El monitor que falla se cierra; la grabación la cierra el servicio
            if (!Engine.recording && r.error != null) {
                statusText.text = r.error
                Engine.stopMonitor()
            }
        }
        if (Engine.recording && r != null) timeText.text = clock(r.frames / r.pcm.rate)
        // «● REC» late despacio (un ciclo cada 1,6 s); en pausa se queda quieto
        recText.alpha = if (Engine.recording && !Engine.paused)
            0.55f + 0.45f * kotlin.math.cos(now / 1e9 * Math.PI * 2 / 1.6).toFloat() else 1f
        // (lo lento, dos veces por segundo)
        if (now - lastSlow > 500_000_000L) {
            lastSlow = now
            showSlow()
        }
    }
}
