package io.github.pnthang04.vad.notes

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/** One recording: its sentences, each of which can be played and corrected. */
internal class NoteActivity : Activity(), NotesApp.Screen {
    private var id = 0L
    private lateinit var list: ListView
    private lateinit var status: TextView
    private lateinit var action: Button
    private val adapter = SentenceAdapter()
    private val ticks = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            showStatus()
            adapter.highlight()
            ticks.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getLongExtra(ID, 0)
        setContentView(R.layout.note)
        fitSystemBars(findViewById(R.id.root))
        setActionBar(findViewById(R.id.toolbar))
        actionBar?.setDisplayHomeAsUpEnabled(true)
        list = findViewById(R.id.list)
        status = findViewById(R.id.status)
        action = findViewById(R.id.action)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> play(adapter.getItem(position)) }
        list.setOnItemLongClickListener { _, _, position, _ -> edit(position) }
        status.setOnClickListener { if (app.scribe.failed) app.scribe.retry() }
        action.setOnClickListener {
            when {
                app.recorder.id == id -> app.recorder.stop()
                app.player.id == id -> app.player.stop()
                else -> app.player.play(id, app.library.sound(id), 0)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.show(this)
        ticks.post(tick)
    }

    override fun onStop() {
        ticks.removeCallbacks(tick)
        app.hide(this)
        super.onStop()
    }

    override fun changed() {
        // A recording that never heard anything is removed, and so is one that the user deleted.
        val recording = app.library[id] ?: return finish()
        actionBar?.title = recording.title.ifEmpty { getString(R.string.note) }
        adapter.show(recording.segments)
        val live = app.recorder.id == id
        action.visibility = if (live || recording.hasAudio && recording.complete) View.VISIBLE else View.GONE
        action.setText(if (live) R.string.stop else if (app.player.id == id) R.string.stop_playing else R.string.play)
        // The microphone would hear the loudspeaker.
        action.isEnabled = if (live) app.recorder.state != Recorder.State.STOPPING else !app.recorder.active
        action.alpha = if (action.isEnabled) 1f else 0.6f
        invalidateOptionsMenu()
        showStatus()
    }

    private fun showStatus() {
        val recording = app.library[id] ?: return
        val recorder = app.recorder
        val waiting = recording.waiting
        val text = when {
            recorder.id == id -> Transcript.time(recorder.milliseconds * RATE / 1000) + " · " + getString(when (recorder.state) {
                Recorder.State.SPEAKING -> R.string.speaking
                Recorder.State.INTERRUPTED -> R.string.interrupted
                Recorder.State.STOPPING -> R.string.stopping
                else -> R.string.listening
            })
            app.player.id == id -> Transcript.time(app.player.position) + " / " + Transcript.time(recording.samples)
            waiting > 0 && app.scribe.failed -> getString(R.string.error_recognizer)
            waiting > 0 -> resources.getQuantityString(R.plurals.waiting, waiting, waiting)
            !recording.complete -> getString(if (app.scribe.failed) R.string.error_recognizer else R.string.reading)
            recording.partial -> getString(if (recording.samples == 0L) R.string.error_file else R.string.error_partial)
            recorder.problem != null && !recorder.active -> getString(checkNotNull(recorder.problem).message)
            recording.segments.isEmpty() -> getString(R.string.no_speech)
            recording.hasAudio -> getString(R.string.hint)
            else -> getString(R.string.no_audio)
        }
        if (status.text.toString() != text) status.text = text
    }

    private fun play(segment: Segment) {
        val recording = app.library[id] ?: return
        if (recording.hasAudio && recording.complete && segment.end > segment.start && !app.recorder.active) {
            app.player.play(id, app.library.sound(id), segment.start)
        }
    }

    private fun edit(index: Int): Boolean {
        val written = app.library[id]?.segments?.getOrNull(index)?.takeIf { it.spoken }?.text ?: return false
        ask(R.string.edit, written) { app.library.write(id, index, it) }
        return true
    }

    private fun ask(title: Int, text: String, done: (String) -> Unit) {
        val view = LayoutInflater.from(this).inflate(R.layout.edit, null)
        val input = view.findViewById<EditText>(R.id.input)
        input.setText(text)
        input.setSelection(text.length)
        AlertDialog.Builder(this).setTitle(title).setView(view).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                done(input.text.toString().trim())
                changed()
            }.show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.note, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val recording = app.library[id] ?: return false
        val written = recording.segments.any { !it.text.isNullOrBlank() }
        val finished = recording.complete && recording.waiting == 0
        menu.findItem(R.id.share).isEnabled = written
        menu.findItem(R.id.save_text).isEnabled = written
        menu.findItem(R.id.save_captions).isEnabled = written && recording.samples > 0
        menu.findItem(R.id.save_sound).isEnabled = recording.hasAudio && recording.complete
        // Sentences that are still waiting are read from the audio.
        menu.findItem(R.id.delete_sound).isEnabled = recording.hasAudio && finished
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.share -> share()
            R.id.save_text -> save(NotesApp.Format.TEXT)
            R.id.save_captions -> save(NotesApp.Format.CAPTIONS)
            R.id.save_sound -> save(NotesApp.Format.SOUND)
            R.id.rename -> ask(R.string.rename, app.library[id]?.title.orEmpty()) { app.library.rename(id, it) }
            R.id.delete_sound -> confirm(R.string.delete_sound_question) {
                if (app.player.id == id) app.player.stop()
                app.library.deleteAudio(id)
                changed()
            }
            R.id.delete -> confirm(R.string.delete_question) {
                app.delete(id)
                finish()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun confirm(question: Int, done: () -> Unit) {
        AlertDialog.Builder(this).setMessage(question).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> done() }.show()
    }

    private fun share() {
        val text = app.library[id]?.let(Transcript::text).orEmpty()
        // Android refuses to hand over about half a million characters or more.
        if (text.length > 200_000) return save(NotesApp.Format.TEXT)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun save(format: NotesApp.Format) {
        val name = app.library[id]?.title.orEmpty().take(40).replace(Regex("[^\\p{L}\\p{M}\\p{N} _-]"), "").trim()
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(format.type).putExtra(Intent.EXTRA_TITLE, "${name.ifEmpty { getString(R.string.note) }}.${format.extension}"),
            SAVE_REQUEST + format.ordinal)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val format = NotesApp.Format.values().getOrNull(requestCode - SAVE_REQUEST) ?: return
        val target = data?.data
        if (resultCode == RESULT_OK && target != null) app.save(id, format, target) { saved ->
            Toast.makeText(app, if (saved) R.string.saved else R.string.error_save, Toast.LENGTH_LONG).show()
        }
    }

    private inner class SentenceAdapter : BaseAdapter() {
        private var shown = emptyList<Segment>()
        private var playing = -1

        fun show(segments: List<Segment>) {
            if (segments === shown) return
            shown = segments
            notifyDataSetChanged()
        }

        fun highlight() {
            val position = app.player.position
            val index = if (app.player.id == id) shown.indexOfLast { it.spoken && it.start <= position && it.end > it.start } else -1
            if (index == playing) return
            playing = index
            notifyDataSetChanged()
            if (index >= 0 && index !in list.firstVisiblePosition..list.lastVisiblePosition) list.smoothScrollToPosition(index)
        }

        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(parent.context).inflate(R.layout.sentence_row, parent, false)
            val segment = shown[position]
            val time = view.findViewById<TextView>(R.id.time)
            val text = view.findViewById<TextView>(R.id.text)
            time.visibility = if (segment.end > segment.start || !segment.spoken) View.VISIBLE else View.GONE
            time.text = Transcript.time(segment.start)
            text.text = when {
                !segment.spoken -> getString(R.string.gap, Transcript.time(segment.missingMs * RATE / 1000))
                segment.text == null -> getString(R.string.writing)
                else -> segment.text.ifEmpty { getString(R.string.nothing_recognized) }
            }
            text.setTextColor(getColor(if (segment.spoken && !segment.text.isNullOrEmpty()) R.color.ink else R.color.muted))
            view.setBackgroundColor(getColor(if (position == playing) R.color.playing else android.R.color.transparent))
            return view
        }
    }

    companion object {
        const val ID = "note"
        private const val SAVE_REQUEST = 10
    }
}
