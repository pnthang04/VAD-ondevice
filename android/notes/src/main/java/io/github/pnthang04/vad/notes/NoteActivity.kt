package io.github.pnthang04.vad.notes

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/** One note: editable text that grows by a line for every sentence spoken. */
internal class NoteActivity : Activity(), Dictation.Screen {
    private val dictation get() = notes.dictation
    private var id = 0L
    private lateinit var text: EditText
    private lateinit var status: TextView
    private lateinit var record: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getLongExtra(ID, 0)
        setContentView(R.layout.note)
        fitSystemBars(findViewById(R.id.root))
        setActionBar(findViewById(R.id.toolbar))
        actionBar?.setDisplayHomeAsUpEnabled(true)
        text = findViewById(R.id.text)
        status = findViewById(R.id.status)
        record = findViewById(R.id.record)
        record.setOnClickListener { if (dictation.state == Dictation.State.IDLE) requestStart() else dictation.stop() }
        // An empty note is not stored, so it is gone when the system restarted the app.
        if (notes.book[id] == null) finish()
    }

    override fun onStart() {
        super.onStart()
        dictation.screen = this
        changed()
    }

    // The list starts before this screen stops, and it removes notes that are still empty by then.
    override fun onPause() {
        saveEdits()
        super.onPause()
    }

    override fun onStop() {
        saveEdits()
        if (dictation.screen === this) dictation.screen = null
        if (!isChangingConfigurations) {
            dictation.stop()
            if (isFinishing) dictation.discardIfEmpty(id)
        }
        super.onStop()
    }

    // The book is the only copy that survives, so the view must not restore an older text over it.
    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        showText()
    }

    override fun saveEdits() = notes.book.edit(id, text.text.toString())

    override fun changed() {
        showText()
        val mine = dictation.noteId == id
        val error = dictation.error
        val waiting = dictation.pending
        status.text = when {
            mine && dictation.state == Dictation.State.SPEAKING -> getString(R.string.speaking)
            mine && dictation.state == Dictation.State.LISTENING && waiting == 0 -> getString(R.string.listening)
            waiting > 0 -> resources.getQuantityString(R.plurals.recognizing, waiting, waiting)
            error != null -> getString(error.message)
            dictation.state == Dictation.State.STOPPING -> getString(R.string.stopping)
            else -> getString(R.string.ready)
        }
        val running = dictation.state == Dictation.State.LISTENING || dictation.state == Dictation.State.SPEAKING
        record.setText(if (running) R.string.stop else R.string.record)
        record.isEnabled = dictation.state != Dictation.State.STOPPING
        record.alpha = if (record.isEnabled) 1f else 0.6f
        if (running) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** Shows a new line without moving a cursor that the user placed inside the text. */
    private fun showText() {
        val stored = notes.book[id]?.text ?: return
        val shown = text.text.toString()
        if (stored == shown) return
        val atEnd = text.selectionStart >= shown.length
        val start = text.selectionStart
        val end = text.selectionEnd
        text.setText(stored)
        if (atEnd) text.setSelection(stored.length)
        else text.setSelection(start.coerceIn(0, stored.length), end.coerceIn(0, stored.length))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.note, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.share -> share()
            R.id.delete -> AlertDialog.Builder(this).setMessage(R.string.delete_question)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete) { _, _ -> delete() }.show()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun share() {
        val content = text.text.toString()
        if (content.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content)
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun delete() {
        dictation.stop()
        notes.book.delete(id)
        finish()
    }

    private fun requestStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            saveEdits()
            dictation.start(id)
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // An empty result means that the request was interrupted, not that the user refused.
        when (results.firstOrNull()) {
            PackageManager.PERMISSION_GRANTED -> requestStart()
            PackageManager.PERMISSION_DENIED -> AlertDialog.Builder(this)
                .setTitle(R.string.mic_permission_needed)
                .setMessage(R.string.mic_permission_explanation)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)))
                }.show()
        }
    }

    companion object {
        const val ID = "note"
        private const val MICROPHONE_REQUEST = 1
    }
}
