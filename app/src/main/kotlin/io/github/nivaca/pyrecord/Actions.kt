// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que se hace con una grabación, desde la lista o desde la tarjeta de la
 * última en la ventana: describirla en una línea, reproducirla en un
 * diálogo, pedir un nombre nuevo y compartirla (una o varias).
 */
package io.github.nivaca.pyrecord

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

object Actions {
    private fun Activity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun comma(activity: Activity) = activity.resources.configuration.locales[0].language == "es"

    /** "9 Dec 2026, 18:42 · 3:24 · 45.2 MB · 96 kHz · 24-bit · stereo". */
    fun details(activity: Activity, item: Item): String {
        val parts = mutableListOf(DateUtils.formatDateTime(activity, item.added * 1000,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH))
        if (item.seconds >= 0) parts += Names.duration(item.seconds)
        parts += Names.size(item.size, comma(activity))
        if (item.format.isNotEmpty()) parts += item.format
        return parts.joinToString(" · ")
    }

    /** Plays ITEM in a dialog, with a bar to move in it. */
    fun play(activity: Activity, item: Item) {
        val player = MediaPlayer()
        try {
            player.setDataSource(activity, item.uri)
            player.prepare()
        } catch (e: Exception) {
            player.release()
            Toast.makeText(activity, activity.getString(R.string.cannot_play, e.message ?: e.javaClass.simpleName),
                Toast.LENGTH_LONG).show()
            return
        }
        val pad = activity.dp(20)
        val bar = SeekBar(activity).apply { max = player.duration.coerceAtLeast(1) }
        val time = TextView(activity).apply { textAlignment = View.TEXT_ALIGNMENT_CENTER }
        val button = Button(activity).apply { isAllCaps = false }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(context).apply { text = details(activity, item) })
            addView(bar)
            addView(time)
            addView(button)
        }
        val handler = Handler(Looper.getMainLooper())
        fun showTime() {
            time.text = Names.duration(player.currentPosition / 1000L) + " / " + Names.duration(player.duration / 1000L)
            button.text = activity.getString(if (player.isPlaying) R.string.pause else R.string.play)
        }
        // (la barra y el tiempo, cinco veces por segundo)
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
        AlertDialog.Builder(activity).setTitle(item.name).setView(box)
            .setPositiveButton(R.string.close, null)
            .setOnDismissListener {
                handler.removeCallbacks(ticker)
                player.release()
            }.show()
    }

    /** Shares one recording or several. */
    fun share(activity: Activity, chosen: List<Item>) {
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
        activity.startActivity(Intent.createChooser(send,
            if (chosen.size == 1) chosen[0].name else activity.getString(R.string.selected, chosen.size)))
    }

    /** The file's extension, with its dot. */
    fun extension(item: Item) = "." + item.name.substringAfterLast('.', "wav")

    /** Asks for a new name for ITEM (the extension stays); DONE gets it, if it changed. */
    fun askName(activity: Activity, item: Item, done: (String) -> Unit) {
        val ext = extension(item)
        val field = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(item.name.removeSuffix(ext))
            selectAll()
        }
        val pad = activity.dp(20)
        val box = LinearLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply { text = ext })
        }
        AlertDialog.Builder(activity).setTitle(R.string.rename).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = Names.cleanFileName(field.text.toString(), ext)
                if (name != null && name != item.name) done(name)
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
