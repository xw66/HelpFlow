package com.helpflow;

import com.helpflow.agent.BusinessMapper;
import com.helpflow.agent.ToolLogMapper;
import com.helpflow.auth.RateLimits;
import com.helpflow.ai.ConversationMapper;
import com.helpflow.ai.ModelSettingsMapper;
import com.helpflow.analytics.AnalyticsMapper;
import com.helpflow.user.AccountMapper;
import com.helpflow.ticket.TicketMapper;
import com.helpflow.ticket.TicketEvidenceMapper;
import com.helpflow.ticket.TicketAdviceMapper;
import com.helpflow.notification.Notifications;
import com.helpflow.notification.OutboxMapper;
import com.helpflow.knowledge.KnowledgeMapper;
import com.helpflow.workflow.ApprovalMapper;
import com.helpflow.evaluation.EvaluationMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "helpflow.auth.jwt-secret=unit-test-signing-secret-32-bytes-minimum",
        "helpflow.auth.demo-password=",
        "helpflow.rocketmq.enabled=false",
        "management.health.redis.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
class HelpFlowApplicationTest {
    @MockitoBean
    private AccountMapper accounts;

    @MockitoBean
    private TicketMapper tickets;

    @MockitoBean
    private TicketEvidenceMapper evidence;

    @MockitoBean
    private Notifications notifications;

    @MockitoBean
    private KnowledgeMapper knowledge;

    @MockitoBean
    private BusinessMapper business;

    @MockitoBean
    private ToolLogMapper toolLogs;

    @MockitoBean
    private ApprovalMapper approvals;

    @MockitoBean
    private ConversationMapper conversations;

    @MockitoBean
    private ModelSettingsMapper modelSettings;

    @MockitoBean
    private AnalyticsMapper analytics;

    @MockitoBean
    private OutboxMapper outbox;

    @MockitoBean
    private RateLimits rates;

    @MockitoBean
    private TicketAdviceMapper advice;

    @MockitoBean
    private EvaluationMapper evaluations;
    @Autowired
    private MockMvc mvc;

    @Test
    void exposesApplicationHealth() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void deniesMissingAndMalformedBearerTokens() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("请登录或重新登录"));
    }

    @Test
    void validatesLoginPayloadBeforeAuthentication() throws Exception {
        when(rates.allow(anyString(), anyInt())).thenReturn(true);
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantCode\":\"alpha\",\"username\":\"admin\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("请求参数格式有误或缺少必填项"));
    }
}
