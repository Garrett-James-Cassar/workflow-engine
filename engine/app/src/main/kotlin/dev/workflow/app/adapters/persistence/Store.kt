package dev.workflow.app.adapters.persistence

import dev.workflow.app.domain.ports.InstanceOps
import dev.workflow.app.domain.ports.TaskOps
import dev.workflow.app.domain.ports.WaitOps
import dev.workflow.app.domain.ports.WorkflowStore
import org.springframework.stereotype.Repository
import java.util.UUID

/** The engine's persistence: the three aggregate repositories behind one port. */
@Repository
class Store(
    private val instances: InstanceRepository,
    private val tasks: TaskRepository,
    private val waits: WaitRepository,
) : WorkflowStore, InstanceOps by instances, TaskOps by tasks, WaitOps by waits {
    override fun cancelOpenWork(instanceId: UUID) {
        tasks.cancelOpenTasks(instanceId)
        waits.cancelOpenWaits(instanceId)
    }
}
