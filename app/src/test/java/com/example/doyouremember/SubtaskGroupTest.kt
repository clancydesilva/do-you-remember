package com.example.doyouremember

import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Subtask
import com.example.doyouremember.data.SubtaskState
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TaskRecurrenceHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Unit tests verifying tri-state subtask cycling (Tick -> Hyphen -> Untick) and group auto-completion
class SubtaskGroupTest {

    @Test
    fun subtaskStateCyclesFromTodoToDoneToSkippedToTodo() {
        val initial = SubtaskState.TODO
        val firstClick = initial.nextState()
        assertEquals(SubtaskState.DONE, firstClick)
        assertTrue(firstClick.isResolved)

        val secondClick = firstClick.nextState()
        assertEquals(SubtaskState.SKIPPED, secondClick)
        assertTrue(secondClick.isResolved)

        val thirdClick = secondClick.nextState()
        assertEquals(SubtaskState.TODO, thirdClick)
        assertFalse(thirdClick.isResolved)
    }

    @Test
    fun groupResolvesWhenAllSubtasksAreEitherTickedOrHyphenated() {
        val incompleteList = listOf(
            Subtask("Milk", SubtaskState.DONE),
            Subtask("Bread", SubtaskState.SKIPPED),
            Subtask("Butter", SubtaskState.TODO)
        )
        assertFalse(Subtask.areAllResolved(incompleteList))

        val completedViaMixOfTickAndHyphen = listOf(
            Subtask("Milk", SubtaskState.DONE),
            Subtask("Bread", SubtaskState.SKIPPED),
            Subtask("Butter", SubtaskState.SKIPPED)
        )
        assertTrue(Subtask.areAllResolved(completedViaMixOfTickAndHyphen))
    }

    @Test
    fun recurringGroupTaskResetsAllSubtasksToTodoOnCompletion() {
        val subtasks = listOf(
            Subtask("Apples", SubtaskState.DONE),
            Subtask("Cereal", SubtaskState.SKIPPED)
        )
        val groupTask = Task(
            id = 10L,
            title = "Dunnes Shopping List",
            recurrenceName = Recurrence.WEEKLY.name,
            subtasksSerialized = Subtask.serializeList(subtasks)
        )

        val afterCycle = TaskRecurrenceHelper.applyCompletionToggle(groupTask)
        assertFalse(afterCycle.isDone)
        assertEquals(2, afterCycle.subtasks.size)
        assertTrue(afterCycle.subtasks.all { it.state == SubtaskState.TODO })
    }
}
