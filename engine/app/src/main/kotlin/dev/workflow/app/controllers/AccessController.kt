package dev.workflow.app.controllers

import dev.workflow.app.controllers.dtos.MeView
import dev.workflow.app.controllers.dtos.PersonView
import dev.workflow.app.controllers.mappers.AccessMapper
import dev.workflow.app.services.portable.RecordExports
import dev.workflow.app.services.AccessService
import dev.workflow.app.services.security.Authenticated
import dev.workflow.app.services.security.Identity
import dev.workflow.app.services.security.Permissions
import dev.workflow.app.services.security.Requires
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RestController

/** The caller's own permissions for this app, for the UI's `can()`. Any signed-in person may ask. */
@RestController
class MeController(private val access: AccessService) {
    @Authenticated(label = "Show my access", action = "me.read")
    @GetMapping("/me")
    fun me(@RequestAttribute(Identity.LOGIN) login: String): MeView = AccessMapper.me(access.me(login))
}

/** Dev convenience for the persona switch: who the studio can act as. Dev only, in practice. */
@RestController
class RbacController(private val access: AccessService, private val records: RecordExports) {
    @Requires(Permissions.PEOPLE_READ, label = "List people")
    @GetMapping("/rbac/people")
    fun people(): List<PersonView> = access.people().map(AccessMapper::person)

    /** The people the app can act as, as portable documents (Records kind: export only). */
    @Requires(Permissions.PEOPLE_EXPORT, label = "Export people")
    @GetMapping("/people/export")
    fun export(): ResponseEntity<Any> = download(records.people())
}
