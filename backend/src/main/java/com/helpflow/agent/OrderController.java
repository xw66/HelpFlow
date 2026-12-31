package com.helpflow.agent;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.common.ApiResponse;
import com.helpflow.ticket.TicketMapper;
import com.helpflow.user.Role;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.helpflow.user.Permission.*;

@RestController
class OrderController {
    private final BusinessMapper orders;
    private final TicketMapper tickets;

    OrderController(BusinessMapper orders, TicketMapper tickets) {
        this.orders = orders;
        this.tickets = tickets;
    }

    @GetMapping("/api/orders")
    ApiResponse<OrderPage> list(@AuthenticationPrincipal Actor actor,
                                @RequestParam(required = false) @Positive Long customerUserId,
                                @RequestParam(defaultValue = "") @Size(max = 80) String q,
                                @RequestParam(defaultValue = "1") @Min(1) int page) {
        actor.require(TICKET_USE);
        long tenant = actor.tenantId();
        long owner = actor.userId();
        if (actor.role() == Role.CUSTOMER) {
            if (customerUserId != null && customerUserId != owner) {
                throw new ApiException(HttpStatus.FORBIDDEN, "只能查看本人订单");
            }
        } else {
            actor.require(TICKET_OPERATE);
            if (customerUserId == null) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择客户");
            owner = customerUserId;
            if (tickets.customerId(tenant, owner) == null) throw new ApiException(HttpStatus.NOT_FOUND, "客户不存在");
        }
        return new ApiResponse<>(new OrderPage(orders.customerOrders(tenant, owner, q.strip(), ((long) page - 1) * 30),
                orders.orderCount(tenant, owner, q.strip()), page, 30));
    }

    record OrderPage(List<BusinessMapper.CustomerOrder> items, long total, int page, int size) {}
}
