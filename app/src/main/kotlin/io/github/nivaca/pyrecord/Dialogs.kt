// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los diálogos de la ventana: los ajustes (la entrada, el formato, la
 * frecuencia, la profundidad, los canales), las licencias y el “Acerca de”.
 *
 * Los ajustes solo ofrecen lo que la entrada elegida dice admitir; al
 * cambiar de entrada o de formato, las listas se rehacen. Arriba va el
 * preajuste, que pone los demás valores; tocar uno a mano lo deja en
 * “Personalizado”. Una ayuda breve
 * va escrita debajo de cada control.
 */
package io.github.nivaca.pyrecord

import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.util.Locale

object Dialogs {
    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** A scrolling column for a dialog, and the column itself. */
    private fun column(context: Context): Pair<ScrollView, LinearLayout> {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = context.dp(20)
            setPadding(pad, context.dp(8), pad, context.dp(8))
        }
        return ScrollView(context).apply { addView(col) } to col
    }

    private fun label(col: LinearLayout, text: String): TextView = TextView(col.context).apply {
        this.text = text
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
        setPadding(0, col.context.dp(12), 0, 0)
        col.addView(this)
    }

    /** A heading over a group of settings, in the accent colour. */
    private fun section(col: LinearLayout, text: String) {
        col.addView(TextView(col.context).apply {
            this.text = text.uppercase()
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent))
            setTextColor(a.getColor(0, currentTextColor))
            a.recycle()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setPadding(0, col.context.dp(if (col.childCount == 0) 4 else 20), 0, 0)
        })
    }

    /** HELP stays hidden; an “ⓘ” after TRIGGER's text shows it or hides it again. */
    private fun tip(trigger: TextView, help: TextView) {
        help.visibility = View.GONE
        trigger.text = trigger.text.toString() + "  ⓘ"
        trigger.setOnClickListener {
            help.visibility = if (help.visibility == View.GONE) View.VISIBLE else View.GONE
        }
    }

    /** A box to tick, with its help behind an “ⓘ” at the end of the line. */
    private fun checkBox(col: LinearLayout, text: String, checked: Boolean, helpText: String): CheckBox {
        val context = col.context
        val box = CheckBox(context).apply {
            this.text = text
            isChecked = checked
        }
        // (la “ⓘ” va aparte: un toque en el texto marca la casilla)
        val mark = TextView(context).apply {
            this.text = "ⓘ"
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
            val pad = context.dp(12)
            setPadding(pad, pad, 0, pad)
        }
        col.addView(LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(mark)
        })
        val help = help(col, helpText)
        help.visibility = View.GONE
        mark.setOnClickListener { help.visibility = if (help.visibility == View.GONE) View.VISIBLE else View.GONE }
        return box
    }

    private fun help(col: LinearLayout, text: String): TextView = TextView(col.context).apply {
        this.text = text
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
        alpha = 0.75f
        col.addView(this)
    }

    private fun spinner(col: LinearLayout): Spinner = Spinner(col.context).apply { col.addView(this) }

    private fun Spinner.fill(labels: List<String>, selected: Int) {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, labels)
        setSelection(selected.coerceAtLeast(0))
    }

    private fun Spinner.onPick(action: () -> Unit) {
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = action()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    /** The recording settings, and the screen and the language. */
    fun settings(activity: MainActivity, s: Settings, apply: (Settings) -> Unit) {
        val (scroll, col) = column(activity)
        fun str(id: Int) = activity.getString(id)
        val comma = activity.comma

        section(col, str(R.string.section_recording))
        // El preajuste: “Personalizado” (clave vacía) y los cinco
        label(col, str(R.string.preset))
        val presetKeys = listOf("") + Presets.ALL.map { it.key }
        val presetBox = spinner(col)
        presetBox.fill(presetKeys.map { Text.preset(activity, it) }, presetKeys.indexOf(s.preset))
        // (una sola ayuda, que cambia con el preajuste)
        val presetHelp = help(col, "")

        // La entrada: automática, o una de las que hay ahora
        val inputLabel = label(col, str(R.string.input))
        val inputs = Inputs.list(activity)
        val keys = listOf("") + inputs.map { Inputs.key(it) }
        val inputBox = spinner(col)
        val inputLabels = listOf(str(R.string.input_automatic)) + inputs.map { Inputs.label(activity, it) }
        // (la elegida que no está conectada se conserva, al final, marcada)
        val missing = s.device.isNotEmpty() && s.device !in keys
        inputBox.fill(if (missing) inputLabels + str(R.string.input_not_connected) else inputLabels,
            if (missing) keys.size else keys.indexOf(s.device))
        tip(inputLabel, help(col, str(R.string.input_help)))

        val formatLabel = label(col, str(R.string.format))
        val formatBox = spinner(col)
        formatBox.fill(listOf(str(R.string.format_wav), str(R.string.format_flac)), Settings.FORMATS.indexOf(s.format))
        tip(formatLabel, help(col, str(R.string.format_help)))

        // Frecuencia, bits y canales: la ayuda solo con un toque en la “ⓘ”
        val rateLabel = label(col, str(R.string.sample_rate))
        val rateBox = spinner(col)
        val rateHelp = help(col, "")
        tip(rateLabel, rateHelp)

        val depthLabel = label(col, str(R.string.bit_depth))
        val depthBox = spinner(col)
        val depthHelp = help(col, "")
        tip(depthLabel, depthHelp)

        val channelLabel = label(col, str(R.string.channels))
        val channelBox = spinner(col)
        tip(channelLabel, help(col, str(R.string.channels_help)))

        var rates = listOf<Int>()
        var depths = listOf<String>()
        var chans = listOf<Int>()
        var wanted = s

        fun device(): String = keys.getOrNull(inputBox.selectedItemPosition) ?: s.device
        fun format(): String = Settings.FORMATS[formatBox.selectedItemPosition.coerceAtLeast(0)]

        /** The lists for the input and format chosen now, keeping what was chosen where it can. */
        fun refill() {
            val fitted = Inputs.fit(activity, wanted.copy(device = device(), format = format()))
            val d = Inputs.reference(activity, device())
            rates = Inputs.rates(d)
            rateBox.fill(rates.map { Text.rate(it, comma) }, rates.indexOf(fitted.rate))
            rateHelp.text = if (d?.sampleRates?.isNotEmpty() == true) str(R.string.rate_help_own) else str(R.string.rate_help_any)
            depths = Inputs.depths().filter { format() != "flac" || it != "32f" }
            depthBox.fill(depths.map { Text.depth(activity, it) }, depths.indexOf(fitted.bits))
            depthHelp.text = str(R.string.depth_help) + when (Inputs.wide(d)) {
                false -> "\n" + str(R.string.depth_help_16)
                else -> ""
            } + if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) "\n" + str(R.string.depth_help_old) else ""
            chans = Inputs.channels(d)
            channelBox.fill(chans.map { Text.channels(activity, it) }, chans.indexOf(fitted.channels))
        }

        fun preset(): Preset? = Presets.find(presetKeys.getOrElse(presetBox.selectedItemPosition) { "" })

        fun current(): Settings = wanted.copy(
            device = device(), format = format(),
            rate = rates.getOrElse(rateBox.selectedItemPosition) { wanted.rate },
            bits = depths.getOrElse(depthBox.selectedItemPosition) { wanted.bits },
            channels = chans.getOrElse(channelBox.selectedItemPosition) { wanted.channels },
            preset = preset()?.key ?: "")

        /** The preset's values for the input chosen now, in every list. */
        fun applyPreset(p: Preset) {
            wanted = p.on(wanted.copy(device = device()))
            formatBox.setSelection(Settings.FORMATS.indexOf(p.format))
            refill()
        }

        /** Back to Custom, if the values no longer are the preset's. */
        fun checkPreset() {
            val p = preset() ?: return
            val now = current()
            if (!p.matches(now, Inputs.fit(activity, p.on(now)))) presetBox.setSelection(0)
        }

        fun showPresetHelp() { presetHelp.text = Text.presetHelp(activity, preset()?.key ?: "") }

        // (un preajuste que ya no coincide con lo guardado se muestra como Personalizado)
        Presets.find(s.preset)?.let { p -> if (!p.matches(s, Inputs.fit(activity, p.on(s)))) presetBox.setSelection(0) }
        showPresetHelp()
        refill()
        // Al cambiar de entrada o de formato, lo elegido se recuerda y las listas se rehacen
        var ready = false
        presetBox.onPick {
            showPresetHelp()
            if (ready) preset()?.let { applyPreset(it) }
        }
        inputBox.onPick {
            if (ready) {
                // con un preajuste, sus valores se ajustan a la entrada nueva
                val p = preset()
                if (p != null) applyPreset(p) else { wanted = current(); refill() }
            }
        }
        formatBox.onPick { if (ready) { wanted = current(); refill(); checkPreset() } }
        rateBox.onPick { if (ready) checkPreset() }
        depthBox.onPick { if (ready) checkPreset() }
        channelBox.onPick { if (ready) checkPreset() }
        inputBox.post { ready = true }

        // What only concerns the app, under a heading of its own
        section(col, str(R.string.section_app))
        val screen = checkBox(col, str(R.string.keep_screen_on), s.keepScreenOn, str(R.string.keep_screen_on_help))
        val onlyRecording = checkBox(col, str(R.string.meters_only_recording), s.metersOnlyRecording,
            str(R.string.meters_only_recording_help))
        val hold = checkBox(col, str(R.string.hold_to_stop_setting), s.holdToStop, str(R.string.hold_to_stop_help))

        // El idioma de esta app sola (Android 13 y posteriores); antes, el del sistema
        var languageBox: Spinner? = null
        val codes = listOf("", "en", "es")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            label(col, str(R.string.language))
            val manager = activity.getSystemService(LocaleManager::class.java)
            val now = manager.applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language ?: ""
            languageBox = spinner(col).apply {
                fill(listOf(str(R.string.language_system), "English", "Español"), codes.indexOf(now).coerceAtLeast(0))
            }
        }

        AlertDialog.Builder(activity).setTitle(R.string.settings).setView(scroll)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                apply(current().copy(keepScreenOn = screen.isChecked, metersOnlyRecording = onlyRecording.isChecked,
                    holdToStop = hold.isChecked))
                languageBox?.let { box ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val code = codes[box.selectedItemPosition]
                        val manager = activity.getSystemService(LocaleManager::class.java)
                        val now = manager.applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language ?: ""
                        // (Android vuelve a abrir la ventana en el idioma nuevo)
                        if (code != now) manager.applicationLocales =
                            if (code.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList(Locale.forLanguageTag(code))
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    fun about(activity: Context) {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
        val text = TextView(activity).apply {
            val pad = activity.dp(20)
            setPadding(pad, pad / 2, pad, 0)
            text = "py-record · " + activity.getString(R.string.version, version) + "\n\n" +
                activity.getString(R.string.about_text) + "\n\n" +
                "Nicolas Vaughan <nicolasvaughan@proton.me>\n" + activity.getString(R.string.licence) + "\n\n" +
                "https://github.com/nivaca/py-record"
            Linkify.addLinks(this, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES)
            movementMethod = LinkMovementMethod.getInstance()
        }
        AlertDialog.Builder(activity).setTitle(R.string.about_title).setView(text)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    /** What the APK carries from others, with the full text of each licence. */
    fun licences(activity: Context) {
        val items = Licenses.components.map { c ->
            c.name + (if (c.version.isNotEmpty()) " " + c.version else "") + "\n" + c.holder + " · " + c.license
        }
        AlertDialog.Builder(activity).setTitle(R.string.licences)
            .setItems(items.toTypedArray()) { _, which ->
                val c = Licenses.components[which]
                val body = c.files.joinToString("\n\n") { f ->
                    activity.assets.open(f).bufferedReader().use { Licenses.reflow(it.readText()) }
                }
                val (scroll, col) = column(activity)
                col.addView(TextView(activity).apply {
                    text = c.url + "\n\n" + body
                    setTextIsSelectable(true)
                    Linkify.addLinks(this, Linkify.WEB_URLS)
                })
                AlertDialog.Builder(activity).setTitle(c.name).setView(scroll)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
            .setPositiveButton(android.R.string.ok, null).show()
    }
}
