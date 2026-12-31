package com.helpflow.agent;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

@Mapper
public interface BusinessMapper {
    String ORDER_SCOPE = """
              JOIN customer c ON c.tenant_id = o.tenant_id AND c.id = o.customer_id
             WHERE o.tenant_id = #{tenantId} AND o.order_number = #{number}
               AND (#{ownerId} IS NULL OR c.user_id = #{ownerId})
            """;

    @Select("""
            SELECT o.id, o.order_number, o.item, o.status, o.amount_cents, c.user_id AS customer_user_id, o.created_at
              FROM orders o
            """ + ORDER_SCOPE)
    OrderView order(long tenantId, Long ownerId, String number);

    @Select("""
            SELECT o.order_number, l.carrier, l.tracking_number, l.status, l.description, l.updated_at
              FROM logistics l JOIN orders o ON o.tenant_id = l.tenant_id AND o.id = l.order_id
            """ + ORDER_SCOPE)
    LogisticsView logistics(long tenantId, Long ownerId, String number);

    @Select("""
            SELECT o.order_number, o.item, o.status, o.amount_cents, o.created_at,
                   l.carrier, l.tracking_number, l.status AS logistics_status, l.description AS logistics_description
              FROM customer c JOIN orders o ON o.tenant_id = c.tenant_id AND o.customer_id = c.id
              LEFT JOIN logistics l ON l.tenant_id = o.tenant_id AND l.order_id = o.id
             WHERE c.tenant_id = #{tenantId} AND c.user_id = #{ownerId}
               AND (#{q} = '' OR LOCATE(#{q}, o.order_number) > 0 OR LOCATE(#{q}, o.item) > 0)
             ORDER BY o.id DESC LIMIT 30 OFFSET #{offset}
            """)
    List<CustomerOrder> customerOrders(long tenantId, long ownerId, String q, long offset);

    @Select("""
            SELECT COUNT(*) FROM customer c JOIN orders o ON o.tenant_id = c.tenant_id AND o.customer_id = c.id
             WHERE c.tenant_id = #{tenantId} AND c.user_id = #{ownerId}
               AND (#{q} = '' OR LOCATE(#{q}, o.order_number) > 0 OR LOCATE(#{q}, o.item) > 0)
            """)
    long orderCount(long tenantId, long ownerId, String q);

    @Select("""
            SELECT code, title, return_window_days, terms FROM refund_policy
             WHERE tenant_id = #{tenantId} ORDER BY id LIMIT 10
            """)
    List<RefundPolicy> policies(long tenantId);

    @Insert("""
            INSERT INTO orders (tenant_id, customer_id, order_number, item, amount_cents, status, created_at, updated_at)
            SELECT t.id, c.id, #{number}, #{item}, #{amount}, #{status}, #{createdAt}, #{updatedAt}
              FROM sys_tenant t JOIN sys_user u ON u.tenant_id = t.id AND u.username = 'customer'
              JOIN customer c ON c.tenant_id = u.tenant_id AND c.user_id = u.id
             WHERE t.code = #{tenantCode}
            ON DUPLICATE KEY UPDATE orders.id = orders.id
            """)
    void seedOrder(String tenantCode, String number, String item, long amount, String status,
                   Instant createdAt, Instant updatedAt);

    @Insert("""
            INSERT INTO logistics (tenant_id, order_id, carrier, tracking_number, status, description, updated_at)
            SELECT o.tenant_id, o.id, #{carrier}, #{tracking}, #{status}, #{description}, #{updatedAt}
              FROM orders o JOIN sys_tenant t ON t.id = o.tenant_id
             WHERE t.code = #{tenantCode} AND o.order_number = #{number}
            ON DUPLICATE KEY UPDATE logistics.id = logistics.id
            """)
    void seedLogistics(String tenantCode, String number, String carrier, String tracking, String status,
                       String description, Instant updatedAt);

    @Insert("""
            INSERT INTO refund_policy (tenant_id, code, title, return_window_days, terms, updated_at)
            SELECT id, 'STANDARD', #{title}, #{days}, #{terms}, UTC_TIMESTAMP(6)
              FROM sys_tenant WHERE code = #{tenantCode}
            ON DUPLICATE KEY UPDATE refund_policy.id = refund_policy.id
            """)
    void seedPolicy(String tenantCode, String title, int days, String terms);

    record OrderView(long id, String orderNumber, String item, String status, long amountCents, long customerUserId,
                     Instant createdAt) {}
    record LogisticsView(String orderNumber, String carrier, String trackingNumber, String status, String description,
                         Instant updatedAt) {}
    record RefundPolicy(String code, String title, int returnWindowDays, String terms) {}
    record CustomerOrder(String orderNumber, String item, String status, long amountCents, Instant createdAt,
                         String carrier, String trackingNumber, String logisticsStatus, String logisticsDescription) {}
}
