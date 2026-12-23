package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FavoritesRepository
import com.example.data.PickupAiRepository
import com.example.model.FavoriteLine
import com.example.model.GeneratedLine
import com.example.model.LineTone
import com.example.model.SituationCategory
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data object Loading : GenerationUiState
    data class Success(val lines: List<GeneratedLine>) : GenerationUiState
    data class Error(val message: String) : GenerationUiState
}

sealed interface FavoritesUiState {
    data object Loading : FavoritesUiState
    data class Success(val items: List<FavoriteLine>) : FavoritesUiState
    data class Error(val message: String) : FavoritesUiState
}

enum class SpeechSpeed(val rate: Float, val label: String) {
    SLOW(0.85f, "0.85×"),
    NORMAL(1.0f, "1.0×"),
    FAST(1.15f, "1.15×"),
}

class PickupViewModel(
    private val aiRepository: PickupAiRepository,
    private val favoritesRepository: FavoritesRepository,
    private val currentUserId: String,
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow(SituationCategory.CAFE)
    val selectedCategory: StateFlow<SituationCategory> = _selectedCategory.asStateFlow()

    private val _selectedTone = MutableStateFlow(LineTone.WARM)
    val selectedTone: StateFlow<LineTone> = _selectedTone.asStateFlow()

    private val _customContext = MutableStateFlow("")
    val customContext: StateFlow<String> = _customContext.asStateFlow()

    private val _speechSpeed = MutableStateFlow(SpeechSpeed.NORMAL)
    val speechSpeed: StateFlow<SpeechSpeed> = _speechSpeed.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private val _favoriteFilterCategory = MutableStateFlow<SituationCategory?>(null)
    val favoriteFilterCategory: StateFlow<SituationCategory?> = _favoriteFilterCategory.asStateFlow()

    private val _favoriteSearchQuery = MutableStateFlow("")
    val favoriteSearchQuery: StateFlow<String> = _favoriteSearchQuery.asStateFlow()

    private val _mishaCheers = MutableStateFlow(0)
    val mishaCheers: StateFlow<Int> = _mishaCheers.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val favoritesState: StateFlow<FavoritesUiState> = favoritesRepository
        .observeFavorites(currentUserId)
        .map<List<FavoriteLine>, FavoritesUiState> { FavoritesUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing favorites", rootError)
            emit(FavoritesUiState.Error(rootError.message ?: "Не удалось загрузить избранное"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = FavoritesUiState.Loading,
        )

    fun selectCategory(category: SituationCategory) {
        _selectedCategory.value = category
    }

    fun selectTone(tone: LineTone) {
        _selectedTone.value = tone
    }

    fun updateCustomContext(value: String) {
        if (value.length <= 200) {
            _customContext.value = value
        }
    }

    fun selectSpeechSpeed(speed: SpeechSpeed) {
        _speechSpeed.value = speed
    }

    fun selectFavoriteFilter(category: SituationCategory?) {
        _favoriteFilterCategory.value = category
    }

    fun updateFavoriteSearch(query: String) {
        _favoriteSearchQuery.value = query
    }

    fun cheerForMisha() {
        _mishaCheers.value = _mishaCheers.value + 1
    }

    fun generateLines() {
        if (_generationState.value is GenerationUiState.Loading) return
        val category = _selectedCategory.value
        val tone = _selectedTone.value
        val details = _customContext.value

        viewModelScope.launch {
            _generationState.value = GenerationUiState.Loading
            try {
                val lines = aiRepository.generatePickupLines(
                    category = category,
                    tone = tone,
                    customContext = details,
                )
                _generationState.value = GenerationUiState.Success(lines)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Pickup generation timed out after fallback attempt", e)
                _generationState.value = GenerationUiState.Error(
                    "Превышено время ожидания генерации. Пожалуйста, попробуйте ещё раз."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pickup generation failed", e)
                _generationState.value = GenerationUiState.Error(
                    e.localizedMessage ?: "Не удалось сгенерировать фразы."
                )
            }
        }
    }

    fun saveFavorite(line: GeneratedLine) {
        viewModelScope.launch {
            val result = favoritesRepository.addFavorite(line)
            result.onSuccess {
                _snackbarEvents.tryEmit("Сохранено в избранное")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось сохранить фразу")
            }
        }
    }

    fun updateFavorite(favoriteId: String, text: String, note: String) {
        viewModelScope.launch {
            val result = favoritesRepository.updateFavorite(favoriteId, text, note)
            result.onSuccess {
                _snackbarEvents.tryEmit("Изменения сохранены")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось обновить фразу")
            }
        }
    }

    fun deleteFavorite(favoriteId: String) {
        viewModelScope.launch {
            val result = favoritesRepository.deleteFavorite(favoriteId)
            result.onSuccess {
                _snackbarEvents.tryEmit("Удалено из избранного")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось удалить фразу")
            }
        }
    }

    private companion object {
        const val TAG = "PickupVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
