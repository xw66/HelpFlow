package com.helpflow.workflow;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Set;

import static com.helpflow.user.Permission.APPROVAL_REVIEW;
import static com.helpflow.workflow.ApprovalRecords.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ApprovalRulesTest {
    @Test
    void enforcesAmountsAndOrderEligibility() {
        assertThat(ApprovalService.amount(Action.REFUND, null, 5000, "PAID")).isEqualTo(5000);
        assertThat(ApprovalService.amount(Action.CANCEL_ORDER, null, 5000, "PAID")).isZero();
        assertThat(ApprovalService.amount(Action.COMPENSATION, 500L, 5000, "DELIVERED")).isEqualTo(500);
        assertThatThrownBy(() -> ApprovalService.amount(Action.REFUND, 100L, 5000, "PAID"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ApprovalService.amount(Action.CANCEL_ORDER, null, 5000, "SHIPPED"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void requesterCannotApproveEvenWithReviewPermission() {
        var mapper = mock(ApprovalMapper.class);
        when(mapper.lock(1, 42)).thenReturn(new Approval(42, 21, 12, "10086", Action.REFUND, 5000,
                State.PENDING, 3, "客服", null, null, "需要处理", null, null, Instant.now(), null, null));
        var staff = new Actor(1, 3, "alpha", "租户", "agent", "客服", Role.AGENT, Set.of(APPROVAL_REVIEW), "test");
        var service = new ApprovalService(mapper, null, null, null);
        assertThatThrownBy(() -> service.review(staff, 42, new Review(true, "自审")))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper).lock(1, 42);
        verifyNoMoreInteractions(mapper);
    }
}
