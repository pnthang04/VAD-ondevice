package io.github.pnthang04.vad.notes

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** The list of notes, newest first. */
internal class NotesActivity : Activity(), Dictation.Screen {
    private val adapter = NoteAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.notes)
        fitSystemBars(findViewById(R.id.root))
        setActionBar(findViewById(R.id.toolbar))
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.emptyView = findViewById(R.id.empty)
        list.setOnItemClickListener { _, _, position, _ -> open(adapter.getItem(position).id) }
        findViewById<View>(R.id.create).setOnClickListener { open(notes.book.create().id) }
    }

    override fun onStart() {
        super.onStart()
        notes.dictation.screen = this
        changed()
    }

    override fun onStop() {
        if (notes.dictation.screen === this) notes.dictation.screen = null
        super.onStop()
    }

    override fun saveEdits() = Unit

    // Sentences spoken just before leaving a note can still arrive here.
    override fun changed() {
        val dictation = notes.dictation
        notes.book.all().forEach { dictation.discardIfEmpty(it.id) }
        adapter.show(notes.book.all())
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.notes, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != R.id.licenses) return super.onOptionsItemSelected(item)
        val text = assets.list("licenses").orEmpty().joinToString("\n\n") { name ->
            assets.open("licenses/$name").bufferedReader().use { it.readText().trim() }
        }
        AlertDialog.Builder(this).setTitle(R.string.licenses).setMessage(text)
            .setPositiveButton(android.R.string.ok, null).show()
        return true
    }

    private fun open(id: Long) {
        // A late sentence must not make this screen tidy away the empty note that is about to open.
        notes.dictation.screen = null
        startActivity(Intent(this, NoteActivity::class.java).putExtra(NoteActivity.ID, id))
    }

    private inner class NoteAdapter : BaseAdapter() {
        private var shown = emptyList<Note>()
        private val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

        fun show(notes: List<Note>) {
            shown = notes
            notifyDataSetChanged()
        }

        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = shown[position].id
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(parent.context).inflate(R.layout.note_row, parent, false)
            val note = shown[position]
            view.findViewById<TextView>(R.id.title).text = note.title.ifEmpty { getString(R.string.writing) }
            view.findViewById<TextView>(R.id.date).text = dates.format(Date(note.id))
            return view
        }
    }
}
