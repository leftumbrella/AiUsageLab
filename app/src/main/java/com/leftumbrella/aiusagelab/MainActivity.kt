package com.leftumbrella.aiusagelab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.leftumbrella.aiusagelab.ui.Overview
import com.leftumbrella.aiusagelab.ui.UsageTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as UsageApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dashboard by app.accounts.state.collectAsStateWithLifecycle()
            UsageTheme {
                Overview(
                    dashboard = dashboard,
                    refresh = { id ->
                        app.scope.launch {
                            if (id == null) app.accounts.refreshAll() else app.accounts.refresh(id)
                        }
                    },
                    save = { id, name, session ->
                        val saved = app.accounts.save(id, name, session)
                        if (saved != null && session != null) app.scope.launch { app.accounts.refresh(saved) }
                        saved != null
                    },
                    delete = app.accounts::delete,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.scope.launch { app.accounts.refreshAll(staleOnly = true) }
    }
}
