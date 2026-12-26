package com.devclaw.dashboard.culprit

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.devclaw.dashboard.data.AppContainer
import com.devclaw.dashboard.data.FakeDashboardRepository
import com.devclaw.dashboard.data.remote.RunStreamEvent
import com.devclaw.dashboard.data.remote.dto.AgentAssignment
import com.devclaw.dashboard.data.remote.dto.ArchitecturePlan
import com.devclaw.dashboard.data.remote.dto.GitHubRepo
import com.devclaw.dashboard.data.remote.dto.RunEvent
import com.devclaw.dashboard.data.remote.dto.RunsResponse
import com.devclaw.dashboard.data.remote.dto.TaskRunSummary
import com.devclaw.dashboard.ui.LocalAppContainer
import com.devclaw.dashboard.ui.components.AgentTerminal
import com.devclaw.dashboard.ui.components.PlanCard
import com.devclaw.dashboard.ui.screens.NewTaskScreen
import com.devclaw.dashboard.ui.screens.NewTaskViewModel
import com.devclaw.dashboard.ui.screens.RepositoriesScreen
import com.devclaw.dashboard.ui.screens.RepositoriesViewModel
import com.devclaw.dashboard.ui.screens.RunsScreen
import com.devclaw.dashboard.ui.screens.RunsViewModel
import io.github.mideyy7.culprit.CulpritRule
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DevCoreScenarios {
    @get:Rule val culprit = CulpritRule()

    private val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun filteringRuns() = culprit.scenario("runs_filter") {
        val owner = ownerOf { RunsViewModel(repository()) }
        setContent { Screen(owner) { RunsScreen(onNewTask = {}, onOpenRun = {}) } }
        measure {
            onNodeWithText("completed", substring = true).performClick()
            waitForIdle()
            onNodeWithText("All (", substring = true).performClick()
        }
    }

    @Test
    fun scrollingRuns() = culprit.scenario("runs_scroll") {
        val owner = ownerOf { RunsViewModel(repository()) }
        setContent { Screen(owner) { RunsScreen(onNewTask = {}, onOpenRun = {}) } }
        measure {
            listOf(4, 8, 12).forEach { index ->
                onNode(hasScrollToIndexAction()).performScrollToIndex(index)
                waitForIdle()
            }
        }
    }

    @Test
    fun describingATask() = culprit.scenario("new_task_typing") {
        val owner = ownerOf { NewTaskViewModel(repository()) }
        setContent { Screen(owner) { NewTaskScreen(linkedRepo = "acme/app", onSubmitted = {}, onLinkRepo = {}) } }
        measure {
            "Login".forEach { letter ->
                onNode(hasSetTextAction()).performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }

    @Test
    fun searchingRepositories() = culprit.scenario("repos_search") {
        val owner = ownerOf { RepositoriesViewModel(repository()) {} }
        setContent { Screen(owner) { RepositoriesScreen(onRepoLinked = {}) } }
        measure {
            "app".forEach { letter ->
                onNode(hasSetTextAction()).performTextInput(letter.toString())
                waitForIdle()
            }
        }
    }

    @Test
    fun receivingEvents() = culprit.scenario("terminal_events") {
        val events = MutableSharedFlow<RunStreamEvent>(extraBufferCapacity = 64)
        setContent {
            AgentTerminal(
                runId = "run-1",
                status = "generating",
                branchName = "feature/login",
                prUrl = null,
                connect = { events },
                onStatusChange = {},
            )
        }
        measure {
            runOnIdle { events.tryEmit(RunStreamEvent.Connected) }
            repeat(5) { index ->
                runOnIdle { events.tryEmit(RunStreamEvent.Message(event(index))) }
                waitForIdle()
            }
        }
    }

    @Test
    fun refiningAPlan() = culprit.scenario("plan_refine") {
        setContent {
            PlanCard(
                plan = PLAN,
                onApprove = { Result.success(Unit) },
                onReject = { Result.success(Unit) },
                onRefine = { Result.success(Unit) },
            )
        }
        measure {
            onNodeWithText("Refine", substring = true).performClick()
            waitForIdle()
            "Add".forEach { letter ->
                onNode(hasSetTextAction()).performTextInput(letter.toString())
                waitForIdle()
            }
            onNodeWithText("Submit").performClick()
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

    /** The screens look up their own view model, so put one with a fake repository where they look. */
    private inline fun <reified T : ViewModel> ownerOf(crossinline create: () -> T): ViewModelStoreOwner {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        ViewModelProvider(owner, viewModelFactory { initializer { create() } })[T::class.java]
        return owner
    }

    private fun repository() = FakeDashboardRepository().apply {
        runsResult = Result.success(RunsResponse(runs = RUNS, total = RUNS.size))
        repos = Result.success(REPOS)
    }

    private companion object {
        const val CREATED = "2026-01-05T09:30:00Z"

        val RUNS = List(16) { index ->
            TaskRunSummary(
                id = "run-$index",
                userId = "user-1",
                repo = "acme/app",
                description = "Task number $index",
                status = if (index % 2 == 0) "completed" else "generating",
                channel = "web",
                createdAt = CREATED,
            )
        }

        val REPOS = List(8) { index ->
            GitHubRepo(
                fullName = if (index % 2 == 0) "acme/app-$index" else "acme/site-$index",
                name = "repo-$index",
                owner = "acme",
                private = false,
                defaultBranch = "main",
                updatedAt = CREATED,
            )
        }

        val PLAN = ArchitecturePlan(
            planId = "plan-1",
            requestId = "request-1",
            summary = "Add a login screen",
            affectedFiles = listOf("Login.kt", "Session.kt"),
            agentAssignments = listOf(AgentAssignment("frontend", "generator", "reviewer")),
            riskFlags = listOf("Handles passwords"),
            status = "pending_approval",
        )

        val STAGES = listOf("intake", "planning", "approved", "generating", "reviewing")

        fun event(index: Int) = RunEvent(
            id = "event-$index",
            runId = "run-1",
            stage = STAGES[index],
            eventType = "log",
            message = "Step $index",
            createdAt = CREATED,
        )
    }
}
