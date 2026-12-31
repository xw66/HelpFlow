package com.helpflow.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

@Service
public class Outbox {
    private static final Logger log = LoggerFactory.getLogger(Outbox.class);
    private final OutboxMapper events;
    private final Notifications notices;
    private final ObjectMapper json;

    Outbox(OutboxMapper events, Notifications notices, ObjectMapper json) {
        this.events = events;
        this.notices = notices;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void index(long tenant, long version) {
        events.enqueue(tenant, "DOCUMENT_INDEX", version, "{}");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void advice(long tenant, long ticket) {
        events.enqueue(tenant, "TICKET_ADVICE", ticket, "{}");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void notice(long tenant, Long user, long ticket, String kind, String content) {
        try {
            events.enqueue(tenant, "NOTIFY", ticket, json.writeValueAsString(new Delivery(user, kind, content)));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("通知序列化失败", failure);
        }
    }

    @Transactional
    public boolean publish(DefaultMQProducer producer) {
        var event = events.next();
        if (event == null) return false;
        String id = Long.toString(event.id());
        try {
            var sent = producer.send(new Message(QueueRuntime.TOPIC, event.kind(), id, id.getBytes(StandardCharsets.UTF_8)));
            if (sent.getSendStatus() != SendStatus.SEND_OK) throw new IllegalStateException(sent.getSendStatus().name());
        } catch (Exception failure) {
            int delay = Math.min(60, 1 << Math.min(6, event.attempts()));
            events.defer(event.id(), Instant.now().plusSeconds(delay));
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("RocketMQ publish deferred. event={} cause={}", event.id(), failure.getClass().getSimpleName());
            return true;
        }
        events.published(event.id());
        return true;
    }

    @Transactional
    public void deliver(long id) {
        var event = events.lock(id);
        if (event.handledAt() != null) return;
        try {
            Delivery payload = json.readValue(event.payload(), Delivery.class);
            Instant now = Instant.now();
            if (payload.userId() == null) {
                notices.addForAdministrators(event.tenantId(), event.entityId(), payload.kind(), payload.content(), now);
            } else {
                notices.add(event.tenantId(), payload.userId(), event.entityId(), payload.kind(), payload.content(), now);
            }
            events.handled(event.id());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无效的通知事件载荷", failure);
        }
    }

    private record Delivery(Long userId, String kind, String content) {}
}
