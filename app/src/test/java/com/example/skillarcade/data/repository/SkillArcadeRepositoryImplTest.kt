package com.example.skillarcade.data.repository

import com.example.skillarcade.data.local.dao.CourseDao
import com.example.skillarcade.data.local.dao.GoalDao
import com.example.skillarcade.data.local.dao.LessonDao
import com.example.skillarcade.data.local.dao.TrophyDao
import com.example.skillarcade.data.local.dao.UserProgressDao
import com.example.skillarcade.data.local.entities.CourseEntity
import com.example.skillarcade.data.local.entities.GoalEntity
import com.example.skillarcade.data.local.entities.LessonEntity
import com.example.skillarcade.data.local.entities.TrophyEntity
import com.example.skillarcade.data.local.entities.UserProgressEntity
import com.example.skillarcade.domain.model.GoalType
import com.example.skillarcade.domain.model.Rarity
import com.example.skillarcade.domain.model.UserProgress
import com.example.skillarcade.domain.usecase.ProgressCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SkillArcadeRepositoryImplTest {

    private lateinit var courseDao: FakeCourseDao
    private lateinit var lessonDao: FakeLessonDao
    private lateinit var goalDao: FakeGoalDao
    private lateinit var trophyDao: FakeTrophyDao
    private lateinit var userProgressDao: FakeUserProgressDao
    private lateinit var repository: SkillArcadeRepositoryImpl
    private val progressCalculator = ProgressCalculator()

    private var currentTimeMillis = DAY_1

    @Before
    fun setUp() {
        courseDao = FakeCourseDao()
        lessonDao = FakeLessonDao()
        goalDao = FakeGoalDao()
        trophyDao = FakeTrophyDao()
        userProgressDao = FakeUserProgressDao()
        currentTimeMillis = DAY_1

        repository = SkillArcadeRepositoryImpl(
            courseDao = courseDao,
            lessonDao = lessonDao,
            goalDao = goalDao,
            trophyDao = trophyDao,
            userProgressDao = userProgressDao,
            transactionRunner = { block -> block() },
            clock = { currentTimeMillis }
        )
    }

    @Test
    fun `completeLesson marks lesson completed, updates course, XP, level, and timestamp`() = runTest {
        seedBasicData(lessonXp = 125)

        repository.completeLesson("lesson_1")

        val lesson = repository.getLesson("lesson_1").first()!!
        val course = repository.getCourse("course_1").first()!!
        val progress = repository.getUserProgress().first()

        assertTrue(lesson.isCompleted)
        assertEquals(1, course.completedLessons)
        assertEquals(1, progress.lessonsCompleted)
        assertEquals(0, progress.coursesCompleted)
        assertEquals(125, progress.totalXp)
        assertEquals(progressCalculator.levelFromXp(125), progress.level)
        assertEquals(1, progress.streak)
        assertEquals(DAY_1, progress.lastActiveDate)
    }

    @Test
    fun `completeLesson is idempotent and does not double-award XP, goals, or trophies`() = runTest {
        seedBasicData(lessonXp = 125)
        goalDao.insertAll(
            listOf(
                makeGoalEntity(
                    id = "goal_first_lesson",
                    targetValue = 1,
                    xpReward = 50,
                    goalType = GoalType.LESSONS_COMPLETED
                )
            )
        )
        trophyDao.insertAll(
            listOf(makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_FIRST_LESSON))
        )

        repository.completeLesson("lesson_1")
        val firstTimestamp = currentTimeMillis

        currentTimeMillis = DAY_2
        repository.completeLesson("lesson_1")

        val course = repository.getCourse("course_1").first()!!
        val progress = repository.getUserProgress().first()
        val goal = repository.getGoals().first().single()
        val trophy = repository.getTrophies().first().single()

        assertEquals(1, course.completedLessons)
        assertEquals(1, progress.lessonsCompleted)
        assertEquals(175, progress.totalXp) // 125 lesson + 50 goal bonus, awarded once
        assertEquals(progressCalculator.levelFromXp(175), progress.level)
        assertEquals(firstTimestamp, progress.lastActiveDate)
        assertTrue(goal.isCompleted)
        assertEquals(1, goal.currentValue)
        assertTrue(trophy.isUnlocked)
        assertEquals(firstTimestamp, trophy.unlockedAt)
    }

    @Test
    fun `completeLesson ignores unknown lesson id`() = runTest {
        seedBasicData(lessonXp = 100)

        repository.completeLesson("does_not_exist")

        val progress = repository.getUserProgress().first()
        assertEquals(0, progress.lessonsCompleted)
        assertEquals(0, progress.totalXp)
    }

    @Test
    fun `completeLesson evaluates goals, awards bonus XP, and cascades XP goals`() = runTest {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 2)))
        lessonDao.insertAll(
            listOf(
                makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = 450),
                makeLessonEntity(id = "lesson_2", courseId = "course_1", orderIndex = 1, xpReward = 100)
            )
        )
        userProgressDao.insert(makeUserProgressEntity(totalXp = 0, level = 1, streak = 1, lastActiveDate = DAY_1))
        goalDao.insertAll(
            listOf(
                makeGoalEntity(
                    id = "goal_first_lesson",
                    targetValue = 1,
                    xpReward = 50,
                    goalType = GoalType.LESSONS_COMPLETED
                ),
                makeGoalEntity(
                    id = "goal_xp_500",
                    targetValue = 500,
                    xpReward = 75,
                    goalType = GoalType.XP_EARNED
                )
            )
        )
        trophyDao.insertAll(
            listOf(
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_FIRST_LESSON),
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_XP_500)
            )
        )

        repository.completeLesson("lesson_1")

        val progress = repository.getUserProgress().first()
        val goalsById = repository.getGoals().first().associateBy { it.id }
        val trophiesById = repository.getTrophies().first().associateBy { it.id }

        // 450 (lesson) + 50 (goal_first_lesson) => 500 XP => completes goal_xp_500 (+75 XP) => 575 XP
        assertEquals(575, progress.totalXp)
        assertEquals(progressCalculator.levelFromXp(575), progress.level)
        assertTrue(goalsById.getValue("goal_first_lesson").isCompleted)
        assertEquals(1, goalsById.getValue("goal_first_lesson").currentValue)
        assertTrue(goalsById.getValue("goal_xp_500").isCompleted)
        assertEquals(500, goalsById.getValue("goal_xp_500").currentValue)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_FIRST_LESSON).isUnlocked)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_XP_500).isUnlocked)

        // Completing a second lesson does NOT re-award already-completed goals
        repository.completeLesson("lesson_2")
        val updatedProgress = repository.getUserProgress().first()
        assertEquals(675, updatedProgress.totalXp)
    }

    @Test
    fun `completing final lesson of a course updates coursesCompleted, course goals, and course trophies`() = runTest {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 2)))
        lessonDao.insertAll(
            listOf(
                makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = 100),
                makeLessonEntity(id = "lesson_2", courseId = "course_1", orderIndex = 1, xpReward = 100)
            )
        )
        userProgressDao.insert(makeUserProgressEntity(streak = 1, lastActiveDate = DAY_1))
        goalDao.insertAll(
            listOf(
                makeGoalEntity(
                    id = "goal_first_course",
                    targetValue = 1,
                    xpReward = 150,
                    goalType = GoalType.COURSES_COMPLETED
                )
            )
        )
        trophyDao.insertAll(
            listOf(
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_FIRST_COURSE),
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_ALL_COURSES)
            )
        )

        repository.completeLesson("lesson_1")

        assertEquals(0, repository.getUserProgress().first().coursesCompleted)
        assertFalse(repository.getGoals().first().single().isCompleted)
        assertTrue(repository.getTrophies().first().none { it.isUnlocked })

        repository.completeLesson("lesson_2")

        val progress = repository.getUserProgress().first()
        val goal = repository.getGoals().first().single()
        val trophiesById = repository.getTrophies().first().associateBy { it.id }

        assertEquals(1, progress.coursesCompleted)
        assertEquals(350, progress.totalXp) // 100 + 100 + 150 course goal bonus
        assertTrue(goal.isCompleted)
        assertEquals(1, goal.currentValue)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_FIRST_COURSE).isUnlocked)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_ALL_COURSES).isUnlocked)
    }

    @Test
    fun `completeLesson updates streak across days and unlocks streak goals and trophies`() = runTest {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 3)))
        lessonDao.insertAll(
            listOf(
                makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = 50),
                makeLessonEntity(id = "lesson_2", courseId = "course_1", orderIndex = 1, xpReward = 50),
                makeLessonEntity(id = "lesson_3", courseId = "course_1", orderIndex = 2, xpReward = 50)
            )
        )
        userProgressDao.insert(makeUserProgressEntity(streak = 6, lastActiveDate = DAY_1))
        goalDao.insertAll(
            listOf(
                makeGoalEntity(
                    id = "goal_streak_7",
                    targetValue = 7,
                    xpReward = 100,
                    goalType = GoalType.STREAK_DAYS
                )
            )
        )
        trophyDao.insertAll(
            listOf(
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_STREAK_3),
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_STREAK_7),
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_STREAK_30)
            )
        )

        // Consecutive day increments streak 6 -> 7
        currentTimeMillis = DAY_2
        repository.completeLesson("lesson_1")

        var progress = repository.getUserProgress().first()
        var trophiesById = repository.getTrophies().first().associateBy { it.id }
        assertEquals(7, progress.streak)
        assertTrue(repository.getGoals().first().single().isCompleted)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_STREAK_3).isUnlocked)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_STREAK_7).isUnlocked)
        assertFalse(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_STREAK_30).isUnlocked)

        // Same day keeps streak at 7
        currentTimeMillis = DAY_2 + 3_600_000L
        repository.completeLesson("lesson_2")
        assertEquals(7, repository.getUserProgress().first().streak)

        // Multi-day gap resets streak to 1, while completed goal stays completed (ratchet)
        currentTimeMillis = DAY_5
        repository.completeLesson("lesson_3")
        progress = repository.getUserProgress().first()
        assertEquals(1, progress.streak)
        assertTrue(repository.getGoals().first().single().isCompleted)
    }

    @Test
    fun `completeLesson unlocks level 10 trophy when user reaches level 10`() = runTest {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 2)))
        lessonDao.insertAll(
            listOf(
                makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = 100)
            )
        )
        userProgressDao.insert(makeUserProgressEntity(totalXp = 850, level = 9, streak = 1, lastActiveDate = DAY_1))
        trophyDao.insertAll(
            listOf(
                makeTrophyEntity(id = SkillArcadeRepositoryImpl.TROPHY_LEVEL_10),
                makeTrophyEntity(id = "trophy_unknown_custom")
            )
        )

        repository.completeLesson("lesson_1")

        val progress = repository.getUserProgress().first()
        val trophiesById = repository.getTrophies().first().associateBy { it.id }

        assertEquals(950, progress.totalXp)
        assertEquals(10, progress.level)
        assertTrue(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_LEVEL_10).isUnlocked)
        assertNotNull(trophiesById.getValue(SkillArcadeRepositoryImpl.TROPHY_LEVEL_10).unlockedAt)
        assertFalse(trophiesById.getValue("trophy_unknown_custom").isUnlocked)
        assertNull(trophiesById.getValue("trophy_unknown_custom").unlockedAt)
    }

    @Test
    fun `completeLesson initializes user progress when row does not yet exist`() = runTest {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 2)))
        lessonDao.insertAll(
            listOf(makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = 150))
        )

        repository.completeLesson("lesson_1")

        val progress = repository.getUserProgress().first()
        assertEquals(1, progress.lessonsCompleted)
        assertEquals(150, progress.totalXp)
        assertEquals(2, progress.level)
        assertEquals(1, progress.streak)
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private suspend fun seedBasicData(lessonXp: Int) {
        courseDao.insertAll(listOf(makeCourseEntity(id = "course_1", totalLessons = 4)))
        lessonDao.insertAll(
            listOf(
                makeLessonEntity(id = "lesson_1", courseId = "course_1", orderIndex = 0, xpReward = lessonXp),
                makeLessonEntity(id = "lesson_2", courseId = "course_1", orderIndex = 1, xpReward = lessonXp)
            )
        )
        userProgressDao.insert(makeUserProgressEntity())
    }

    private fun makeCourseEntity(
        id: String,
        totalLessons: Int,
        completedLessons: Int = 0
    ) = CourseEntity(
        id = id,
        title = "Course $id",
        description = "Description",
        category = "MOBILE",
        totalLessons = totalLessons,
        completedLessons = completedLessons,
        xpReward = 400,
        difficulty = "EASY",
        thumbnailUrl = ""
    )

    private fun makeLessonEntity(
        id: String,
        courseId: String,
        orderIndex: Int,
        xpReward: Int,
        isCompleted: Boolean = false
    ) = LessonEntity(
        id = id,
        courseId = courseId,
        title = "Lesson $id",
        youtubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        durationMinutes = 10,
        orderIndex = orderIndex,
        isCompleted = isCompleted,
        xpReward = xpReward
    )

    private fun makeGoalEntity(
        id: String,
        targetValue: Int,
        xpReward: Int,
        goalType: GoalType,
        currentValue: Int = 0,
        isCompleted: Boolean = false
    ) = GoalEntity(
        id = id,
        title = "Goal $id",
        description = "Goal description",
        targetValue = targetValue,
        currentValue = currentValue,
        xpReward = xpReward,
        isCompleted = isCompleted,
        goalType = goalType.name
    )

    private fun makeTrophyEntity(
        id: String,
        isUnlocked: Boolean = false,
        unlockedAt: Long? = null
    ) = TrophyEntity(
        id = id,
        title = "Trophy $id",
        description = "Trophy description",
        iconKey = "star",
        isUnlocked = isUnlocked,
        unlockedAt = unlockedAt,
        rarity = Rarity.COMMON.name
    )

    private fun makeUserProgressEntity(
        totalXp: Int = 0,
        level: Int = 1,
        streak: Int = 0,
        lessonsCompleted: Int = 0,
        coursesCompleted: Int = 0,
        lastActiveDate: Long = 0L
    ) = UserProgressEntity(
        id = UserProgress.SINGLE_USER_ID,
        totalXp = totalXp,
        level = level,
        streak = streak,
        lessonsCompleted = lessonsCompleted,
        coursesCompleted = coursesCompleted,
        lastActiveDate = lastActiveDate
    )

    private companion object {
        const val DAY_MS = 86_400_000L
        const val DAY_1 = 20_000L * DAY_MS + 1_000L
        const val DAY_2 = 20_001L * DAY_MS + 1_000L
        const val DAY_5 = 20_004L * DAY_MS + 1_000L
    }
}

