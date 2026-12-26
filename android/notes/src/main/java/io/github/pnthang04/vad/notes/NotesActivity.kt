package io.github.pnthang04.vad.notes

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.SearchView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** The recordings, newest first. Also receives sound that another app shares. */
internal class NotesActivity : Activity(), NotesApp.Screen {
    private val adapter = RecordingAdapter()
    private lateinit var problem: TextView
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.notes)
        fitSystemBars(findViewById(R.id.root))
        setActionBar(findViewById(R.id.toolbar))
        problem = findViewById(R.id.problem)
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.emptyView = findViewById(R.id.empty)
        list.setOnItemClickListener { _, _, position, _ -> show(adapter.getItem(position).id) }
        findViewById<View>(R.id.record).setOnClickListener { requestStart() }
        findViewById<View>(R.id.open).setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*", "application/ogg")), OPEN_REQUEST)
        }
        if (savedInstanceState == null) receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    @Suppress("DEPRECATION") // The typed variant needs API 33.
    private fun receive(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let(::open)
    }

    private fun open(uri: Uri) = app.open(uri) { id ->
        if (id == null) Toast.makeText(app, R.string.error_file, Toast.LENGTH_LONG).show()
        else if (!isFinishing && !isDestroyed) show(id)
    }

    override fun onStart() {
        super.onStart()
        app.show(this)
    }

    override fun onStop() {
        app.hide(this)
        super.onStop()
    }

    override fun changed() {
        adapter.show(app.library.all().filter { recording ->
            query.isBlank() || recording.title.contains(query, ignoreCase = true) ||
                recording.segments.any { it.text.orEmpty().contains(query, ignoreCase = true) }
        })
        findViewById<TextView>(R.id.empty).setText(if (query.isBlank()) R.string.empty else R.string.not_found)
        val message = app.recorder.problem?.message
        problem.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) problem.setText(message)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.notes, menu)
        (menu.findItem(R.id.search).actionView as SearchView).setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(text: String) = false
            override fun onQueryTextChange(text: String): Boolean {
                query = text.trim()
                changed()
                return true
            }
        })
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.keep_audio).isChecked = app.keepAudio
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.keep_audio -> app.keepAudio = !app.keepAudio
            R.id.licenses -> {
                val text = assets.list("licenses").orEmpty().joinToString("\n\n") { name ->
                    assets.open("licenses/$name").bufferedReader().use { it.readText().trim() }
                }
                AlertDialog.Builder(this).setTitle(R.string.licenses).setMessage(text)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun show(id: Long) = startActivity(Intent(this, NoteActivity::class.java).putExtra(NoteActivity.ID, id))

    private fun requestStart() {
        val running = app.recorder.id
        if (running != null) return show(running)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            app.record()?.let(::show)
        } else {
            // Without the second permission recording works too, only its notification stays hidden.
            requestPermissions(listOfNotNull(Manifest.permission.RECORD_AUDIO,
                if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null).toTypedArray(),
                MICROPHONE_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // Without a result the request was interrupted, which does not mean that the user refused.
        when (results.getOrNull(permissions.indexOf(Manifest.permission.RECORD_AUDIO))) {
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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == OPEN_REQUEST && resultCode == RESULT_OK) data?.data?.let(::open)
    }

    private inner class RecordingAdapter : BaseAdapter() {
        private var shown = emptyList<Recording>()
        private val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

        fun show(recordings: List<Recording>) {
            shown = recordings
            notifyDataSetChanged()
        }

        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = shown[position].id
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(parent.context).inflate(R.layout.note_row, parent, false)
            val recording = shown[position]
            view.findViewById<TextView>(R.id.title).text = recording.title.ifEmpty {
                getString(if (recording.waiting > 0 || !recording.complete) R.string.writing else R.string.no_speech)
            }
            val done = recording.sentences - recording.waiting
            view.findViewById<TextView>(R.id.date).text = listOfNotNull(
                dates.format(Date(recording.id)),
                if (recording.samples > 0) Transcript.time(recording.samples) else null,
                when {
                    app.recorder.id == recording.id -> getString(R.string.recording)
                    !recording.complete -> getString(R.string.reading)
                    recording.waiting > 0 -> getString(R.string.progress, done, recording.sentences)
                    else -> null
                },
            ).joinToString(" · ")
            return view
        }
    }

    private companion object {
        const val MICROPHONE_REQUEST = 1
        const val OPEN_REQUEST = 2
    }
}
