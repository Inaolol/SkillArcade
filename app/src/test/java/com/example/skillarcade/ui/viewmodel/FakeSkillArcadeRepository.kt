package com.example.skillarcade.ui.viewmodel

import com.example.skillarcade.domain.model.Course
import com.example.skillarcade.domain.model.Goal
import com.example.skillarcade.domain.model.Lesson
import com.example.skillarcade.domain.model.Trophy
import com.example.skillarcade.domain.model.UserProgress
import com.example.skillarcade.domain.repository.SkillArcadeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeSkillArcadeRepository(
    courses: List<Course> = emptyList(),
    lessons: List<Lesson> = emptyList(),
    goals: List<Goal> = emptyList(),
    trophies: List<Trophy> = emptyList(),
    userProgress: UserProgress = UserProgress()
) : SkillArcadeRepository {

    val coursesFlow = MutableStateFlow(courses)
    val lessonsFlow = MutableStateFlow(lessons)
    val goalsFlow = MutableStateFlow(goals)
    val trophiesFlow = MutableStateFlow(trophies)
    val userProgressFlow = MutableStateFlow(userProgress)

    val completedLessonIds = mutableListOf<String>()

    override fun getCourses(): Flow<List<Course>> = coursesFlow

    override fun getCourse(courseId: String): Flow<Course?> =
        coursesFlow.map { list -> list.find { it.id == courseId } }

    override fun getLessons(courseId: String): Flow<List<Lesson>> =
        lessonsFlow.map { list -> list.filter { it.courseId == courseId } }

    override fun getLesson(lessonId: String): Flow<Lesson?> =
        lessonsFlow.map { list -> list.find { it.id == lessonId } }

    override fun getGoals(): Flow<List<Goal>> = goalsFlow

    override fun getTrophies(): Flow<List<Trophy>> = trophiesFlow

    override fun getUserProgress(): Flow<UserProgress> = userProgressFlow

    override suspend fun completeLesson(lessonId: String) {
        completedLessonIds.add(lessonId)
        lessonsFlow.update { list ->
            list.map { lesson ->
                if (lesson.id == lessonId) lesson.copy(isCompleted = true) else lesson
            }
        }
    }

    override suspend fun updateGoalProgress(goalId: String, value: Int) {
        goalsFlow.update { list ->
            list.map { goal ->
                if (goal.id == goalId) {
                    goal.copy(currentValue = value, isCompleted = goal.isCompleted || value >= goal.targetValue)
                } else {
                    goal
                }
            }
        }
    }

    override suspend fun unlockTrophy(trophyId: String) {
        trophiesFlow.update { list ->
            list.map { trophy ->
                if (trophy.id == trophyId) trophy.copy(isUnlocked = true, unlockedAt = 1L) else trophy
            }
        }
    }

    override suspend fun addXp(amount: Int) {
        userProgressFlow.update { progress ->
            val newXp = progress.totalXp + amount
            progress.copy(totalXp = newXp, level = (newXp / 100) + 1)
        }
    }
}
