package com.example.skillarcade.ui.viewmodel

import com.example.skillarcade.domain.model.Rarity
import com.example.skillarcade.domain.model.Trophy
import com.example.skillarcade.domain.model.UserProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrophyRoomViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `emits trophies and user progress and reacts when a trophy unlocks`() = runTest {
        val initialTrophies = listOf(
            Trophy(
                id = "trophy_first_lesson",
                title = "Eager Learner",
                description = "Completed your very first lesson.",
                iconKey = "star",
                isUnlocked = false,
                unlockedAt = null,
                rarity = Rarity.COMMON
            ),
            Trophy(
                id = "trophy_xp_500",
                title = "XP Collector",
                description = "Earned 500 XP.",
                iconKey = "bolt",
                isUnlocked = false,
                unlockedAt = null,
                rarity = Rarity.RARE
            )
        )
        val initialProgress = UserProgress(totalXp = 50, level = 1, lessonsCompleted = 0)
        val repository = FakeSkillArcadeRepository(trophies = initialTrophies, userProgress = initialProgress)
        val viewModel = TrophyRoomViewModel(repository)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        assertEquals(initialTrophies, viewModel.uiState.value.trophies)
        assertEquals(initialProgress, viewModel.uiState.value.userProgress)
        assertFalse(viewModel.uiState.value.trophies.first().isUnlocked)

        repository.unlockTrophy("trophy_first_lesson")
        repository.addXp(100)

        val updatedState = viewModel.uiState.value
        assertTrue(updatedState.trophies.first { it.id == "trophy_first_lesson" }.isUnlocked)
        assertFalse(updatedState.trophies.first { it.id == "trophy_xp_500" }.isUnlocked)
        assertEquals(150, updatedState.userProgress?.totalXp)
        assertEquals(2, updatedState.userProgress?.level)
    }
}
