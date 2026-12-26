package io.github.mideyy7.culprit.sample

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.mideyy7.culprit.CulpritRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatDeviceScenarios {
    @get:Rule val culprit = CulpritRule()

    @Test
    fun sendingAMessage() = culprit.scenario("chat_send") {
        val state = ChatState(List(6) { "Message $it" })
        setContent { ChatScreen(state) }
        measure {
            onNodeWithTag("input").performTextInput("hello")
            onNodeWithTag("send").performClick()
        }
    }

    @Test
    fun typingADraft() = culprit.scenario("chat_type") {
        val state = ChatState(List(6) { "Message $it" })
        setContent { ChatScreen(state) }
        measure {
            "hello".forEach { letter ->
                onNodeWithTag("input").performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }
}
