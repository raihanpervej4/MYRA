package com.raihanx.myra.data.memory.timetravel

import com.raihanx.myra.devstudio.data.DevProjectRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class TimeTravelMemoryEngine(
    private val dao: TimeTravelMemoryDao,
    private val devProjectRepository: DevProjectRepository
) {
    private val turnsSinceSummary = AtomicInteger(0)
    private val recentCapturedIds = mutableListOf<String>()
    private val recentTurnBuffer = mutableListOf<String>()

    fun formatDateKey(timestampMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestampMs))
    }

    suspend fun captureTurn(
        userText: String,
        assistantText: String,
        nowMs: Long = System.currentTimeMillis()
    ): TimeTravelMemoryEntity? {
        val cleanUser = userText.trim()
        val cleanAssistant = assistantText.trim()
        if (cleanUser.isBlank() && cleanAssistant.isBlank()) return null

        // Privacy & noise guards
        if (MemoryPrivacyFilter.containsSensitiveCredential(cleanUser) ||
            MemoryPrivacyFilter.containsSensitiveCredential(cleanAssistant)) {
            return null
        }
        if (MemoryPrivacyFilter.isInsignificantFiller(cleanUser) && cleanAssistant.length < 25) {
            return null
        }

        val combined = if (cleanAssistant.isNotBlank()) {
            "User: $cleanUser | MYRA: ${cleanAssistant.take(260)}"
        } else {
            "User: $cleanUser"
        }

        val (projId, projName) = resolveProjectAssociation(cleanUser, cleanAssistant)
        val category = classifyCategory(cleanUser, cleanAssistant, projId.isNotBlank())
        val status = detectCompletionStatus(cleanUser, cleanAssistant, category)
        val importance = computeImportance(cleanUser, category, status)
        val topicKey = deriveTopicKey(cleanUser, category, projId)
        val dateKey = formatDateKey(nowMs)
        val vec = TimeTravelEmbeddings.embed(combined)
        val keywords = TimeTravelEmbeddings.extractKeywords(combined)

        // Check for duplicate in same day + project
        val sameDay = dao.getByDateKey(dateKey)
        val duplicate = sameDay.firstOrNull { existing ->
            existing.projectId == projId &&
                TimeTravelEmbeddings.cosine(vec, TimeTravelEmbeddings.fromJson(existing.embeddingJson)) >= 0.90f
        }
        if (duplicate != null) {
            val mergedStatus = if (status == TimeTravelMemoryEntity.STATUS_COMPLETED) status else duplicate.completionStatus
            val updated = duplicate.copy(
                timestamp = nowMs,
                completionStatus = mergedStatus,
                importanceScore = maxOf(duplicate.importanceScore, importance)
            )
            dao.updateMemory(updated)
            return updated
        }

        val newId = UUID.randomUUID().toString()
        val relatedIds = mutableListOf<String>()

        // Preserve historical decisions/preferences instead of silently overwriting
        if (topicKey.isNotBlank() &&
            (category == TimeTravelMemoryEntity.CAT_DECISION || category == TimeTravelMemoryEntity.CAT_PREFERENCES)
        ) {
            val priorCurrent = dao.getCurrentByTopicKey(topicKey)
            for (old in priorCurrent) {
                relatedIds.add(old.id)
                dao.updateMemory(
                    old.copy(
                        isCurrent = false,
                        completionStatus = TimeTravelMemoryEntity.STATUS_OBSOLETE,
                        relatedMemoryIds = appendId(old.relatedMemoryIds, newId)
                    )
                )
            }
        }

        // If completing a task in the same project, mark matching pending task as completed
        if (status == TimeTravelMemoryEntity.STATUS_COMPLETED && projId.isNotBlank()) {
            val pending = dao.getByProjectId(projId, 20).filter {
                it.completionStatus == TimeTravelMemoryEntity.STATUS_PENDING ||
                    it.completionStatus == TimeTravelMemoryEntity.STATUS_IN_PROGRESS
            }
            val bestMatch = pending.maxByOrNull {
                TimeTravelEmbeddings.cosine(vec, TimeTravelEmbeddings.fromJson(it.embeddingJson))
            }
            if (bestMatch != null &&
                TimeTravelEmbeddings.cosine(vec, TimeTravelEmbeddings.fromJson(bestMatch.embeddingJson)) >= 0.45f
            ) {
                relatedIds.add(bestMatch.id)
                dao.updateMemory(
                    bestMatch.copy(
                        completionStatus = TimeTravelMemoryEntity.STATUS_COMPLETED,
                        relatedMemoryIds = appendId(bestMatch.relatedMemoryIds, newId)
                    )
                )
            }
        }

        val entity = TimeTravelMemoryEntity(
            id = newId,
            timestamp = nowMs,
            dateKey = dateKey,
            category = category,
            projectId = projId,
            projectName = projName,
            content = combined,
            importanceScore = importance,
            completionStatus = status,
            isCurrent = true,
            topicKey = topicKey,
            relatedMemoryIds = relatedIds.joinToString(","),
            keywords = keywords,
            embeddingJson = TimeTravelEmbeddings.toJson(vec)
        )
        dao.upsertMemory(entity)

        synchronized(recentCapturedIds) {
            recentCapturedIds.add(newId)
            recentTurnBuffer.add(combined)
        }
        if (turnsSinceSummary.incrementAndGet() >= 8) {
            turnsSinceSummary.set(0)
            summarizeRecentSession(dateKey, projId, projName)
        }

        return entity
    }

    suspend fun summarizeRecentSession(dateKey: String, projectId: String, projectName: String): MemorySummaryEntity? {
        val idsSnapshot: List<String>
        val turnsSnapshot: List<String>
        synchronized(recentCapturedIds) {
            if (recentTurnBuffer.isEmpty()) return null
            idsSnapshot = recentCapturedIds.toList()
            turnsSnapshot = recentTurnBuffer.toList()
            recentCapturedIds.clear()
            recentTurnBuffer.clear()
        }

        val projectRecords = if (projectId.isNotBlank()) dao.getByProjectId(projectId, 25) else dao.getByDateKey(dateKey)
        val decisions = projectRecords.filter { it.category == TimeTravelMemoryEntity.CAT_DECISION && it.isCurrent }
            .take(4).joinToString("; ") { it.content.take(120) }
        val completed = projectRecords.filter { it.completionStatus == TimeTravelMemoryEntity.STATUS_COMPLETED }
            .take(4).joinToString("; ") { it.content.take(100) }
        val pending = projectRecords.filter {
            it.completionStatus == TimeTravelMemoryEntity.STATUS_PENDING ||
                it.completionStatus == TimeTravelMemoryEntity.STATUS_IN_PROGRESS
        }.take(4).joinToString("; ") { it.content.take(100) }

        val summary = MemorySummaryEntity(
            id = UUID.randomUUID().toString(),
            sessionDateKey = dateKey,
            projectId = projectId,
            projectName = projectName,
            mainDiscussion = turnsSnapshot.takeLast(5).joinToString(" | ").take(450),
            importantDecisions = decisions,
            projectState = if (projectName.isNotBlank()) "Active work on $projectName" else "General conversation",
            completedWork = completed,
            pendingWork = pending,
            nextAction = pending.split(";").firstOrNull()?.trim().orEmpty(),
            linkedMemoryIds = idsSnapshot.joinToString(",")
        )
        dao.upsertSummary(summary)
        return summary
    }

    private suspend fun resolveProjectAssociation(userText: String, assistantText: String): Pair<String, String> {
        val combined = "$userText $assistantText".lowercase(Locale.ROOT)
        val projects = devProjectRepository.getAllProjects()
        for (p in projects) {
            if (p.name.isNotBlank() && combined.contains(p.name.lowercase(Locale.ROOT))) {
                return p.id to p.name
            }
        }
        // Check explicit named projects/topics so unrelated projects never mix
        val explicitTopicMatch = Regex("""(?i)\b(?:on|for|about)\s+(?:the\s+)?([a-z0-9_-]{3,24}\s+(?:app|website|project|system|updater|avatar))\b""").find(combined)
        if (explicitTopicMatch != null) {
            val name = explicitTopicMatch.groupValues[1].trim()
            val slug = "topic_${name.replace(Regex("[^a-z0-9]+"), "_")}"
            return slug to name
        }
        val active = devProjectRepository.getActiveProject()
        val isDevRelated = combined.contains("app") || combined.contains("apk") || combined.contains("build") ||
            combined.contains("code") || combined.contains("website") || combined.contains("error") ||
            combined.contains("gradle") || combined.contains("project") || combined.contains("update")
        if (active != null && isDevRelated) {
            return active.id to active.name
        }
        return "" to ""
    }

    private fun classifyCategory(userText: String, assistantText: String, hasProject: Boolean): String {
        val l = "$userText $assistantText".lowercase(Locale.ROOT)
        return when {
            l.contains("decided") || l.contains("decision") || l.contains("always use") ||
                l.contains("let's use") || l.contains("instead of") || l.contains("faisla") ->
                TimeTravelMemoryEntity.CAT_DECISION
            l.contains("error") || l.contains("failed") || l.contains("bug") || l.contains("crash") ||
                l.contains("problem") || l.contains("issue") || l.contains("fixed") ->
                TimeTravelMemoryEntity.CAT_PROBLEM_SOLUTION
            l.contains("prefer") || l.contains("favorite") || l.contains("pasand") || l.contains("like to") ->
                TimeTravelMemoryEntity.CAT_PREFERENCES
            l.contains("todo") || l.contains("pending") || l.contains("need to") || l.contains("next step") ||
                l.contains("complete") || l.contains("finished") || l.contains("done") ->
                TimeTravelMemoryEntity.CAT_TASK
            l.contains("birthday") || l.contains("my name") || l.contains("i live") || l.contains("routine") ->
                TimeTravelMemoryEntity.CAT_PERSONAL
            hasProject ->
                TimeTravelMemoryEntity.CAT_PROJECT
            else ->
                TimeTravelMemoryEntity.CAT_CONVERSATION
        }
    }

    private fun detectCompletionStatus(userText: String, assistantText: String, category: String): String {
        val l = "$userText $assistantText".lowercase(Locale.ROOT)
        return when {
            l.contains("completed") || l.contains("finished") || l.contains("fixed") ||
                l.contains("configured") || l.contains("succeeded") || l.contains("done") ->
                TimeTravelMemoryEntity.STATUS_COMPLETED
            l.contains("pending") || l.contains("unfinished") || l.contains("later") ||
                l.contains("remaining") || l.contains("need to") || l.contains("todo") ||
                l.contains("still need") ->
                TimeTravelMemoryEntity.STATUS_PENDING
            category == TimeTravelMemoryEntity.CAT_TASK || category == TimeTravelMemoryEntity.CAT_PROJECT ->
                TimeTravelMemoryEntity.STATUS_IN_PROGRESS
            else ->
                TimeTravelMemoryEntity.STATUS_NONE
        }
    }

    private fun computeImportance(userText: String, category: String, status: String): Int {
        var score = when (category) {
            TimeTravelMemoryEntity.CAT_DECISION -> 9
            TimeTravelMemoryEntity.CAT_PROJECT -> 8
            TimeTravelMemoryEntity.CAT_PROBLEM_SOLUTION -> 8
            TimeTravelMemoryEntity.CAT_TASK -> 8
            TimeTravelMemoryEntity.CAT_PERSONAL -> 8
            TimeTravelMemoryEntity.CAT_PREFERENCES -> 7
            else -> 5
        }
        if (status == TimeTravelMemoryEntity.STATUS_PENDING) score = maxOf(score, 8)
        if (userText.length > 60) score = (score + 1).coerceAtMost(10)
        return score
    }

    private fun deriveTopicKey(userText: String, category: String, projectId: String): String {
        if (category != TimeTravelMemoryEntity.CAT_DECISION && category != TimeTravelMemoryEntity.CAT_PREFERENCES) {
            return ""
        }
        val words = userText.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 4 && it !in setOf("decided", "always", "prefer", "instead", "about", "should", "will") }
            .take(3)
        if (words.isEmpty()) return ""
        return "${projectId.ifBlank { "global" }}_${words.joinToString("_")}"
    }

    private fun appendId(existing: String, id: String): String {
        if (existing.isBlank()) return id
        return "$existing,$id"
    }
}
