package com.helpflow.notification;

import com.helpflow.knowledge.KnowledgeWorker;
import com.helpflow.ticket.TicketAdvisor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
@ConditionalOnProperty(name = "helpflow.rocketmq.enabled", matchIfMissing = true)
class QueueRuntime {
    static final String TOPIC = "helpflow-events";
    private static final Logger log = LoggerFactory.getLogger(QueueRuntime.class);
    private final DefaultMQProducer producer = new DefaultMQProducer("helpflow-publishers");
    private final DefaultMQPushConsumer consumer = new DefaultMQPushConsumer("helpflow-consumers");
    private final Outbox outbox;
    private final OutboxMapper events;
    private final KnowledgeWorker indexing;
    private final TicketAdvisor advisor;

    QueueRuntime(@Value("${helpflow.rocketmq.nameserver}") String address, Outbox outbox,
                 OutboxMapper events, KnowledgeWorker indexing, TicketAdvisor advisor) {
        this.outbox = outbox;
        this.events = events;
        this.indexing = indexing;
        this.advisor = advisor;
        producer.setNamesrvAddr(address);
        producer.setSendMsgTimeout(3_000);
        producer.setRetryTimesWhenSendFailed(0);
        consumer.setNamesrvAddr(address);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeThreadMin(2);
        consumer.setConsumeThreadMax(4);
        consumer.setMaxReconsumeTimes(6);
    }

    @PostConstruct
    void start() throws MQClientException {
        producer.start();
        try {
            consumer.subscribe(TOPIC, "*");
            consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> consume(messages.getFirst()));
            consumer.start();
        } catch (MQClientException failed) {
            producer.shutdown();
            throw failed;
        }
    }

    @Scheduled(fixedDelay = 450, initialDelay = 3000)
    void dispatch() {
        for (int i = 0; i < 8 && outbox.publish(producer); i++) {
            // Each dispatch transaction claims and publishes one row.
        }
    }

    private ConsumeConcurrentlyStatus consume(MessageExt message) {
        long id;
        try {
            id = Long.parseLong(new String(message.getBody(), StandardCharsets.UTF_8));
        } catch (NumberFormatException invalid) {
            log.warn("Discarded malformed RocketMQ event identifier");
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }
        try {
            var event = events.event(id);
            if (event == null || event.handledAt() != null) return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            switch (event.kind()) {
                case "NOTIFY" -> outbox.deliver(id);
                case "TICKET_ADVICE" -> {
                    advisor.process(event.tenantId(), event.entityId());
                    events.handled(id);
                }
                case "DOCUMENT_INDEX" -> {
                    if (!indexing.process(event.tenantId(), event.entityId())) {
                        return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                    }
                    events.handled(id);
                }
                default -> throw new IllegalStateException("未注册的消息类型");
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException failure) {
            log.warn("RocketMQ consumption deferred. event={} attempt={} cause={}",
                    id, message.getReconsumeTimes(), failure.getClass().getSimpleName());
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }

    @PreDestroy
    void stop() {
        consumer.shutdown();
        producer.shutdown();
    }
}
