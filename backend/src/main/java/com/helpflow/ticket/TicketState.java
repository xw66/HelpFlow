package com.helpflow.ticket;

import com.helpflow.common.ApiException;
import org.springframework.http.HttpStatus;

public enum TicketState {
    NEW, ASSIGNED, IN_PROGRESS, WAITING_CUSTOMER, PENDING_APPROVAL, RESOLVED, CLOSED;

    boolean operatorCanMoveTo(TicketState target) {
        return switch (this) {
            case ASSIGNED -> target == IN_PROGRESS;
            case IN_PROGRESS -> target == WAITING_CUSTOMER || target == RESOLVED;
            case WAITING_CUSTOMER -> target == IN_PROGRESS || target == RESOLVED;
            case RESOLVED -> target == IN_PROGRESS || target == CLOSED;
            case NEW, PENDING_APPROVAL, CLOSED -> false;
        };
    }

    void requireOperatorTransition(TicketState target) {
        if (!operatorCanMoveTo(target)) {
            throw new ApiException(HttpStatus.CONFLICT, "当前状态不允许此操作");
        }
    }

    void requireCustomerTransition(TicketState target) {
        if (this != RESOLVED || target != CLOSED && target != IN_PROGRESS) {
            throw new ApiException(HttpStatus.CONFLICT, "客户只能确认已解决或重开已解决的工单");
        }
    }

    boolean open() {
        return this != RESOLVED && this != CLOSED;
    }

    boolean assignable() {
        return open() && this != PENDING_APPROVAL;
    }
}
