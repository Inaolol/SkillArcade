package com.example.skillarcade.ui.viewmodel

import com.example.skillarcade.domain.model.Goal
import com.example.skillarcade.domain.model.GoalType
import com.example.skillarcade.domain.model.UserProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoalsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `emits goals and user progress and reacts to goal updates`() = runTest {
        val initialGoals = listOf(
            Goal(
                id = "goal_first_lesson",
                title = "First Step",
                description = "Complete your first lesson.",
                targetValue = 1,
                currentValue = 0,
                xpReward = 50,
                isCompleted = false,
                goalType = GoalType.LESSONS_COMPLETED
            ),
            Goal(
                id = "goal_xp_500",
                title = "XP Grinder",
                description = "Earn 500 XP total.",
                targetValue = 500,
                currentValue = 100,
                xpReward = 75,
                isCompleted = false,
                goalType = GoalType.XP_EARNED
            )
        )
        val initialProgress = UserProgress(totalXp = 100, level = 2, streak = 4)
        val repository = FakeSkillArcadeRepository(goals = initialGoals, userProgress = initialProgress)
        val viewModel = GoalsViewModel(repository)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        assertEquals(initialGoals, viewModel.uiState.value.goals)
        assertEquals(initialProgress, viewModel.uiState.value.userProgress)

        repository.updateGoalProgress("goal_first_lesson", 1)
        repository.addXp(150)

        val updatedState = viewModel.uiState.value
        assertTrue(updatedState.goals.first { it.id == "goal_first_lesson" }.isCompleted)
        assertEquals(250, updatedState.userProgress?.totalXp)
        assertEquals(3, updatedState.userProgress?.level)
    }
}
