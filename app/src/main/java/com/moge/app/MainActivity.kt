package com.moge.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.moge.app.data.figure.StoredFigureResolver
import com.moge.app.data.prefs.SettingsRepository
import com.moge.app.ui.MogeNavHost
import com.moge.app.data.document.DocumentShareImporter
import com.moge.app.ui.Routes
import com.moge.app.ui.markdown.LocalFigurePathResolver
import com.moge.app.ui.theme.setThemedContent
import com.moge.app.ui.share.SharedImagesViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.widget.Toast

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val sharedRoutes = MutableStateFlow<List<String>>(emptyList())
    private val shareMutex = Mutex()
    private val sharedImages: SharedImagesViewModel by viewModels()

    @Inject lateinit var documentImporter: DocumentShareImporter

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var figureResolver: StoredFigureResolver

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedRoutes.value = savedInstanceState?.getStringArrayList("sharedDocumentRoutes").orEmpty()
        if (savedInstanceState?.getBoolean("sharedDocumentHandled") != true) handleIncomingShare(intent)
        setThemedContent(settings) {
            CompositionLocalProvider(LocalFigurePathResolver provides figureResolver) {
                val routes by sharedRoutes.collectAsStateWithLifecycle()
                MogeNavHost(sharedRoute = routes.firstOrNull(),
                    onSharedCaptureConsumed = { sharedRoutes.value = sharedRoutes.value.drop(1) },
                    sharedImages = sharedImages)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShare(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("sharedDocumentRoutes", ArrayList(sharedRoutes.value))
        outState.putBoolean("sharedDocumentHandled", intent?.action == null)
        super.onSaveInstanceState(outState)
    }

    private fun handleIncomingShare(intent: Intent?) {
        val source = intent ?: return
        if (sharedImages.receive(source)) return
        if (DocumentShareImporter.documentUris(source).isEmpty()) return
        lifecycleScope.launch {
            shareMutex.withLock {
                try {
                    documentImporter.import(source)?.let { id -> sharedRoutes.value += Routes.solve(id) }
                    source.action = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Toast.makeText(this@MainActivity, error.message ?: "文档导入失败，请重新分享", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
