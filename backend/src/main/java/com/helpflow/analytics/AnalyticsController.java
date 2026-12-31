package com.helpflow.analytics;

import com.helpflow.ai.ModelProvider;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import com.helpflow.user.Role;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.helpflow.user.Permission.ANALYTICS_VIEW;

@RestController
class AnalyticsController {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:00");
    private final AnalyticsMapper analytics;
    private final ModelProvider models;

    AnalyticsController(AnalyticsMapper analytics, ModelProvider models) {
        this.analytics = analytics;
        this.models = models;
    }

    @GetMapping("/api/analytics/overview")
    ApiResponse<Overview> overview(@AuthenticationPrincipal Actor actor,
                                   @RequestParam(defaultValue = "LAST_7_DAYS") Range range) {
        actor.require(ANALYTICS_VIEW);
        var now = ZonedDateTime.now(ZONE);
        LocalDate today = now.toLocalDate();
        LocalDate first = today.minusDays(range.days - 1L);
        var since = first.atStartOfDay(ZONE).toInstant();
        var until = today.plusDays(1).atStartOfDay(ZONE).toInstant();
        long tenant = actor.tenantId();
        String mode = models.forTenant(tenant).mode().name();
        boolean hourly = range == Range.TODAY;
        Map<String, Long> volumes = analytics.trend(tenant, since, until, hourly ? "%H:00" : "%Y-%m-%d").stream()
                .collect(Collectors.toMap(AnalyticsMapper.Rank::label, AnalyticsMapper.Rank::volume));
        var trend = IntStream.range(0, hourly ? now.getHour() + 1 : range.days)
                .mapToObj(i -> hourly ? HOUR.format(first.atStartOfDay(ZONE).plusHours(i)) : first.plusDays(i).toString())
                .map(label -> new AnalyticsMapper.Rank(label, volumes.getOrDefault(label, 0L))).toList();
        return new ApiResponse<>(new Overview(
                analytics.tickets(tenant, since, today.atStartOfDay(ZONE).toInstant(), until),
                analytics.ai(tenant, mode, since, until), analytics.questions(tenant, since, until),
                analytics.workload(tenant, since, until), trend, analytics.satisfaction(tenant, since, until),
                analytics.firstResponse(tenant, since, until),
                actor.role() == Role.TENANT_ADMIN ? analytics.blindSpots(tenant, mode, since, until) : List.of()));
    }

    enum Range {
        TODAY(1), LAST_7_DAYS(7), LAST_30_DAYS(30);
        final int days;
        Range(int days) { this.days = days; }
    }

    record Overview(AnalyticsMapper.TicketStats tickets, AnalyticsMapper.AiStats ai,
                    List<AnalyticsMapper.Rank> questions, List<AnalyticsMapper.Rank> workload,
                    List<AnalyticsMapper.Rank> trend, AnalyticsMapper.Satisfaction satisfaction,
                    Long firstResponseSeconds, List<AnalyticsMapper.Rank> blindSpots) {}
}