// ── In-memory fake DAOs mirroring Room SQL semantics ─────────────────────────

private class FakeCourseDao : CourseDao {
    private val rows = MutableStateFlow<Map<String, CourseEntity>>(emptyMap())

    override fun getAll(): Flow<List<CourseEntity>> = rows.map { it.values.toList() }

    override fun getById(id: String): Flow<CourseEntity?> = rows.map { it[id] }

    override suspend fun countCourses(): Int = rows.value.size

    override suspend fun insertAll(courses: List<CourseEntity>) {
        rows.update { current -> current + courses.associateBy { it.id } }
    }

    override suspend fun incrementCompleted(courseId: String) {
        rows.update { current ->
            val existing = current[courseId] ?: return@update current
            current + (courseId to existing.copy(completedLessons = existing.completedLessons + 1))
        }
    }
}

private class FakeLessonDao : LessonDao {
    private val rows = MutableStateFlow<Map<String, LessonEntity>>(emptyMap())

    override fun getByCourse(courseId: String): Flow<List<LessonEntity>> =
        rows.map { map -> map.values.filter { it.courseId == courseId }.sortedBy { it.orderIndex } }

    override fun getById(id: String): Flow<LessonEntity?> = rows.map { it[id] }

    override suspend fun countLessons(): Int = rows.value.size

