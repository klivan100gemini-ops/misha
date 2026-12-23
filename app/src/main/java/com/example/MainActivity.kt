package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.audio.SpeechPlaybackManager
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.FavoritesRepository
import com.example.data.PickupAiRepository
import com.example.firebase.configureAppCheck
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.GeneratorScreen
import com.example.ui.screens.SecretMishaScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FavoritesUiState
import com.example.viewmodel.PickupViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

enum class AppTab(
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    GENERATE(
        labelRes = R.string.nav_generate,
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_tab_generate",
    ),
    FAVORITES(
        labelRes = R.string.nav_favorites,
        selectedIcon = Icons.Rounded.Bookmark,
        unselectedIcon = Icons.Outlined.BookmarkBorder,
        testTag = "nav_tab_favorites",
    ),
    SECRET(
        labelRes = R.string.nav_secret,
        selectedIcon = Icons.Rounded.Celebration,
        unselectedIcon = Icons.Outlined.Celebration,
        testTag = "nav_tab_secret",
    ),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNavigation()
                }
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { /* Reactive authStateFlow transitions automatically */ })
    } else {
        key(user.uid) {
            AuthenticatedAppShell(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedAppShell(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val speechManager = remember(context) { SpeechPlaybackManager(context) }
    DisposableEffect(speechManager) {
        onDispose { speechManager.shutdown() }
    }

    val viewModel: PickupViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PickupViewModel(
                    aiRepository = PickupAiRepository(),
                    favoritesRepository = FavoritesRepository(db),
                    currentUserId = currentUserId,
                )
            }
        },
    )

    var currentTab by rememberSaveable { mutableStateOf(AppTab.GENERATE) }

    BackHandler(enabled = currentTab != AppTab.GENERATE) {
        speechManager.stop()
        currentTab = AppTab.GENERATE
    }

    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val selectedTone by viewModel.selectedTone.collectAsStateWithLifecycle()
    val customContext by viewModel.customContext.collectAsStateWithLifecycle()
    val speechSpeed by viewModel.speechSpeed.collectAsStateWithLifecycle()
    val generationState by viewModel.generationState.collectAsStateWithLifecycle()
    val favoritesState by viewModel.favoritesState.collectAsStateWithLifecycle()
    val favoriteFilterCategory by viewModel.favoriteFilterCategory.collectAsStateWithLifecycle()
    val favoriteSearchQuery by viewModel.favoriteSearchQuery.collectAsStateWithLifecycle()
    val mishaCheers by viewModel.mishaCheers.collectAsStateWithLifecycle()
    val speakingId by speechManager.speakingId.collectAsStateWithLifecycle()

    val savedTexts = remember(favoritesState) {
        when (val state = favoritesState) {
            is FavoritesUiState.Success -> state.items.map { it.text.trim() }.toSet()
            else -> emptySet()
        }
    }

    val copiedToast = stringResource(R.string.toast_copied)

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun copyToClipboard(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("pickup_line", text))
        scope.launch {
            snackbarHostState.showSnackbar(copiedToast)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(
                                when (currentTab) {
                                    AppTab.GENERATE -> R.string.app_name
                                    AppTab.FAVORITES -> R.string.nav_favorites
                                    AppTab.SECRET -> R.string.nav_secret
                                }
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                speechManager.stop()
                                signOut(credentialManager = credentialManager, scope = scope)
                            },
                            modifier = Modifier.testTag("sign_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = stringResource(R.string.action_sign_out),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (currentTab != tab) {
                                        speechManager.stop()
                                        currentTab = tab
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (currentTab != tab) {
                                        speechManager.stop()
                                        currentTab = tab
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        AppTab.GENERATE -> GeneratorScreen(
                            selectedCategory = selectedCategory,
                            selectedTone = selectedTone,
                            customContext = customContext,
                            speechSpeed = speechSpeed,
                            generationState = generationState,
                            savedTexts = savedTexts,
                            speakingId = speakingId,
                            onSelectCategory = viewModel::selectCategory,
                            onSelectTone = viewModel::selectTone,
                            onCustomContextChange = viewModel::updateCustomContext,
                            onSelectSpeechSpeed = viewModel::selectSpeechSpeed,
                            onGenerate = viewModel::generateLines,
                            onSpeak = { id, text -> speechManager.toggleSpeak(id, text, speechSpeed.rate) },
                            onCopy = ::copyToClipboard,
                            onSaveFavorite = viewModel::saveFavorite,
                        )

                        AppTab.FAVORITES -> FavoritesScreen(
                            favoritesState = favoritesState,
                            selectedCategory = favoriteFilterCategory,
                            searchQuery = favoriteSearchQuery,
                            speakingId = speakingId,
                            onSelectCategory = viewModel::selectFavoriteFilter,
                            onSearchQueryChange = viewModel::updateFavoriteSearch,
                            onSpeak = { id, text -> speechManager.toggleSpeak(id, text, speechSpeed.rate) },
                            onCopy = ::copyToClipboard,
                            onUpdateFavorite = viewModel::updateFavorite,
                            onDeleteFavorite = viewModel::deleteFavorite,
                            onGoToGenerator = { currentTab = AppTab.GENERATE },
                        )

                        AppTab.SECRET -> SecretMishaScreen(
                            cheerCount = mishaCheers,
                            speakingId = speakingId,
                            onSpeak = { id, text -> speechManager.toggleSpeak(id, text, speechSpeed.rate) },
                            onCopy = ::copyToClipboard,
                            onCheer = viewModel::cheerForMisha,
                        )
                    }
                }
            }
        }
    }
}
