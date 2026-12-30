package com.example.skillarcade.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.example.skillarcade.domain.model.Course
import com.example.skillarcade.domain.model.Difficulty
import com.example.skillarcade.domain.model.Lesson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CourseProgressViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test(expected = IllegalStateException::class)
    fun `throws IllegalStateException when courseId argument is missing`() {
        CourseProgressViewModel(
            savedStateHandle = SavedStateHandle(),
            repository = FakeSkillArcadeRepository()
        )
    }

    @Test
    fun `emits course and lessons sorted by orderIndex`() = runTest {
        val course = Course(
            id = "course_1",
            title = "Kotlin Mastery",
            description = "Deep dive",
            category = "MOBILE",
            totalLessons = 3,
            completedLessons = 1,
            xpReward = 300,
            difficulty = Difficulty.MEDIUM
        )
        val unsortedLessons = listOf(
            Lesson("l3", "course_1", "Third", "", 15, orderIndex = 2, isCompleted = false, xpReward = 100),
            Lesson("l1", "course_1", "First", "", 10, orderIndex = 0, isCompleted = true, xpReward = 100),
            Lesson("l2", "course_1", "Second", "", 12, orderIndex = 1, isCompleted = false, xpReward = 100),
            Lesson("other", "course_2", "Other Course", "", 10, orderIndex = 0)
        )
        val repository = FakeSkillArcadeRepository(courses = listOf(course), lessons = unsortedLessons)
        val viewModel = CourseProgressViewModel(
            savedStateHandle = SavedStateHandle(mapOf("courseId" to "course_1")),
            repository = repository
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(course, state.course)
        assertEquals(listOf("l1", "l2", "l3"), state.lessons.map { it.id })
    }

    @Test
    fun `emits null course and empty lessons when courseId is not found`() = runTest {
        val repository = FakeSkillArcadeRepository()
        val viewModel = CourseProgressViewModel(
            savedStateHandle = SavedStateHandle(mapOf("courseId" to "missing")),
            repository = repository
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.course)
        assertEquals(emptyList<Lesson>(), state.lessons)
    }
}
