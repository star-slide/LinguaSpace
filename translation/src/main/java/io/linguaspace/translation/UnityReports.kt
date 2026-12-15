package io.linguaspace.translation

/** Session-only, bounded review history. Never persisted or exported. */
class UnityReports {
    data class Report(val status: Int, val writes: Int, val restores: Int)
    private class Session {
        var report = Report(0, 0, 0)
        val pending = linkedSetOf<String>()
    }
    private val sessions = linkedMapOf<String, Session>()

    @Synchronized fun record(app: String, status: Int, writes: Int, restores: Int, missing: Array<out String>) {
        if (app.length !in 1..255 || missing.size > 128) return
        val session = sessions.getOrPut(app) { Session() }
        if (sessions.size > 8) sessions.remove(sessions.keys.first())
        val previous = session.report
        session.report = Report(status, previous.writes + writes.coerceIn(0, 384),
            previous.restores + restores.coerceIn(0, 384))
        missing.filter(TextPolicy::accepts).forEach { original ->
            session.pending.remove(original)
            session.pending.add(original)
        }
        while (session.pending.size > 100) session.pending.remove(session.pending.first())
    }

    @Synchronized fun report(app: String) = sessions[app]?.report
    @Synchronized fun pending(app: String) = sessions[app]?.pending?.toList()?.asReversed().orEmpty()
    @Synchronized fun resolved(app: String, original: String) {
        sessions[app]?.pending?.remove(original)
    }
    @Synchronized fun clear(app: String) { sessions.remove(app) }
}
