package com.max.agent.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.max.agent.core.MaxSystem
import com.nexa.sdk.NexaSdk

class MainActivity : ComponentActivity() {

    private lateinit var max: MaxSystem

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        NexaSdk.getInstance().init(this)

        max = MaxSystem.getInstance(this)
        max.initialize()

        setContent {
            MaxTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MaxApp(max = max)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::max.isInitialized) {
            max.shutdown()
        }
    }
}
