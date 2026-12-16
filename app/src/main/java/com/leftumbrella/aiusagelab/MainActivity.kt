package com.leftumbrella.aiusagelab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.leftumbrella.aiusagelab.accounts.FRESHNESS_MS
import com.leftumbrella.aiusagelab.ui.Overview
import com.leftumbrella.aiusagelab.ui.UsageTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as UsageApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = app.accounts
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    app.scope.launch { repository.refreshAll(staleOnly = true) }.join()
                    delay(FRESHNESS_MS)
                }
            }
        }
        setContent {
            val dashboard by repository.state.collectAsStateWithLifecycle()
            UsageTheme {
                Overview(
                    dashboard = dashboard,
                    refresh = { id ->
                        app.scope.launch {
                            if (id == null) repository.refreshAll() else repository.refresh(id)
                        }
                    },
                    save = { id, name, input ->
                        val saved = repository.save(id, name, input?.session, input?.report)
                        if (saved != null && input != null && input.report == null) {
                            app.scope.launch { repository.refresh(saved) }
                        }
                        saved != null
                    },
                    delete = repository::delete,
                )
            }
        }
    }
}
