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
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.text.format.DateUtils
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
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
        // (the "activated" row shows which ones are selected)
        listView.adapter = object : ArrayAdapter<Item>(this, android.R.layout.simple_list_item_activated_2, android.R.id.text1, found) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                val item = found[position]
                v.findViewById<TextView>(android.R.id.text1).text = item.name
                v.findViewById<TextView>(android.R.id.text2).text = details(item)
                return v
            }
        }
    }

    /** "9 Dec 2026, 18:42 · 3:24 · 45.2 MB · 96 kHz · 24-bit · stereo". */
    private fun details(item: Item): String {
        val parts = mutableListOf(DateUtils.formatDateTime(this, item.added * 1000,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH))
        if (item.seconds >= 0) parts += Names.duration(item.seconds)
        parts += Names.size(item.size, comma)
        if (item.format.isNotEmpty()) parts += item.format
        return parts.joinToString(" · ")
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
                MENU_RENAME -> chosen.firstOrNull()?.let { askName(it) }
                MENU_SHARE -> share(chosen)
                MENU_DELETE -> askDelete(chosen)
                else -> return false
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {}
    }

    // --- reproducir

    private fun play(item: Item) {
        val player = MediaPlayer()
        try {
            player.setDataSource(this, item.uri)
            player.prepare()
        } catch (e: Exception) {
            player.release()
            Toast.makeText(this, getString(R.string.cannot_play, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            return
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val bar = SeekBar(this).apply { max = player.duration.coerceAtLeast(1) }
        val time = TextView(this).apply { textAlignment = View.TEXT_ALIGNMENT_CENTER }
        val button = Button(this).apply { isAllCaps = false }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(context).apply { text = details(item) })
            addView(bar)
            addView(time)
            addView(button)
        }
        val handler = Handler(Looper.getMainLooper())
        fun showTime() {
            time.text = Names.duration(player.currentPosition / 1000L) + " / " + Names.duration(player.duration / 1000L)
            button.text = getString(if (player.isPlaying) R.string.pause else R.string.play)
        }
        val ticker = object : Runnable {
            override fun run() {
                bar.progress = player.currentPosition
                showTime()
                handler.postDelayed(this, 200)
            }
        }
        button.setOnClickListener {
            if (player.isPlaying) player.pause() else player.start()
            showTime()
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) player.seekTo(value)
            }
            override fun onStartTrackingTouch(b: SeekBar) {}
            override fun onStopTrackingTouch(b: SeekBar) {}
        })
        player.setOnCompletionListener { showTime() }
        player.start()
        handler.post(ticker)
        AlertDialog.Builder(this).setTitle(item.name).setView(box)
            .setPositiveButton(R.string.close, null)
            .setOnDismissListener {
                handler.removeCallbacks(ticker)
                player.release()
            }.show()
    }

    // --- compartir, cambiar el nombre, borrar

    private fun share(chosen: List<Item>) {
        if (chosen.isEmpty()) return
        val send = if (chosen.size == 1) Intent(Intent.ACTION_SEND).apply {
            type = chosen[0].mime.ifEmpty { "audio/*" }
            putExtra(Intent.EXTRA_STREAM, chosen[0].uri)
        } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            // un solo tipo si todas son del mismo formato; si no, audio en general
            type = chosen.map { it.mime }.distinct().singleOrNull()?.ifEmpty { null } ?: "audio/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(chosen.map { it.uri }))
        }
        // Los archivos también como ClipData: así el selector puede leer sus nombres, no solo su número
        val clip = ClipData(chosen[0].name, arrayOf(send.type), ClipData.Item(chosen[0].uri))
        for (item in chosen.drop(1)) clip.addItem(ClipData.Item(item.uri))
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, if (chosen.size == 1) chosen[0].name else getString(R.string.selected, chosen.size)))
    }

    private fun extension(item: Item) = "." + item.name.substringAfterLast('.', "wav")

    private fun askName(item: Item) {
        val ext = extension(item)
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(item.name.removeSuffix(ext))
            selectAll()
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply { text = ext })
        }
        AlertDialog.Builder(this).setTitle(R.string.rename).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = Names.cleanFileName(field.text.toString(), ext)
                if (name != null && name != item.name) rename(item, name)
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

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