    override suspend fun insertAll(lessons: List<LessonEntity>) {
        rows.update { current -> current + lessons.associateBy { it.id } }
    }

    override suspend fun markCompleted(lessonId: String) {
        rows.update { current ->
            val existing = current[lessonId] ?: return@update current
            current + (lessonId to existing.copy(isCompleted = true))
        }
    }
}

private class FakeGoalDao : GoalDao {
    private val rows = MutableStateFlow<Map<String, GoalEntity>>(emptyMap())

    override fun getAll(): Flow<List<GoalEntity>> = rows.map { it.values.toList() }

    override suspend fun countGoals(): Int = rows.value.size

    override suspend fun insertAll(goals: List<GoalEntity>) {
        rows.update { current -> current + goals.associateBy { it.id } }
    }

    override suspend fun updateProgress(goalId: String, value: Int) {
        rows.update { current ->
            val existing = current[goalId] ?: return@update current
            val completed = if (existing.isCompleted) true else value >= existing.targetValue
            current + (goalId to existing.copy(currentValue = value, isCompleted = completed))
        }
    }

    override suspend fun markCompleted(goalId: String) {
        rows.update { current ->
            val existing = current[goalId] ?: return@update current
            current + (goalId to existing.copy(isCompleted = true))
        }
    }
}

