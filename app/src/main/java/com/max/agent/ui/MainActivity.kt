package com.max.agent.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.font.FontFamily
import androidx.compose.ui.graphics.font.FontFamily.Monospace
import androidx.compose.ui.graphics.size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.max.agent.core.MaxSystem
import com.nexa.sdk.NexaSdk

class MainActivity : ComponentActivity() {

    private lateinit var max: MaxSystem

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        var startupError: String? = null
        try {
            NexaSdk.getInstance().init(this)
            max = MaxSystem.getInstance(this)
            max.initialize()
        } catch (e: Throwable) {
            startupError = "STARTUP CRASH\n${e.javaClass.simpleName}: ${e.message}\n\n${e.stackTraceToString().take(800)}"
            try { filesDir.resolve("crash.log").writeText(startupError) } catch (_: Exception) {}
        }

        setContent {
            MaxTheme {
                if (startupError != null) {
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .background(Color.Black)
                            .padding(24.dp),
                        contentAlignment = Alignment.TopStart
                    ) {
                        Text(
                            text = startupError!!,
                            color = Color.Red,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                } else {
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
