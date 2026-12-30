package com.example.skillarcade.data.repository

import androidx.room.withTransaction
import com.example.skillarcade.data.local.SkillArcadeDatabase
import com.example.skillarcade.data.local.dao.CourseDao
import com.example.skillarcade.data.local.dao.GoalDao
import com.example.skillarcade.data.local.dao.LessonDao
import com.example.skillarcade.data.local.dao.TrophyDao
import com.example.skillarcade.data.local.dao.UserProgressDao
import com.example.skillarcade.data.local.entities.CourseEntity
import com.example.skillarcade.data.local.entities.GoalEntity
import com.example.skillarcade.data.local.entities.LessonEntity
import com.example.skillarcade.data.local.entities.TrophyEntity
import com.example.skillarcade.data.local.toDomain
import com.example.skillarcade.data.local.toEntity
import com.example.skillarcade.domain.model.Course
import com.example.skillarcade.domain.model.Goal
import com.example.skillarcade.domain.model.Lesson
import com.example.skillarcade.domain.model.Trophy
import com.example.skillarcade.domain.model.UserProgress
import com.example.skillarcade.domain.repository.SkillArcadeRepository
import com.example.skillarcade.domain.usecase.GoalEvaluator
import com.example.skillarcade.domain.usecase.ProgressCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class SkillArcadeRepositoryImpl internal constructor(
    private val courseDao: CourseDao,
    private val lessonDao: LessonDao,
    private val goalDao: GoalDao,
    private val trophyDao: TrophyDao,
    private val userProgressDao: UserProgressDao,
    private val goalEvaluator: GoalEvaluator = GoalEvaluator(),
    private val progressCalculator: ProgressCalculator = ProgressCalculator(),
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) : SkillArcadeRepository {

    @Inject
    constructor(
        db: SkillArcadeDatabase,
        courseDao: CourseDao,
        lessonDao: LessonDao,
        goalDao: GoalDao,
        trophyDao: TrophyDao,
        userProgressDao: UserProgressDao
    ) : this(
        courseDao = courseDao,
        lessonDao = lessonDao,
        goalDao = goalDao,
        trophyDao = trophyDao,
        userProgressDao = userProgressDao,
        goalEvaluator = GoalEvaluator(),
        progressCalculator = ProgressCalculator(),
        transactionRunner = { block -> db.withTransaction { block() } }
    )

    override fun getCourses(): Flow<List<Course>> =
        courseDao.getAll().map { it.map(CourseEntity::toDomain) }

    override fun getCourse(courseId: String): Flow<Course?> =
        courseDao.getById(courseId).map { it?.toDomain() }

    override fun getLessons(courseId: String): Flow<List<Lesson>> =
        lessonDao.getByCourse(courseId).map { it.map(LessonEntity::toDomain) }

    override fun getLesson(lessonId: String): Flow<Lesson?> =
        lessonDao.getById(lessonId).map { it?.toDomain() }

    override fun getGoals(): Flow<List<Goal>> =
        goalDao.getAll().map { it.map(GoalEntity::toDomain) }

    override fun getTrophies(): Flow<List<Trophy>> =
        trophyDao.getAll().map { it.map(TrophyEntity::toDomain) }

    override fun getUserProgress(): Flow<UserProgress> =
        userProgressDao.getById(UserProgress.SINGLE_USER_ID)
            .map { it?.toDomain() ?: UserProgress() }

    override suspend fun completeLesson(lessonId: String) {
        transactionRunner {
            val lesson = lessonDao.getById(lessonId).first() ?: return@transactionRunner
            if (lesson.isCompleted) return@transactionRunner // idempotency guard

            val now = clock()
            val existingProgress = userProgressDao.getById(UserProgress.SINGLE_USER_ID).first()
                ?.toDomain()
                ?: UserProgress().also { userProgressDao.insert(it.toEntity()) }

            val updatedStreak = progressCalculator.calculateStreak(
                currentStreak = existingProgress.streak,
                lastActiveDate = existingProgress.lastActiveDate,
                now = now
            )

            lessonDao.markCompleted(lessonId)
            courseDao.incrementCompleted(lesson.courseId)
            userProgressDao.incrementLessonsCompleted(UserProgress.SINGLE_USER_ID)
            if (updatedStreak != existingProgress.streak) {
                userProgressDao.updateStreak(UserProgress.SINGLE_USER_ID, updatedStreak)
            }
            userProgressDao.addXp(UserProgress.SINGLE_USER_ID, lesson.xpReward, now)

            val course = courseDao.getById(lesson.courseId).first()
            if (course != null && course.totalLessons > 0 && course.completedLessons == course.totalLessons) {
                userProgressDao.incrementCoursesCompleted(UserProgress.SINGLE_USER_ID)
            }

            evaluateAndPersistGoals(now)
            unlockEligibleTrophies()
        }
    }

    private suspend fun evaluateAndPersistGoals(now: Long) {
        while (true) {
            val progress = userProgressDao.getById(UserProgress.SINGLE_USER_ID).first()
                ?.toDomain() ?: UserProgress()
            val currentGoals = goalDao.getAll().first().map(GoalEntity::toDomain)
            val evaluatedGoals = goalEvaluator.evaluateGoals(currentGoals, progress)

            var bonusXp = 0
            currentGoals.zip(evaluatedGoals).forEach { (previous, evaluated) ->
                if (evaluated.currentValue != previous.currentValue ||
                    evaluated.isCompleted != previous.isCompleted
                ) {
                    goalDao.updateProgress(evaluated.id, evaluated.currentValue)
                }
                if (evaluated.isCompleted && !previous.isCompleted) {
                    goalDao.markCompleted(evaluated.id)
                    if (evaluated.xpReward > 0) {
                        bonusXp += evaluated.xpReward
                    }
                }
            }

            if (bonusXp > 0) {
                userProgressDao.addXp(UserProgress.SINGLE_USER_ID, bonusXp, now)
            } else {
                break
            }
        }
    }

    private suspend fun unlockEligibleTrophies() {
        val progress = userProgressDao.getById(UserProgress.SINGLE_USER_ID).first()
            ?.toDomain() ?: UserProgress()
        val trophies = trophyDao.getAll().first().map(TrophyEntity::toDomain)
        val totalCourses = courseDao.countCourses()

        trophies.forEach { trophy ->
            if (!trophy.isUnlocked && isTrophyEligible(trophy.id, progress, totalCourses)) {
                unlockTrophy(trophy.id)
            }
        }
    }

    private fun isTrophyEligible(
        trophyId: String,
        progress: UserProgress,
        totalCourses: Int
    ): Boolean = when (trophyId) {
        TROPHY_FIRST_LESSON -> progress.lessonsCompleted >= 1
        TROPHY_FIRST_COURSE -> progress.coursesCompleted >= 1
        TROPHY_STREAK_3 -> progress.streak >= 3
        TROPHY_STREAK_7 -> progress.streak >= 7
        TROPHY_XP_500 -> progress.totalXp >= 500
        TROPHY_ALL_COURSES -> totalCourses > 0 && progress.coursesCompleted >= totalCourses
        TROPHY_LEVEL_10 -> progress.level >= 10
        TROPHY_STREAK_30 -> progress.streak >= 30
        else -> false
    }

    override suspend fun updateGoalProgress(goalId: String, value: Int) {
        goalDao.updateProgress(goalId, value)
    }

    override suspend fun unlockTrophy(trophyId: String) {
        trophyDao.unlock(trophyId, clock())
    }

    override suspend fun addXp(amount: Int) {
        userProgressDao.addXp(UserProgress.SINGLE_USER_ID, amount, clock())
    }

    companion object {
        const val TROPHY_FIRST_LESSON = "trophy_first_lesson"
        const val TROPHY_FIRST_COURSE = "trophy_first_course"
        const val TROPHY_STREAK_3 = "trophy_streak_3"
        const val TROPHY_STREAK_7 = "trophy_streak_7"
        const val TROPHY_XP_500 = "trophy_xp_500"
        const val TROPHY_ALL_COURSES = "trophy_all_courses"
        const val TROPHY_LEVEL_10 = "trophy_level_10"
        const val TROPHY_STREAK_30 = "trophy_streak_30"
    }
}