private class FakeTrophyDao : TrophyDao {
    private val rows = MutableStateFlow<Map<String, TrophyEntity>>(emptyMap())

    override fun getAll(): Flow<List<TrophyEntity>> = rows.map { it.values.toList() }

    override suspend fun countTrophies(): Int = rows.value.size

    override suspend fun insertAll(trophies: List<TrophyEntity>) {
        rows.update { current -> current + trophies.associateBy { it.id } }
    }

    override suspend fun unlock(trophyId: String, timestamp: Long) {
        rows.update { current ->
            val existing = current[trophyId] ?: return@update current
            if (existing.isUnlocked) return@update current
            current + (trophyId to existing.copy(isUnlocked = true, unlockedAt = timestamp))
        }
    }
}

private class FakeUserProgressDao : UserProgressDao {
    private val rows = MutableStateFlow<Map<String, UserProgressEntity>>(emptyMap())

    override fun getById(id: String): Flow<UserProgressEntity?> = rows.map { it[id] }

    override suspend fun insert(progress: UserProgressEntity) {
        rows.update { current -> current + (progress.id to progress) }
    }

    override suspend fun addXp(id: String, amount: Int, timestamp: Long) {
        rows.update { current ->
            val existing = current[id] ?: return@update current
            val newXp = existing.totalXp + amount
            val newLevel = (newXp / 100) + 1
            current + (id to existing.copy(totalXp = newXp, level = newLevel, lastActiveDate = timestamp))
        }
    }

    override suspend fun incrementLessonsCompleted(id: String) {
        rows.update { current ->
            val existing = current[id] ?: return@update current
            current + (id to existing.copy(lessonsCompleted = existing.lessonsCompleted + 1))
        }
    }

    override suspend fun incrementCoursesCompleted(id: String) {
        rows.update { current ->
            val existing = current[id] ?: return@update current
            current + (id to existing.copy(coursesCompleted = existing.coursesCompleted + 1))
        }
    }

    override suspend fun updateStreak(id: String, streak: Int) {
        rows.update { current ->
            val existing = current[id] ?: return@update current
            current + (id to existing.copy(streak = streak))
        }
    }
}
