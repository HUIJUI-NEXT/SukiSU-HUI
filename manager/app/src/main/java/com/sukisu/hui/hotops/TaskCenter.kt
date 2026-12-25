package com.sukisu.hui.hotops

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** A durable record for every privileged operation started by the manager. */
@Serializable
data class OperationTask(
    val id: String,
    val kind: TaskKind,
    val title: String,
    val status: TaskStatus = TaskStatus.QUEUED,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val stage: String? = null,
    val detail: String? = null,
    val risk: TaskRisk = TaskRisk.MEDIUM,
    val rollbackAvailable: Boolean = false,
    val rollbackReference: String? = null,
    val error: String? = null,
)

@Serializable
enum class TaskKind {
    INSTALL_MODULE,
    UNINSTALL_MODULE,
    REBOOT,
    DIAGNOSTIC,
    AGENT_ACTION,
    FLASH_BOOT,
    PATCH_KPM,
    RESTORE_BOOT,
    REMOVE_ROOT,
    INSTALL_KPM,
    UNINSTALL_KPM,
    OTHER,
}

@Serializable
enum class TaskStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    ROLLED_BACK,
}

@Serializable
enum class TaskRisk {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

/** File-backed operation journal. Corrupt state is ignored so startup remains recoverable. */
class FileTaskStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(): List<OperationTask> {
        if (!file.isFile) return emptyList()
        return runCatching { json.decodeFromString<List<OperationTask>>(file.readText()) }
            .getOrDefault(emptyList())
    }

    @Synchronized
    fun write(tasks: List<OperationTask>) {
        val target = file.absoluteFile
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        val encoded = json.encodeToString(tasks.takeLast(MAX_TASKS))
        temp.writeText(encoded)
        if (!temp.renameTo(target)) {
            val backup = File(target.parentFile, "${target.name}.bak")
            backup.delete()
            val hadExisting = target.isFile
            if (hadExisting && !target.renameTo(backup)) {
                temp.delete()
                throw java.io.IOException("Cannot preserve the previous task journal")
            }
            if (!temp.renameTo(target)) {
                if (hadExisting) backup.renameTo(target)
                temp.delete()
                throw java.io.IOException("Cannot publish the new task journal")
            }
            backup.delete()
        }
    }

    private companion object {
        const val MAX_TASKS = 200
    }
}

/** Shared task journal for installs, reboots, diagnostics and Agent actions. */
class TaskCenter(private val store: FileTaskStore) {
    private val initialTasks = store.read()
    private val _tasks = MutableStateFlow(recoverInterrupted(initialTasks))
    val tasks: StateFlow<List<OperationTask>> = _tasks.asStateFlow()

    init {
        if (initialTasks != _tasks.value) store.write(_tasks.value)
    }

    @Synchronized
    fun start(
        kind: TaskKind,
        title: String,
        risk: TaskRisk = TaskRisk.MEDIUM,
        rollbackAvailable: Boolean = false,
        rollbackReference: String? = null,
    ): OperationTask {
        val now = System.currentTimeMillis()
        val task = OperationTask(
            id = UUID.randomUUID().toString(),
            kind = kind,
            title = title,
            status = TaskStatus.RUNNING,
            createdAt = now,
            startedAt = now,
            risk = risk,
            rollbackAvailable = rollbackAvailable,
            rollbackReference = rollbackReference,
        )
        replace(task)
        return task
    }

    @Synchronized
    fun update(
        id: String,
        stage: String? = null,
        detail: String? = null,
        rollbackAvailable: Boolean? = null,
        rollbackReference: String? = null,
    ): OperationTask? = mutate(id) { current ->
        if (!current.isActive()) return@mutate current
        current.copy(
            status = if (current.status == TaskStatus.QUEUED) TaskStatus.RUNNING else current.status,
            stage = stage ?: current.stage,
            detail = detail ?: current.detail,
            rollbackAvailable = rollbackAvailable ?: current.rollbackAvailable,
            rollbackReference = rollbackReference ?: current.rollbackReference,
        )
    }

    @Synchronized
    fun succeed(id: String, detail: String? = null): OperationTask? =
        finish(id, TaskStatus.SUCCEEDED, detail)

    @Synchronized
    fun fail(id: String, error: String, rollbackAvailable: Boolean? = null): OperationTask? =
        mutate(id) { current ->
            if (!current.isActive()) return@mutate current
            current.copy(
                status = TaskStatus.FAILED,
                finishedAt = System.currentTimeMillis(),
                detail = error,
                error = error,
                rollbackAvailable = rollbackAvailable ?: current.rollbackAvailable,
            )
        }

    @Synchronized
    fun rollback(id: String, detail: String? = null): OperationTask? = mutate(id) { current ->
        if (!current.rollbackAvailable || current.status !in setOf(TaskStatus.FAILED, TaskStatus.SUCCEEDED)) {
            return@mutate current
        }
        current.copy(
            status = TaskStatus.ROLLED_BACK,
            finishedAt = System.currentTimeMillis(),
            detail = detail ?: current.detail,
            rollbackAvailable = false,
        )
    }

    @Synchronized
    fun cancel(id: String, detail: String? = null): OperationTask? =
        finish(id, TaskStatus.CANCELLED, detail)

    fun find(id: String): OperationTask? = _tasks.value.firstOrNull { it.id == id }

    @Synchronized
    private fun finish(id: String, status: TaskStatus, detail: String?): OperationTask? =
        mutate(id) { current ->
            if (!current.isActive()) return@mutate current
            current.copy(
                status = status,
                finishedAt = System.currentTimeMillis(),
                detail = detail ?: current.detail,
            )
        }

    private fun mutate(id: String, change: (OperationTask) -> OperationTask): OperationTask? {
        val current = _tasks.value.firstOrNull { it.id == id } ?: return null
        val next = change(current)
        if (next == current) return current
        replace(next)
        return next
    }

    private fun replace(task: OperationTask) {
        val next = (_tasks.value.filterNot { it.id == task.id } + task).takeLast(200)
        _tasks.value = next
        store.write(next)
    }

    private fun OperationTask.isActive(): Boolean =
        status == TaskStatus.QUEUED || status == TaskStatus.RUNNING

    private fun recoverInterrupted(tasks: List<OperationTask>): List<OperationTask> = tasks.map { task ->
        if (task.isActive()) {
            task.copy(
                status = TaskStatus.FAILED,
                finishedAt = System.currentTimeMillis(),
                detail = "应用进程在任务完成前退出，执行结果未知",
                error = "应用进程在任务完成前退出，执行结果未知",
            )
        } else {
            task
        }
    }
}

/** Shares one live journal between screens while keeping the file as the process-restart source. */
object TaskCenterRegistry {
    private val centers = mutableMapOf<String, TaskCenter>()

    @Synchronized
    fun forFile(file: File): TaskCenter {
        val key = file.absolutePath
        return centers.getOrPut(key) { TaskCenter(FileTaskStore(File(key))) }
    }
}
