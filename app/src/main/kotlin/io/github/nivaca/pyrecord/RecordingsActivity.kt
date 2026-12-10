// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La lista de grabaciones de Música/py-record, la más nueva arriba, cada una
 * con su fecha, su duración, su tamaño y su formato. Un toque la reproduce.
 * Un toque largo empieza a seleccionar: los toques siguientes marcan o
 * desmarcan, y la barra ofrece compartir, borrar, seleccionar todo y, con
 * una sola marcada, cambiar el nombre.
 *
 * Las grabaciones de antes de reinstalar la app solo se ven con el permiso
 * de leer audio (se pide una vez); cambiarles el nombre o borrarlas pide que
 * se confirme en un diálogo de Android.
 */
package io.github.nivaca.pyrecord

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class RecordingsActivity : Activity() {
    companion object {
        private const val ASK_READ = 1
        private const val CONFIRM_DELETE = 10
        private const val CONFIRM_RENAME = 11
        // the buttons of the selection bar
        private const val MENU_RENAME = 1
        private const val MENU_SHARE = 2
        private const val MENU_DELETE = 3
        private const val MENU_ALL = 4
    }

    private lateinit var listView: ListView
    private lateinit var emptyText: TextView
    private var items = listOf<Item>()
    // Lo que espera la confirmación de Android: las grabaciones y, si es un cambio de nombre, el nombre nuevo
    private var pending: Pair<List<Item>, String?>? = null

    // El reproductor de abajo: lo que suena, y sus controles
    private var player: MediaPlayer? = null
    private var playing: Item? = null
    private lateinit var playerBox: View
    private lateinit var playerName: TextView
    private lateinit var playButton: Button
    private lateinit var playerBar: SeekBar
    private lateinit var playerTime: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val comma: Boolean get() = resources.configuration.locales[0].language == "es"

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.recordings)
        setActionBar(findViewById(R.id.toolbar))
        actionBar?.setDisplayHomeAsUpEnabled(true)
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
        listView = findViewById(R.id.list)
        emptyText = findViewById(R.id.empty)
        listView.emptyView = emptyText
        // Un toque reproduce; un toque largo empieza la selección (y entonces un toque marca)
        listView.setOnItemClickListener { _, _, position, _ -> play(items[position]) }
        playerBox = findViewById(R.id.player)
        playerName = findViewById(R.id.player_name)
        playButton = findViewById(R.id.player_play)
        playerBar = findViewById(R.id.player_bar)
        playerTime = findViewById(R.id.player_time)
        playButton.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.isPlaying) p.pause() else p.start()
            showPlayer()
        }
        findViewById<Button>(R.id.player_close).setOnClickListener { closePlayer() }
        playerBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) player?.seekTo(value)
            }
            override fun onStartTrackingTouch(b: SeekBar) {}
            override fun onStopTrackingTouch(b: SeekBar) {}
        })
        listView.choiceMode = ListView.CHOICE_MODE_MULTIPLE_MODAL
        listView.setMultiChoiceModeListener(selection)
        askRead()
    }

    override fun onStart() {
        super.onStart()
        load()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** The permission to see the recordings of an earlier installation: asked for once. */
    private fun askRead() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.getBoolean("asked_read", false)) return
        prefs.edit().putBoolean("asked_read", true).apply()
        requestPermissions(arrayOf(permission), ASK_READ)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == ASK_READ) load()
    }

    /** Reads the list in the background (each header is opened for its length and format). */
    private fun load() {
        Thread {
            val found = try { Library.list(applicationContext, comma) } catch (_: Exception) { emptyList() }
            runOnUiThread { show(found) }
        }.start()
    }

    private fun show(found: List<Item>) {
        items = found
        // (si lo que suena ya no está, porque se borró, el reproductor se cierra)
        if (playing != null && found.none { it.uri == playing?.uri }) closePlayer()
        // (a row of its own: the system's highlight hid the text on some phones)
        listView.adapter = object : ArrayAdapter<Item>(this, R.layout.recording_row, android.R.id.text1, found) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                val item = found[position]
                v.findViewById<TextView>(android.R.id.text1).text = item.name
                v.findViewById<TextView>(android.R.id.text2).text = Actions.details(this@RecordingsActivity, item)
                return v
            }
        }
    }

    // --- el reproductor de abajo

    /** Plays ITEM in the bar at the bottom, in place of what played before. */
    private fun play(item: Item) {
        closePlayer()
        val p = MediaPlayer()
        try {
            p.setDataSource(this, item.uri)
            p.prepare()
        } catch (e: Exception) {
            p.release()
            Toast.makeText(this, getString(R.string.cannot_play, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            return
        }
        player = p
        playing = item
        playerName.text = item.name
        playerBar.max = p.duration.coerceAtLeast(1)
        p.setOnCompletionListener { showPlayer() }
        p.start()
        playerBox.visibility = View.VISIBLE
        handler.post(ticker)
    }

    private fun closePlayer() {
        handler.removeCallbacks(ticker)
        player?.release()
        player = null
        playing = null
        playerBox.visibility = View.GONE
    }

    // La posición y el tiempo, cinco veces por segundo
    private val ticker = object : Runnable {
        override fun run() {
            showPlayer()
            handler.postDelayed(this, 200)
        }
    }

    private fun showPlayer() {
        val p = player ?: return
        playerBar.progress = p.currentPosition
        playerTime.text = Names.duration(p.currentPosition / 1000L) + " / " + Names.duration(p.duration / 1000L)
        playButton.text = if (p.isPlaying) "❚❚" else "▶"
        playButton.contentDescription = getString(if (p.isPlaying) R.string.pause else R.string.play)
    }

    override fun onStop() {
        // (fuera de la lista no sigue sonando)
        closePlayer()
        super.onStop()
    }

    /** The recordings selected now, in the order of the list. */
    private fun checked(): List<Item> {
        val c = listView.checkedItemPositions ?: return emptyList()
        return items.indices.filter { c[it] }.map { items[it] }
    }

    // La barra de la selección: cuántas hay, y qué se puede hacer con ellas
    private val selection = object : AbsListView.MultiChoiceModeListener {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            fun add(id: Int, title: Int) =
                menu.add(Menu.NONE, id, Menu.NONE, title).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            add(MENU_SHARE, R.string.share)
            add(MENU_DELETE, R.string.delete)
            add(MENU_RENAME, R.string.rename)
            add(MENU_ALL, R.string.select_all)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            // cambiar el nombre, solo de una
            menu.findItem(MENU_RENAME)?.isVisible = listView.checkedItemCount == 1
            return true
        }

        override fun onItemCheckedStateChanged(mode: ActionMode, position: Int, id: Long, checked: Boolean) {
            mode.title = getString(R.string.selected, listView.checkedItemCount)
            mode.invalidate()
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val chosen = checked()
            when (item.itemId) {
                MENU_ALL -> {
                    for (i in items.indices) listView.setItemChecked(i, true)
                    return true
                }
                MENU_RENAME -> chosen.firstOrNull()?.let { item -> Actions.askName(this@RecordingsActivity, item) { rename(item, it) } }
                MENU_SHARE -> Actions.share(this@RecordingsActivity, chosen)
                MENU_DELETE -> askDelete(chosen)
                else -> return false
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {}
    }

    // --- cambiar el nombre, borrar (reproducir y compartir: Actions)

    private fun rename(item: Item, name: String) {
        try {
            Library.rename(this, item, name)
            load()
        } catch (e: SecurityException) {
            confirm(listOf(item), name, e)
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
        }
    }

    private fun askDelete(chosen: List<Item>) {
        if (chosen.isEmpty()) return
        val message = if (chosen.size == 1) getString(R.string.delete_confirm, chosen[0].name)
        else getString(R.string.delete_confirm_many, chosen.size)
        AlertDialog.Builder(this).setTitle(R.string.delete).setMessage(message)
            .setPositiveButton(R.string.delete) { _, _ -> delete(chosen) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** Deletes what it can; those this app no longer owns go together to Android's confirmation. */
    private fun delete(chosen: List<Item>) {
        val refused = mutableListOf<Item>()
        var refusal: SecurityException? = null
        for (item in chosen) {
            try {
                Library.delete(this, item)
            } catch (e: SecurityException) {
                refused += item
                refusal = e
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
            }
        }
        load()
        refusal?.let { confirm(refused, null, it) }
    }

    /** Android's own dialog to confirm a change to a recording this app no longer owns (made before it was
     * installed again); the change is made once confirmed. */
    private fun confirm(chosen: List<Item>, name: String?, e: SecurityException) {
        val uris = chosen.map { it.uri }
        val sender = when {
            // (Android 11 y posteriores: un solo diálogo para todas)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                (if (name == null) MediaStore.createDeleteRequest(contentResolver, uris)
                else MediaStore.createWriteRequest(contentResolver, uris)).intentSender
            e is android.app.RecoverableSecurityException -> e.userAction.actionIntent.intentSender
            else -> {
                Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
                return
            }
        }
        pending = chosen to name
        startIntentSenderForResult(sender, if (name == null) CONFIRM_DELETE else CONFIRM_RENAME, null, 0, 0, 0)
    }

    @Deprecated("Activity's own")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        val (chosen, name) = pending ?: return
        pending = null
        if (result != RESULT_OK) return
        // En Android 11 y posteriores, borrar ya está hecho; cambiar el nombre (y borrar en el 10) se hace ahora
        for (item in chosen) {
            try {
                if (name != null) Library.rename(this, item, name)
                else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) Library.delete(this, item)
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
            }
        }
        load()
    }
}
