package com.helpflow.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

class ApiRateFilter extends OncePerRequestFilter {
    private final RateLimits rates;
    private final ObjectMapper json;

    ApiRateFilter(RateLimits rates, ObjectMapper json) {
        this.rates = rates;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        try {
            if (!allow(request, path)) {
                response.setHeader("Retry-After", "60");
                problem(response, HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试");
                return;
            }
        } catch (DataAccessException unavailable) {
            problem(response, HttpStatus.SERVICE_UNAVAILABLE, "会话保护暂时不可用");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean allow(HttpServletRequest request, String path) {
        if (path.equals("/api/auth/login") && request.getMethod().equals("POST")) {
            return rates.allow("login-ip:" + request.getRemoteAddr(), 120);
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Actor actor)) return true;
        String identity = actor.tenantId() + ":" + actor.userId();
        boolean expensive = path.endsWith("/stream") || path.equals("/api/agent/runs")
                || path.equals("/api/knowledge/answer") || path.equals("/api/knowledge/search")
                || path.endsWith("/reply-draft");
        return rates.allow("api:" + identity, 600) && (!expensive || rates.allow("ai:" + identity, 160));
    }

    private void problem(HttpServletResponse response, HttpStatus status, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ProblemDetail.forStatusAndDetail(status, detail));
    }
}
