package com.example.compose.jetchat.culprit

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.compose.jetchat.conversation.ConversationContent
import com.example.compose.jetchat.conversation.ConversationTestTag
import com.example.compose.jetchat.conversation.ConversationUiState
import com.example.compose.jetchat.conversation.Message
import com.example.compose.jetchat.theme.JetchatTheme
import io.github.mideyy7.culprit.CulpritRule
import io.github.mideyy7.culprit.ScenarioScope
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JetchatScenarios {
    @get:Rule val culprit = CulpritRule()

    private fun ScenarioScope.showConversation() {
        val messages = List(20) { index ->
            Message(author = if (index % 3 == 0) "me" else "Ada", content = "Message $index", timestamp = "8:0${index % 10} PM")
        }
        val state = ConversationUiState("#composers", 42, messages)
        setContent {
            JetchatTheme(isDynamicColor = false) {
                ConversationContent(uiState = state, navigateToProfile = {})
            }
        }
    }

    @Test
    fun typing() = culprit.scenario("conversation_typing") {
        showConversation()
        measure {
            "Hello".forEach { letter ->
                onNode(hasSetTextAction()).performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }

    @Test
    fun sending() = culprit.scenario("conversation_send") {
        showConversation()
        measure {
            onNode(hasSetTextAction()).performTextInput("Hello")
            waitForIdle()
            onNodeWithText("Send").performClick()
        }
    }

    @Test
    fun scrolling() = culprit.scenario("conversation_scroll") {
        showConversation()
        measure {
            listOf(3, 6, 9, 0).forEach { index ->
                onNodeWithTag(ConversationTestTag).performScrollToIndex(index)
                waitForIdle()
            }
        }
    }

    @Test
    fun choosingEmoji() = culprit.scenario("conversation_emoji") {
        showConversation()
        measure {
            onNodeWithContentDescription("Show Emoji selector").performClick()
            waitForIdle()
            listOf("\ud83d\ude00", "\ud83d\ude01").forEach { emoji ->
                onNodeWithText(emoji).performClick()
                waitForIdle()
            }
        }
    }
}
