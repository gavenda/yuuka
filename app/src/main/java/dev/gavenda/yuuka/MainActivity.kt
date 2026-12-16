package dev.gavenda.yuuka

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.auth.AuthState
import dev.gavenda.yuuka.domain.ThemeMode
import dev.gavenda.yuuka.domain.ThemePreference
import dev.gavenda.yuuka.ui.YuukaApp
import dev.gavenda.yuuka.ui.auth.AuthScreen
import dev.gavenda.yuuka.ui.common.CatIcon
import dev.gavenda.yuuka.ui.common.catPattern
import dev.gavenda.yuuka.ui.theme.YuukaTheme
import org.koin.android.ext.android.getKoin

class MainActivity : ComponentActivity() {
    private val authManager: AuthManager by lazy { getKoin().get() }
    private val themePreference: ThemePreference by lazy { getKoin().get() }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val themeMode by themePreference.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.system -> isSystemInDarkTheme()
                ThemeMode.light -> false
                ThemeMode.dark -> true
            }

            YuukaTheme(darkTheme = darkTheme) {
                val authState by authManager.authState.collectAsStateWithLifecycle()
                val signingIn by authManager.signingIn.collectAsStateWithLifecycle()
                val authSnackbar = remember { SnackbarHostState() }
                LaunchedEffect(authManager) {
                    authManager.errors.collect { message -> authSnackbar.showSnackbar(message) }
                }

                // The XML theme follows the system, but the in-app theme mode can override it, so
                // without a Surface nothing paints the Compose scheme's background or sets a content
                // colour, and a forced dark scheme ends up as pale text on a light window.
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (authState) {
                            is AuthState.Loading -> {
                                val loadingLabel = stringResource(R.string.loading_ellipsis)
                                // The sign-in screen's print, so the wait before it and after it is the same place.
                                Box(modifier = Modifier.fillMaxSize().catPattern())
                                Icon(
                                    CatIcon,
                                    contentDescription = loadingLabel,
                                    modifier = Modifier.align(Alignment.Center).size(96.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }

                            is AuthState.Unauthenticated -> {
                                AuthScreen(onLogin = { authManager.login(this@MainActivity) }, signingIn = signingIn)
                                SnackbarHost(
                                    hostState = authSnackbar,
                                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                                )
                            }

                            is AuthState.Authenticated -> YuukaApp(onSignOut = { authManager.logout(this@MainActivity) })
                        }
                    }
                }
            }
        }
    }
}
