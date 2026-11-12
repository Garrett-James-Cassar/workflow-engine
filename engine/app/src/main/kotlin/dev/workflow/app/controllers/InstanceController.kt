package dev.workflow.app.controllers

import dev.workflow.app.controllers.dtos.EventView
import dev.workflow.app.controllers.dtos.Name
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import dev.workflow.app.controllers.dtos.InstanceView
import dev.workflow.app.controllers.dtos.Limits
import dev.workflow.app.controllers.dtos.RestartRequest
import dev.workflow.app.controllers.dtos.StartRequest
import dev.workflow.app.controllers.mappers.EventMapper
import dev.workflow.app.controllers.mappers.InstanceMapper
import dev.workflow.app.services.portable.RecordExports
import dev.workflow.app.services.InstanceService
import dev.workflow.app.services.RunQueries
import dev.workflow.app.services.security.Identity
import dev.workflow.app.services.security.Permissions
import dev.workflow.app.services.security.Requires
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class InstanceController(private val instances: InstanceService, private val queries: RunQueries, private val records: RecordExports) {

    @Requires(Permissions.INSTANCES_START, label = "Start run", heavy = true)
    @PostMapping("/definitions/{name}/instances")
    @ResponseStatus(HttpStatus.CREATED)
    fun start(
        @PathVariable @Name name: String,
        @Valid @RequestBody(required = false) body: StartRequest?,
        @RequestAttribute(Identity.LOGIN) login: String,
    ): InstanceView = view(instances.start(name, body?.vars.orEmpty(), login))

    @Requires(Permissions.INSTANCES_READ, label = "List runs")
    @GetMapping("/instances")
    fun list(@RequestParam(defaultValue = "50") @Min(1) @Max(Limits.MAX_PAGE) limit: Int): List<InstanceView> =
        queries.recent(limit).map(InstanceMapper::view)

    @Requires(Permissions.INSTANCES_EXPORT, label = "Export runs")
    @GetMapping("/instances/export")
    fun export(): ResponseEntity<Any> = download(records.instances())

    @Requires(Permissions.INSTANCES_EXPORT, label = "Export run")
    @GetMapping("/instances/{id}/export")
    fun exportOne(@PathVariable id: UUID): ResponseEntity<Any> = download(records.instance(id))

    @Requires(Permissions.INSTANCES_READ, label = "Show run")
    @GetMapping("/instances/{id}")
    fun get(@PathVariable id: UUID): InstanceView = view(instances.get(id))

    @Requires(Permissions.INSTANCES_READ, label = "List run events")
    @GetMapping("/instances/{id}/events")
    fun events(@PathVariable id: UUID): List<EventView> = queries.events(id).map(EventMapper::view)

    /** Support restart at a user task. Needs the workflow-support role. */
    @Requires(Permissions.INSTANCES_RESTART, label = "Restart at step", heavy = true)
    @PostMapping("/instances/{id}/restart")
    fun restart(
        @PathVariable id: UUID,
        @Valid @RequestBody body: RestartRequest,
        @RequestAttribute(Identity.LOGIN) login: String,
    ): InstanceView = view(instances.restartAt(id, login, body.step))

    /** Re-run the step an incident stopped at. */
    @Requires(Permissions.INSTANCES_RETRY, label = "Retry step", heavy = true)
    @PostMapping("/instances/{id}/retry")
    fun retry(@PathVariable id: UUID, @RequestAttribute(Identity.LOGIN) login: String): InstanceView =
        view(instances.retry(id, login))

    private fun view(state: dev.workflow.core.InstanceState) = InstanceMapper.view(queries.detail(state))
}
