package com.example.skillarcade.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.example.skillarcade.domain.model.Lesson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LessonPlayerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `loads lesson from SavedStateHandle and marks completed when completeLesson is called`() = runTest {
        val lesson = Lesson(
            id = "lesson_1",
            courseId = "course_1",
            title = "Lesson 1: Core Concepts",
            youtubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            durationMinutes = 20,
            orderIndex = 0,
            isCompleted = false,
            xpReward = 125
        )
        val repository = FakeSkillArcadeRepository(lessons = listOf(lesson))
        val viewModel = LessonPlayerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("lessonId" to "lesson_1")),
            repository = repository
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        val initialState = viewModel.uiState.value
        assertFalse(initialState.isLoading)
        assertEquals(lesson, initialState.lesson)
        assertFalse(initialState.isCompleted)

        viewModel.completeLesson()

        assertEquals(listOf("lesson_1"), repository.completedLessonIds)
        assertTrue(viewModel.uiState.value.isCompleted)
        assertTrue(viewModel.uiState.value.lesson?.isCompleted == true)
    }

    @Test
    fun `handles missing lessonId argument gracefully`() = runTest {
        val repository = FakeSkillArcadeRepository()
        val viewModel = LessonPlayerViewModel(
            savedStateHandle = SavedStateHandle(),
            repository = repository
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.lesson)
        assertFalse(state.isCompleted)
    }
}
