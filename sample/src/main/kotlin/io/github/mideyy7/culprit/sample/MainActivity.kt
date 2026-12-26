package io.github.mideyy7.culprit.sample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = ChatState(listOf("Hi", "Are you free on Friday?", "Yes, after four"))
        setContent { MaterialTheme { ChatScreen(state) } }
    }
}
