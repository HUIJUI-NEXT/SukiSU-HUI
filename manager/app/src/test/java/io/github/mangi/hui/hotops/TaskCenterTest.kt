package io.github.mangi.hui.hotops

import com.sukisu.hui.hotops.FileTaskStore
import com.sukisu.hui.hotops.TaskCenter
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.hotops.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TaskCenterTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun recordsLifecycleAndReloadsFromDisk() {
        val file = File(temp.root, "tasks/operations.json")
        val center = TaskCenter(FileTaskStore(file))
        val task = center.start(
            kind = TaskKind.INSTALL_MODULE,
            title = "Install demo",
            risk = TaskRisk.HIGH,
            rollbackAvailable = true,
            rollbackReference = "/data/adb/hui/snapshots/demo-1",
        )

        center.update(task.id, stage = "Safety scan", detail = "clean")
        center.fail(task.id, "ksud rejected archive", rollbackAvailable = true)

        val restored = TaskCenter(FileTaskStore(file)).find(task.id)
        assertNotNull(restored)
        assertEquals(TaskStatus.FAILED, restored?.status)
        assertEquals("Safety scan", restored?.stage)
        assertEquals("ksud rejected archive", restored?.error)
        assertTrue(restored?.rollbackAvailable == true)
    }

    @Test
    fun rollbackClosesTheRecoveryWindow() {
        val file = File(temp.root, "tasks.json")
        val center = TaskCenter(FileTaskStore(file))
        val task = center.start(TaskKind.INSTALL_MODULE, "Install demo", rollbackAvailable = true)
        center.fail(task.id, "install failed")

        val rolledBack = center.rollback(task.id, "previous snapshot restored")

        assertEquals(TaskStatus.ROLLED_BACK, rolledBack?.status)
        assertEquals(false, rolledBack?.rollbackAvailable)
        assertEquals("previous snapshot restored", rolledBack?.detail)
    }

    @Test
    fun completedTaskCannotBeOverwrittenByLateProgress() {
        val center = TaskCenter(FileTaskStore(File(temp.root, "tasks.json")))
        val task = center.start(TaskKind.REBOOT, "Restart", TaskRisk.CRITICAL)
        center.succeed(task.id, "dispatched")

        val lateUpdate = center.update(task.id, stage = "late callback", detail = "stale")
        val lateFailure = center.fail(task.id, "stale failure")

        assertEquals(TaskStatus.SUCCEEDED, lateUpdate?.status)
        assertEquals(TaskStatus.SUCCEEDED, lateFailure?.status)
        assertEquals("dispatched", center.find(task.id)?.detail)
    }

    @Test
    fun rollbackRequiresARecordedRecoveryPoint() {
        val center = TaskCenter(FileTaskStore(File(temp.root, "tasks.json")))
        val task = center.start(TaskKind.INSTALL_MODULE, "Install demo")
        center.fail(task.id, "install failed")

        assertEquals(TaskStatus.FAILED, center.rollback(task.id)?.status)
    }

    @Test
    fun interruptedRunningTaskIsRecoveredAsUnknownFailure() {
        val file = File(temp.root, "tasks.json")
        val started = TaskCenter(FileTaskStore(file)).start(TaskKind.AGENT_ACTION, "Agent action")

        val restored = TaskCenter(FileTaskStore(file)).find(started.id)

        assertEquals(TaskStatus.FAILED, restored?.status)
        assertEquals("应用进程在任务完成前退出，执行结果未知", restored?.error)
    }

    @Test
    fun persistsFlashAndKpmOperationKinds() {
        val file = File(temp.root, "tasks.json")
        val center = TaskCenter(FileTaskStore(file))
        center.start(TaskKind.FLASH_BOOT, "Flash boot")
        center.start(TaskKind.INSTALL_KPM, "Install KPM")
        center.start(TaskKind.UNINSTALL_KPM, "Uninstall KPM")

        val restoredKinds = FileTaskStore(file).read().map { it.kind }

        assertEquals(listOf(TaskKind.FLASH_BOOT, TaskKind.INSTALL_KPM, TaskKind.UNINSTALL_KPM), restoredKinds)
    }
}
