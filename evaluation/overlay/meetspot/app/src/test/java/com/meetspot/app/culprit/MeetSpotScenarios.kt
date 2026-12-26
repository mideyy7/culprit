package com.meetspot.app.culprit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meetspot.app.data.AppContainer
import com.meetspot.app.data.FakeLocationHelper
import com.meetspot.app.data.model.MeetingRoom
import com.meetspot.app.data.model.Participant
import com.meetspot.app.data.remote.dto.Journey
import com.meetspot.app.data.remote.dto.PlaceRecommendation
import com.meetspot.app.data.remote.dto.RecommendResponse
import com.meetspot.app.data.remote.dto.Weather
import com.meetspot.app.data.repository.FakeAuthRepository
import com.meetspot.app.data.repository.FakeGroupRoomRepository
import com.meetspot.app.data.repository.FakeProfileRepository
import com.meetspot.app.data.repository.FakeRecommendRepository
import com.meetspot.app.ui.LocalAppContainer
import com.meetspot.app.ui.components.ResultsPanel
import com.meetspot.app.ui.screens.FindScreen
import com.meetspot.app.ui.screens.FindViewModel
import com.meetspot.app.ui.screens.RoomScreen
import com.meetspot.app.ui.screens.RoomViewModel
import io.github.mideyy7.culprit.CulpritRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class MeetSpotScenarios {
    @get:Rule val culprit = CulpritRule()

    // The real container starts Firebase, which the screens under test never reach.
    private val container = mock(AppContainer::class.java).also {
        `when`(it.authRepository).thenReturn(FakeAuthRepository())
    }

    @Test
    fun enteringAStartingPoint() = culprit.scenario("find_typing") {
        val owner = ownerOf { FindViewModel(FakeRecommendRepository(), FakeLocationHelper()) }
        setContent { Screen(owner) { FindScreen() } }
        measure {
            "UCL".forEach { letter ->
                onNode(hasSetTextAction() and hasText("A · Your", substring = true)).performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }

    @Test
    fun choosingAJourneyLimit() = culprit.scenario("find_minutes") {
        val owner = ownerOf { FindViewModel(FakeRecommendRepository(), FakeLocationHelper()) }
        setContent { Screen(owner) { FindScreen() } }
        measure {
            listOf("45m", "60m", "20m").forEach { limit ->
                onNodeWithText(limit).performScrollTo().performClick()
                waitForIdle()
            }
        }
    }

    @Test
    fun joiningARoom() = culprit.scenario("room_typing") {
        val rooms = FakeGroupRoomRepository().apply { roomFlow.value = Result.success(ROOM) }
        val owner = ownerOf {
            RoomViewModel("room-1", rooms, FakeRecommendRepository(), FakeProfileRepository(), FakeLocationHelper()) { null }
        }
        setContent { Screen(owner) { RoomScreen("room-1") } }
        measure {
            "Ada".forEach { letter ->
                onNode(hasSetTextAction() and hasText("Your name", substring = true)).performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }

    @Test
    fun receivingNewResults() = culprit.scenario("results_update") {
        var results by mutableStateOf(RESULTS)
        val names = listOf("Ada", "Bola")
        setContent { ResultsPanel(results, names) }
        measure {
            listOf(18.0, 21.0).forEach { temperature ->
                runOnIdle { results = results.copy(weather = results.weather!!.copy(temperatureC = temperature)) }
                waitForIdle()
            }
        }
    }

    @Composable
    private fun Screen(owner: ViewModelStoreOwner, content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalAppContainer provides container,
            content = content,
        )
    }

    private inline fun <reified T : ViewModel> ownerOf(crossinline create: () -> T): ViewModelStoreOwner {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        ViewModelProvider(owner, viewModelFactory { initializer { create() } })[T::class.java]
        return owner
    }

    private companion object {
        val ROOM = MeetingRoom(
            id = "room-1",
            organizerUid = "user-1",
            organizerName = "Bola",
            meetingTime = "2026-01-05T18:00:00Z",
            travelMode = "TRANSIT",
            maxMinutes = 30,
            expectedParticipants = 3,
            participants = listOf(Participant("user-1", "Bola", "Camden", "Coffee")),
        )

        val RESULTS = RecommendResponse(
            weather = Weather(condition = "Cloudy", temperatureC = 15.0, advice = "Take a coat"),
            recommendations = List(4) { index ->
                PlaceRecommendation(
                    id = "place-$index",
                    name = "Cafe $index",
                    address = "$index High Street",
                    rating = 4.5,
                    ratingCount = 100,
                    journeys = listOf(Journey(20, 3.0), Journey(25, 4.0)),
                    longest = 25,
                    difference = 5,
                    score = 1.0,
                    explanation = "Fair for both",
                )
            },
        )
    }
}
