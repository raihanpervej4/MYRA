package com.raihanx.myra.data.repository

import com.raihanx.myra.data.model.ChatTurn
import com.raihanx.myra.data.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ChatRepository(private val preferences: AppPreferences) {

    private val _turns = MutableStateFlow<List<ChatTurn>>(emptyList())
    val turns: StateFlow<List<ChatTurn>> = _turns.asStateFlow()

    init {
        _turns.value = preferences.loadChatHistory()
    }

    @Synchronized
    fun addTurn(userText: String, jarvisText: String) {
        addCustomTurn(
            userText = userText,
            jarvisText = jarvisText
        )
    }

    @Synchronized
    fun addCustomTurn(
        userText: String,
        jarvisText: String,
        actionType: String? = null,
        taskId: String? = null,
        apkPath: String? = null,
        apkFileName: String? = null,
        apkPackageName: String? = null,
        apkBuildVariant: String? = null,
        apkSizeLabel: String? = null,
        buildProjectName: String? = null,
        shoppingProductsJson: String? = null
    ) {
        val cleanUser = userText.trim()
        val cleanJarvis = jarvisText.trim()

        if (cleanUser.isEmpty() && cleanJarvis.isEmpty()) return

        val currentList = _turns.value.toMutableList()

        if (actionType == null && currentList.isNotEmpty()) {
            val last = currentList.last()
            if (last.actionType == null &&
                last.userTranscript == cleanUser &&
                last.jarvisResponse == cleanJarvis
            ) {
                return
            }
        }

        val newTurn = ChatTurn(
            userTranscript = cleanUser.ifEmpty { if (actionType != null) "" else "(Audio query)" },
            jarvisResponse = cleanJarvis.ifEmpty { "(Audio response)" },
            actionType = actionType,
            taskId = taskId,
            apkPath = apkPath,
            apkFileName = apkFileName,
            apkPackageName = apkPackageName,
            apkBuildVariant = apkBuildVariant,
            apkSizeLabel = apkSizeLabel,
            buildProjectName = buildProjectName,
            shoppingProductsJson = shoppingProductsJson
        )

        currentList.add(newTurn)
        if (currentList.size > 100) {
            currentList.removeAt(0)
        }

        _turns.value = currentList
        preferences.saveChatHistory(currentList)
    }

    @Synchronized
    fun clearHistory() {
        _turns.value = emptyList()
        preferences.clearChatHistory()
    }
}
