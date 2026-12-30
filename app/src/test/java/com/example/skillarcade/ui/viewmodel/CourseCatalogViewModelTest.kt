package com.example.skillarcade.ui.viewmodel

import com.example.skillarcade.domain.model.Course
import com.example.skillarcade.domain.model.Difficulty
import com.example.skillarcade.domain.model.UserProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CourseCatalogViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sampleCourses = listOf(
        Course(
            id = "c1",
            title = "Android Development",
            description = "Build mobile apps with Kotlin",
            category = "mobile",
            totalLessons = 4,
            completedLessons = 1,
            xpReward = 400,
            difficulty = Difficulty.HARD
        ),
        Course(
            id = "c2",
            title = "Figma Foundations",
            description = "Modern UI layout and color systems",
            category = "UI/UX",
            totalLessons = 4,
            completedLessons = 0,
            xpReward = 300,
            difficulty = Difficulty.EASY
        ),
        Course(
            id = "c3",
            title = "React App Builder",
            description = "Frontend hooks and search UX",
            category = "FRONTEND",
            totalLessons = 4,
            completedLessons = 0,
            xpReward = 500,
            difficulty = Difficulty.MEDIUM
        )
    )

    @Test
    fun `initial state exposes all courses, sorted uppercase categories, and user progress`() = runTest {
        val progress = UserProgress(totalXp = 250, level = 3, streak = 5)
        val repository = FakeSkillArcadeRepository(courses = sampleCourses, userProgress = progress)
        val viewModel = CourseCatalogViewModel(repository)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        val state = viewModel.uiState.value
        assertEquals(sampleCourses, state.courses)
        assertEquals(listOf("ALL", "FRONTEND", "MOBILE", "UI/UX"), state.categories)
        assertEquals("ALL", state.selectedCategory)
        assertEquals("", state.searchQuery)
        assertEquals(progress, state.userProgress)
    }

    @Test
    fun `filterByCategory filters case-insensitively and ALL restores full list`() = runTest {
        val repository = FakeSkillArcadeRepository(courses = sampleCourses)
        val viewModel = CourseCatalogViewModel(repository)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        viewModel.filterByCategory("MOBILE")
        assertEquals(listOf("c1"), viewModel.uiState.value.courses.map { it.id })
        assertEquals("MOBILE", viewModel.uiState.value.selectedCategory)

        viewModel.filterByCategory("ALL")
        assertEquals(3, viewModel.uiState.value.courses.size)
    }

    @Test
    fun `onSearchQueryChanged matches title or description and combines with category filter`() = runTest {
        val repository = FakeSkillArcadeRepository(courses = sampleCourses)
        val viewModel = CourseCatalogViewModel(repository)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }

        // Matches description of c1 ("Build mobile apps with Kotlin")
        viewModel.onSearchQueryChanged("kotlin")
        assertEquals(listOf("c1"), viewModel.uiState.value.courses.map { it.id })
        assertEquals("kotlin", viewModel.uiState.value.searchQuery)

        // Matches description of c2 ("Modern UI layout and color systems")
        viewModel.onSearchQueryChanged("layout")
        assertEquals(listOf("c2"), viewModel.uiState.value.courses.map { it.id })

        // Category + search intersection yields empty when category does not match search result
        viewModel.filterByCategory("FRONTEND")
        assertEquals(emptyList<Course>(), viewModel.uiState.value.courses)

        // Clearing search returns category matches
        viewModel.onSearchQueryChanged("   ")
        assertEquals(listOf("c3"), viewModel.uiState.value.courses.map { it.id })
    }
}
