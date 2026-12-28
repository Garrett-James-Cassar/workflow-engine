package dev.workflow.app.utils.config.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.json.JsonMapper

private val PROBES = setOf("/health", "/ready")

/**
 * soc2.6: with `TLS=true` a request that did not arrive over HTTPS answers 426. The proxy in front says so with
 * `X-Forwarded-Proto: https`; without that header the request is taken as plain HTTP. The probes are exempt.
 */
@Component
class TlsOnlyFilter(
    private val json: JsonMapper,
    @Value("\${workflow.tls:false}") private val tls: Boolean,
) : OncePerRequestFilter(), Ordered {
    private val log = LoggerFactory.getLogger(TlsOnlyFilter::class.java)

    override fun getOrder() = Ordered.HIGHEST_PRECEDENCE + 7

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        if (!tls || request.requestURI in PROBES || overHttps(request)) return chain.doFilter(request, response)
        log.warn("Rejected request: plain HTTP while TLS is on")
        response.writeProblem(json, problem(426, ProblemType.TLS_REQUIRED, "HTTPS required", "Use https"))
    }

    private fun overHttps(request: HttpServletRequest): Boolean {
        val client = request.getHeader("X-Forwarded-Proto")?.substringBefore(',')?.trim() ?: return request.isSecure
        return client.equals("https", ignoreCase = true)
    }
}
