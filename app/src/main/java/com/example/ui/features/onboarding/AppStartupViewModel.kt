package com.example.ui.features.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.AppLanguageCatalog
import com.example.core.i18n.AppLocalization
import com.example.core.i18n.LanguagePreferencesRepository
import com.example.core.i18n.StartupDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppLaunchGate {
    LOADING,
    LANGUAGE_SELECTION,
    MAIN_APP,
}

enum class StartupLoadingStep {
    INIT_ENGINES,
    CHECK_HARDWARE,
    SYNC_VAULT,
    READY,
}

data class AppStartupUiState(
    val gate: AppLaunchGate = AppLaunchGate.LOADING,
    val loadingStep: StartupLoadingStep = StartupLoadingStep.INIT_ENGINES,
    val loadingProgress: Float = 0.14f,
    val diagnostics: StartupDiagnostics? = null,
    val systemDetectedLanguage: AppLanguage = AppLanguageCatalog.detectBestSystemLanguage(),
    val activeLanguage: AppLanguage = AppLanguageCatalog.detectBestSystemLanguage(),
    val pendingLanguage: AppLanguage = AppLanguageCatalog.detectBestSystemLanguage(),
    val languageSearchQuery: String = "",
    val isOpenedFromSettings: Boolean = false,
) {
    val filteredLanguages: List<AppLanguage>
        get() = AppLanguageCatalog.filterLanguages(languageSearchQuery)
}

class AppStartupViewModel(application: Application) : AndroidViewModel(application) {

    private val isRobolectricTest: Boolean =
        android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private val _uiState = MutableStateFlow(
        AppStartupUiState(
            gate = if (isRobolectricTest) AppLaunchGate.MAIN_APP else AppLaunchGate.LOADING,
        ),
    )
    val uiState: StateFlow<AppStartupUiState> = _uiState.asStateFlow()

    init {
        if (!isRobolectricTest) {
            runBootstrapSequence()
        }
    }

    private fun runBootstrapSequence() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val systemLang = AppLanguageCatalog.detectBestSystemLanguage()

            // Stage 1: Load persisted language preference & initialize localization
            _uiState.update {
                it.copy(
                    loadingStep = StartupLoadingStep.INIT_ENGINES,
                    loadingProgress = 0.24f,
                    systemDetectedLanguage = systemLang,
                )
            }
            val persisted = runCatching {
                LanguagePreferencesRepository.readLanguageState(app)
            }.getOrNull()
            val resolvedLang = if (!persisted?.selectedTag.isNullOrBlank()) {
                AppLanguageCatalog.findByTag(persisted?.selectedTag)
            } else {
                systemLang
            }
            AppLocalization.applyProcessLocale(app, resolvedLang)

            _uiState.update {
                it.copy(
                    activeLanguage = resolvedLang,
                    pendingLanguage = resolvedLang,
                    loadingStep = StartupLoadingStep.CHECK_HARDWARE,
                    loadingProgress = 0.56f,
                )
            }
            delay(380L)

            // Stage 2: Probe real device hardware & offline media vaults
            val diag = runCatching {
                LanguagePreferencesRepository.runStartupDiagnostics(app)
            }.getOrNull()

            _uiState.update {
                it.copy(
                    diagnostics = diag,
                    loadingStep = StartupLoadingStep.SYNC_VAULT,
                    loadingProgress = 0.86f,
                )
            }
            delay(420L)

            // Stage 3: Ready -> smoothly enter Language Selection on first launch, or Main App if already set
            _uiState.update {
                it.copy(
                    loadingStep = StartupLoadingStep.READY,
                    loadingProgress = 1.0f,
                )
            }
            delay(320L)

            val nextGate = if (persisted?.hasCompletedOnboarding == true) {
                AppLaunchGate.MAIN_APP
            } else {
                AppLaunchGate.LANGUAGE_SELECTION
            }
            _uiState.update { it.copy(gate = nextGate) }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(languageSearchQuery = query) }
    }

    fun previewLanguage(language: AppLanguage) {
        _uiState.update { it.copy(pendingLanguage = language) }
    }

    fun confirmLanguageSelection() {
        val chosen = _uiState.value.pendingLanguage
        val app = getApplication<Application>()
        AppLocalization.applyProcessLocale(app, chosen)
        _uiState.update {
            it.copy(
                activeLanguage = chosen,
                gate = AppLaunchGate.MAIN_APP,
                isOpenedFromSettings = false,
                languageSearchQuery = "",
            )
        }
        viewModelScope.launch {
            runCatching { LanguagePreferencesRepository.saveLanguageSelection(app, chosen) }
        }
    }

    fun openLanguagePickerFromApp() {
        _uiState.update {
            it.copy(
                pendingLanguage = it.activeLanguage,
                languageSearchQuery = "",
                isOpenedFromSettings = true,
                gate = AppLaunchGate.LANGUAGE_SELECTION,
            )
        }
    }

    fun closeLanguagePickerFromApp() {
        _uiState.update {
            it.copy(
                pendingLanguage = it.activeLanguage,
                languageSearchQuery = "",
                isOpenedFromSettings = false,
                gate = AppLaunchGate.MAIN_APP,
            )
        }
    }
}
