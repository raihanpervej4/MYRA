package com.raihanx.myra.data.memory.timetravel

import com.raihanx.myra.devstudio.data.DevProjectRepository
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class TimeTravelRecallEngine(
    private val dao: TimeTravelMemoryDao,
    private val devProjectRepository: DevProjectRepository
) {
    data class TimelineBuckets(
        val today: List<TimeTravelMemoryEntity>,
        val yesterday: List<TimeTravelMemoryEntity>,
        val last7Days: List<TimeTravelMemoryEntity>,
        val last30Days: List<TimeTravelMemoryEntity>,
        val older: List<TimeTravelMemoryEntity>,
        val unfinishedTasks: List<TimeTravelMemoryEntity>,
        val importantDecisions: List<TimeTravelMemoryEntity>
    )

    suspend fun getTimeline(nowMs: Long = System.currentTimeMillis()): TimelineBuckets {
        val todayKey = dateKey(nowMs)
        val yesterdayKey = dateKey(nowMs - 24L * 60L * 60L * 1000L)
        val sevenDaysAgo = nowMs - 7L * 24L * 60L * 60L * 1000L
        val thirtyDaysAgo = nowMs - 30L * 24L * 60L * 60L * 1000L

        val allRecent = dao.getRecentMemories(120)
        val unfinished = dao.getUnfinishedTasks(20)
        val decisions = dao.getDecisions(20)

        return TimelineBuckets(
            today = allRecent.filter { it.dateKey == todayKey },
            yesterday = allRecent.filter { it.dateKey == yesterdayKey },
            last7Days = allRecent.filter { it.timestamp >= sevenDaysAgo && it.dateKey != todayKey && it.dateKey != yesterdayKey },
            last30Days = allRecent.filter { it.timestamp in thirtyDaysAgo until sevenDaysAgo },
            older = allRecent.filter { it.timestamp < thirtyDaysAgo },
            unfinishedTasks = unfinished,
            importantDecisions = decisions
        )
    }

    /**
     * Builds a compact, high-signal automatic resumption context for new conversations.
     * Never dumps the entire memory database into the prompt.
     */
    suspend fun buildSessionResumptionContext(nowMs: Long = System.currentTimeMillis()): String {
        val activeProj = devProjectRepository.getActiveProject()
        val unfinished = dao.getUnfinishedTasks(5)
        val recentDecisions = dao.getDecisions(5).filter { it.isCurrent }.take(4)
        val recentSummaries = dao.getRecentSummaries(3)
        val yesterdayKey = dateKey(nowMs - 24L * 60L * 60L * 1000L)
        val yesterdayItems = dao.getByDateKey(yesterdayKey).take(4)

        if (activeProj == null && unfinished.isEmpty() && recentDecisions.isEmpty() &&
            recentSummaries.isEmpty() && yesterdayItems.isEmpty()
        ) {
            return ""
        }

        return buildString {
            appendLine("[TIME TRAVEL MEMORY & CONTINUOUS CONTEXT — ALWAYS ACTIVE]:")
            if (activeProj != null) {
                appendLine("ACTIVE PROJECT: ${activeProj.name} (${activeProj.projectType}, Status: ${activeProj.lastBuildStatus})")
                if (activeProj.completedFeatures.isNotBlank()) appendLine("  Completed: ${activeProj.completedFeatures.take(220)}")
                if (activeProj.pendingTasks.isNotBlank()) appendLine("  Pending: ${activeProj.pendingTasks.take(220)}")
            }
            if (yesterdayItems.isNotEmpty()) {
                appendLine("YESTERDAY ($yesterdayKey):")
                yesterdayItems.forEach { appendLine("  - [${it.projectName.ifBlank { it.category }}] ${it.content.take(160)}") }
            }
            if (unfinished.isNotEmpty()) {
                appendLine("UNFINISHED TASKS:")
                unfinished.forEach { appendLine("  - (${it.dateKey}) [${it.projectName.ifBlank { "General" }}] ${it.content.take(150)}") }
            }
            if (recentDecisions.isNotEmpty()) {
                appendLine("CURRENT DECISIONS:")
                recentDecisions.forEach { appendLine("  - (${it.dateKey}) ${it.content.take(150)}") }
            }
            if (recentSummaries.isNotEmpty()) {
                val latest = recentSummaries.first()
                appendLine("LATEST SESSION SUMMARY (${latest.sessionDateKey}): ${latest.mainDiscussion.take(220)}")
                if (latest.nextAction.isNotBlank()) appendLine("  Next action: ${latest.nextAction}")
            }
            appendLine("RULE: Give priority to the user's current request; mention relevant past context naturally without repeating identical greetings or inventing unstored history.")
        }.trim()
    }

    /**
     * Retrieves relevant memories for a specific user utterance (including time-travel queries
     * like "yesterday", "last Monday", "kal hum kya kar rahe the", "problems", "decisions").
     */
    suspend fun retrieveForUtterance(query: String, nowMs: Long = System.currentTimeMillis()): String {
        val clean = query.trim()
        if (clean.isBlank()) return ""
        val lower = clean.lowercase(Locale.ROOT)

        // 1. Check date-specific recall (Today / Yesterday / Weekday)
        val targetDateKey = resolveDateKeyFromQuery(lower, nowMs)
        if (targetDateKey != null) {
            val dated = dao.getByDateKey(targetDateKey)
            val summaries = dao.getSummariesForDate(targetDateKey)
            if (dated.isEmpty() && summaries.isEmpty()) {
                return "[TIME TRAVEL QUERY RESULT FOR $targetDateKey]: NO STORED MEMORIES FOUND. Tell the user honestly that there is no recorded conversation or project memory for that date—do NOT invent anything."
            }
            return buildString {
                appendLine("[TIME TRAVEL MEMORY RECALL FOR $targetDateKey]:")
                summaries.take(2).forEach { s ->
                    appendLine("Summary: ${s.mainDiscussion}")
                    if (s.completedWork.isNotBlank()) appendLine("Completed: ${s.completedWork}")
                    if (s.pendingWork.isNotBlank()) appendLine("Pending: ${s.pendingWork}")
                }
                dated.take(8).forEach { m ->
                    appendLine("- [${m.category}${if (m.projectName.isNotBlank()) "/${m.projectName}" else ""}] (${m.completionStatus}) ${m.content}")
                }
            }.trim()
        }

        // 2. Semantic + keyword recall across all memories
        val qVec = TimeTravelEmbeddings.embed(clean)
        val pool = dao.getRecentMemories(120)
        val scored = pool.map { m ->
            val sim = TimeTravelEmbeddings.cosine(qVec, TimeTravelEmbeddings.fromJson(m.embeddingJson))
            val kwBoost = if (m.content.lowercase(Locale.ROOT).contains(lower.take(18))) 0.25f else 0f
            val decisionBoost = if (!m.isCurrent) -0.10f else 0.05f
            m to (sim + kwBoost + decisionBoost)
        }.filter { it.second >= 0.24f }
            .sortedByDescending { it.second }
            .take(6)

        if (scored.isEmpty()) {
            val isExplicitRecallQuestion = lower.contains("remember") || lower.contains("last time") ||
                lower.contains("previous") || lower.contains("did we") || lower.contains("when did") ||
                lower.contains("yaad") || lower.contains("kal ") || lower.contains("pichle")
            return if (isExplicitRecallQuestion) {
                "[TIME TRAVEL SEARCH]: NO MATCHING MEMORY FOUND FOR '$clean'. State honestly that you have no stored memory of that discussion."
            } else {
                ""
            }
        }

        return buildString {
            appendLine("[RELEVANT TIME TRAVEL MEMORIES]:")
            scored.forEach { (m, _) ->
                val stateLabel = if (!m.isCurrent) "HISTORICAL/SUPERSEDED" else m.completionStatus
                appendLine("- (${m.dateKey}) [${m.category}${if (m.projectName.isNotBlank()) "/${m.projectName}" else ""}] [$stateLabel]: ${m.content}")
            }
        }.trim()
    }

    fun resolveDateKeyFromQuery(lowerQuery: String, nowMs: Long): String? {
        if (lowerQuery.contains("yesterday") || Regex("\\bkal\\b").containsMatchIn(lowerQuery)) {
            return dateKey(nowMs - 24L * 60L * 60L * 1000L)
        }
        if (lowerQuery.contains("today") || Regex("\\baaj\\b").containsMatchIn(lowerQuery)) {
            return dateKey(nowMs)
        }
        val weekdays = mapOf(
            "sunday" to Calendar.SUNDAY,
            "monday" to Calendar.MONDAY,
            "tuesday" to Calendar.TUESDAY,
            "wednesday" to Calendar.WEDNESDAY,
            "thursday" to Calendar.THURSDAY,
            "friday" to Calendar.FRIDAY,
            "saturday" to Calendar.SATURDAY
        )
        for ((name, calDay) in weekdays) {
            if (lowerQuery.contains(name)) {
                val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
                for (back in 1..7) {
                    cal.add(Calendar.DAY_OF_YEAR, -1)
                    if (cal.get(Calendar.DAY_OF_WEEK) == calDay) {
                        return dateKey(cal.timeInMillis)
                    }
                }
            }
        }
        return null
    }

    private fun dateKey(timestampMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestampMs))
    }
}
