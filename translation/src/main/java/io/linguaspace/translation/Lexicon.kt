package io.linguaspace.translation

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val app: String, val original: String, val result: String, val manual: Boolean)

interface TranslationRepository {
    fun manual(app: String, original: String): String?
    fun cached(app: String, original: String, variant: String): String?
    fun write(entry: Entry, variant: String = "")
}

class Lexicon(context: Context) : SQLiteOpenHelper(context, "lexicon.db", null, 1), TranslationRepository {
    init { setWriteAheadLoggingEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE lex (
            app TEXT NOT NULL, original TEXT NOT NULL, variant TEXT NOT NULL,
            result TEXT NOT NULL, updated INTEGER NOT NULL,
            PRIMARY KEY(app, original, variant))""")
        db.execSQL("CREATE INDEX by_time ON lex(updated)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
        error("Unsupported lexicon version $from → $to")
    }

    override fun manual(app: String, original: String): String? =
        cached(app, original, "") ?: cached("", original, "")

    override fun cached(app: String, original: String, variant: String): String? =
        readableDatabase.rawQuery(
            "SELECT result FROM lex WHERE app=? AND original=? AND variant=?",
            arrayOf(app, original, variant)
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun write(entry: Entry, variant: String) {
        require(entry.manual == variant.isEmpty() && TextPolicy.accepts(entry.original) &&
            TextPolicy.valid(entry.original, entry.result))
        val values = ContentValues().apply {
            put("app", entry.app)
            put("original", entry.original)
            put("variant", variant)
            put("result", entry.result)
            put("updated", System.currentTimeMillis())
        }
        check(writableDatabase.insertWithOnConflict("lex", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    fun trim(limitMb: Int) {
        val db = writableDatabase
        val used = db.rawQuery("SELECT page_count * page_size FROM pragma_page_count(), pragma_page_size()", null)
            .use { it.moveToFirst(); it.getLong(0) }
        if (used < limitMb * 1024L * 1024L) return
        val free = db.rawQuery("PRAGMA freelist_count", null).use { it.moveToFirst(); it.getLong(0) }
        if (free < 256) db.execSQL("DELETE FROM lex WHERE rowid IN (SELECT rowid FROM lex WHERE variant<>'' ORDER BY updated LIMIT 2048)")
    }

    fun clear(app: String? = null, manual: Boolean = false) {
        val condition = if (manual) "1" else "variant<>''"
        if (app == null) writableDatabase.delete("lex", condition, null)
        else writableDatabase.delete("lex", "app=? AND $condition", arrayOf(app))
    }
    fun remove(entry: Entry) {
        val type = if (entry.manual) "variant=''" else "variant<>''"
        writableDatabase.delete("lex", "app=? AND original=? AND $type", arrayOf(entry.app, entry.original))
    }

    fun list(app: String, query: String = "", manualOnly: Boolean = false): List<Entry> {
        val extra = if (manualOnly) "LIMIT 10001" else "LIMIT 200"
        val sql = "SELECT app,original,result,variant FROM lex WHERE app=? AND (instr(original,?)>0 OR instr(result,?)>0) " +
            (if (manualOnly) "AND variant='' " else "") + "ORDER BY updated DESC " + extra
        return readableDatabase.rawQuery(sql, arrayOf(app, query, query)).use { c ->
            buildList { while (c.moveToNext()) add(Entry(c.getString(0), c.getString(1), c.getString(2), c.getString(3).isEmpty())) }
        }
    }

    fun export(app: String, csv: Boolean): String {
        val rows = list(app, manualOnly = true)
        require(rows.size <= 10000)
        return Exchange.encode(rows, csv)
    }

    fun import(app: String, payload: String): Int {
        val rows = Exchange.decode(app, payload)
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { write(it) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return rows.size
    }
}

object Exchange {
    private fun quote(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    fun encode(rows: List<Entry>, csv: Boolean): String {
        if (csv) return "original,result\r\n" + rows.joinToString("\r\n") {
            quote(it.original) + "," + quote(it.result)
        }
        return JSONArray().apply {
            rows.forEach { put(JSONObject().put("original", it.original).put("result", it.result)) }
        }.toString(2)
    }

    fun decode(app: String, input: String): List<Entry> {
        require(input.length <= 4_194_304)
        val text = input.removePrefix("\uFEFF").trim()
        val rows = if (text.startsWith("[")) {
            val a = JSONArray(text)
            require(a.length() <= 10000)
            List(a.length()) { i ->
                val item = a.getJSONObject(i)
                Entry(app, item.getString("original"), item.getString("result"), true)
            }
        } else parseCsv(app, text)
        require(rows.size in 1..10000 && rows.all { TextPolicy.accepts(it.original) && TextPolicy.valid(it.original, it.result) })
        return rows
    }

    private fun parseCsv(app: String, text: String): List<Entry> = buildList {
        val fields = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        val data = text + "\n"
        while (index < data.length) {
            when (val c = data[index++]) {
                '"' -> if (quoted && data.getOrNull(index) == '"') { cell.append('"'); index++ }
                    else quoted = !quoted
                ',', '\n', '\r' -> if (quoted) cell.append(c) else {
                    if (c == '\r') continue
                    fields.add(cell.toString())
                    cell.clear()
                    require(fields.size <= 2)
                    if (c == '\n') {
                        require(fields.size == 2)
                        if (fields != listOf("original", "result")) add(Entry(app, fields[0], fields[1], true))
                        fields.clear()
                        require(size <= 10000)
                    }
                }
                else -> cell.append(c)
            }
        }
        require(!quoted)
    }
}
