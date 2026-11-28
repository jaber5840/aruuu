package com.example.brain

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface BrainUiState {
    data object Loading : BrainUiState
    data class Success(val memories: List<BrainMemory>) : BrainUiState
    data class Error(val message: String) : BrainUiState
}

class ZoyaBrainViewModel(
    private val repository: ZoyaBrainRepository,
    private val currentUserId: String
) : ViewModel() {

    val uiState: StateFlow<BrainUiState> = repository.observeMemories(currentUserId)
        .map<List<BrainMemory>, BrainUiState> { BrainUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing Zoya Brain memories", rootError)
            emit(BrainUiState.Error(rootError.message ?: "Failed to sync Zoya Brain memories"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = BrainUiState.Loading
        )

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    fun addMemory(
        category: BrainCategory,
        content: String,
        onComplete: () -> Unit = {}
    ) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            _feedbackMessage.value = "Age kichu likho (e.g. Biriyani bhalo lage)."
            return
        }
        if (trimmed.length > ZoyaBrainRepository.MAX_CONTENT_LENGTH) {
            _feedbackMessage.value = "Max ${ZoyaBrainRepository.MAX_CONTENT_LENGTH} characters allow kore."
            return
        }
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.addMemory(
                userId = currentUserId,
                category = category,
                content = trimmed,
                source = BrainSource.MANUAL
            )
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _feedbackMessage.value = "${category.label} Brain-e save hoyeche!"
                    onComplete()
                },
                onFailure = { error ->
                    _feedbackMessage.value = error.localizedMessage ?: "Save kora jayni"
                }
            )
        }
    }

    fun toggleCategory(memory: BrainMemory, newCategory: BrainCategory, onComplete: () -> Unit = {}) {
        if (memory.id.isBlank() || memory.resolvedCategory() == newCategory) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.updateMemory(
                userId = currentUserId,
                memoryId = memory.id,
                category = newCategory,
                content = memory.content,
                source = BrainSource.MANUAL
            )
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _feedbackMessage.value = "Updated to ${newCategory.label}"
                    onComplete()
                },
                onFailure = { error ->
                    _feedbackMessage.value = error.localizedMessage ?: "Update kora jayni"
                }
            )
        }
    }

    fun deleteMemory(memory: BrainMemory, onComplete: () -> Unit = {}) {
        if (memory.id.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteMemory(currentUserId, memory.id)
            result.fold(
                onSuccess = {
                    _feedbackMessage.value = "Removed from Zoya Brain"
                    onComplete()
                },
                onFailure = { error ->
                    _feedbackMessage.value = error.localizedMessage ?: "Delete kora jayni"
                }
            )
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    private companion object {
        const val TAG = "ZoyaBrainVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
