package io.github.mideyy7.culprit.sample

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

data class Message(val id: Int, val text: String)

class ChatState(initial: List<String>) {
    val messages = mutableStateListOf<Message>().apply {
        addAll(initial.mapIndexed { index, text -> Message(index, text) })
    }
    var draft by mutableStateOf("")

    fun send() {
        messages.add(0, Message(messages.size, draft))
        draft = ""
    }
}

@Composable
fun ChatScreen(state: ChatState) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ChatHeader("Friday plans")
        LazyColumn(Modifier.weight(1f)) {
            items(state.messages, key = { it.id }) { message ->
                MessageRow(message, state.draft)
            }
        }
        ChatInput(state)
    }
}

@Composable
fun ChatHeader(title: String) {
    Text(title, Modifier.padding(bottom = 8.dp))
}

@Composable
fun MessageRow(message: Message, draft: String) {
    Text(if (draft == message.text) "Sent" else message.text, Modifier.fillMaxWidth().padding(vertical = 8.dp))
}

@Composable
fun ChatInput(state: ChatState) {
    Row {
        TextField(
            value = state.draft,
            onValueChange = { state.draft = it },
            modifier = Modifier.weight(1f).testTag("input"),
        )
        Button(onClick = state::send, modifier = Modifier.testTag("send")) { Text("Send") }
    }
}
