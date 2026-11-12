package dev.workflow.app.adapters

import dev.workflow.app.domain.workflow.ClauseChangeApproval
import dev.workflow.app.domain.workflow.ConfirmationApproval
import dev.workflow.app.domain.workflow.CounterpartyOnboarding
import dev.workflow.app.domain.workflow.TradeBooking

import dev.workflow.app.domain.ports.WorkflowCatalog
import org.springframework.stereotype.Component

/** Every workflow the app serves. Add new DSL objects in this folder and list them here. */
@Component
class Workflows : WorkflowCatalog {
    override val workflows = listOf(ConfirmationApproval, CounterpartyOnboarding, TradeBooking, ClauseChangeApproval)
}
