package com.example.khedut_saathi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.khedut_saathi.ui.AppRoot
import com.example.khedut_saathi.ui.theme.Khedut_SaathiTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Khedut_SaathiTheme { AppRoot(vm) } }
    }

    /** Frees the SLM under memory pressure (FR-005); it reloads on the next question. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        vm.onTrimMemory(level)
    }
}
