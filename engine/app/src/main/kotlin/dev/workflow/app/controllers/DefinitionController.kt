package dev.workflow.app.controllers

import dev.workflow.app.controllers.dtos.DefinitionSummary
import dev.workflow.app.controllers.dtos.DefinitionView
import dev.workflow.app.controllers.dtos.ExportQuery
import dev.workflow.app.controllers.dtos.GraphView
import dev.workflow.app.controllers.dtos.ReadinessView
import dev.workflow.app.controllers.mappers.DefinitionMapper
import dev.workflow.app.controllers.mappers.ExportMapper
import dev.workflow.app.controllers.mappers.GraphMapper
import dev.workflow.app.controllers.mappers.ReadinessMapper
import dev.workflow.app.services.DefinitionService
import dev.workflow.app.services.ReadinessService
import org.springframework.http.HttpStatus
import dev.workflow.app.services.security.Permissions
import dev.workflow.app.services.security.Public
import dev.workflow.app.services.security.Requires
import dev.workflow.core.toGraph
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import dev.workflow.app.controllers.dtos.Limits
import dev.workflow.app.controllers.dtos.Name
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class HealthController {
    @Public
    @GetMapping("/health")
    fun health() = mapOf("status" to "ok")

    /** The studio (apps/web) is the only UI; the engine's root points at its API docs. */
    @Public
    @GetMapping("/")
    fun root() = ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, "/docs").build<Void>()
}

/** Readiness, apart from liveness: 200 when the app's own database answers, else 503 naming the failing check. */
@RestController
class ReadinessController(private val readiness: ReadinessService) {
    @Public
    @GetMapping("/ready")
    fun ready(): ResponseEntity<ReadinessView> = ReadinessMapper.view(readiness.checks()).let {
        ResponseEntity.status(if (it.status == ReadinessMapper.READY) HttpStatus.OK else HttpStatus.SERVICE_UNAVAILABLE).body(it)
    }
}

@RestController
class DefinitionController(private val definitions: DefinitionService) {

    @Requires(Permissions.WORKFLOWS_READ, label = "List workflows")
    @GetMapping("/definitions")
    fun list(): List<DefinitionSummary> = definitions.list().map(DefinitionMapper::summary)

    @Requires(Permissions.WORKFLOWS_READ, label = "Show workflow")
    @GetMapping("/definitions/{name}")
    fun get(@PathVariable @Name name: String, @RequestParam(required = false) @Min(1) @Max(Limits.MAX_VERSION) version: Int?): DefinitionView =
        DefinitionMapper.view(definitions.definition(name, version))

    @Requires(Permissions.WORKFLOWS_READ, label = "Show workflow graph")
    @GetMapping("/definitions/{name}/graph")
    fun graph(@PathVariable @Name name: String, @RequestParam(required = false) @Min(1) @Max(Limits.MAX_VERSION) version: Int?): GraphView =
        GraphMapper.view(definitions.definition(name, version).toGraph())

    /**
     * The workflow's diagram. `format=html` (and the default for browsers) returns a page that draws
     * the Mermaid picture with SVG/PNG downloads; `format=mermaid` (the default otherwise) returns
     * the Mermaid source; `format=graph` the graph JSON.
     */
    @Requires(Permissions.WORKFLOWS_READ, label = "Export workflow")
    @GetMapping("/definitions/{name}/export")
    fun export(
        @PathVariable @Name name: String,
        @Valid query: ExportQuery,
        @RequestHeader(HttpHeaders.ACCEPT, required = false) accept: String?,
    ): ResponseEntity<Any> =
        ExportMapper.render(definitions.definition(name, query.version), query.format, accept)
            .let { ResponseEntity.ok().contentType(MediaType.parseMediaType(it.mediaType)).body(it.body) }
}
