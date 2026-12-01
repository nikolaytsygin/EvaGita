package com.eva.evagita.messaging;

import com.eva.evagita.config.RabbitMQConfig;
import com.eva.evagita.event.TaskEvent;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;

@Component
public class TaskEventProducer {

    private static final Logger log =
            LoggerFactory.getLogger(TaskEventProducer.class);

    private final RabbitTemplate rabbitTemplate;

    public TaskEventProducer(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void send(TaskEvent event) {
        CorrelationData correlationData =
                new CorrelationData(event.eventId().toString());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.TASK_EXCHANGE,
                RabbitMQConfig.TASK_ROUTING_KEY,
                event,
                this::markPersistent,
                correlationData
        );

        correlationData.getFuture().whenComplete((confirm, failure) -> {
            if (failure != null
                    || confirm == null
                    || !confirm.ack()
                    || correlationData.getReturned() != null) {
                log.error(
                        "RabbitMQ event was not accepted eventId={} taskId={} type={} failure={} confirm={}",
                        event.eventId(),
                        event.taskId(),
                        event.type(),
                        failure,
                        confirm
                );
            }
        });
    }

    public boolean sendAndConfirm(TaskEvent event, long timeoutMillis) {
        CorrelationData correlationData = new CorrelationData(event.eventId().toString());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.TASK_EXCHANGE, RabbitMQConfig.TASK_ROUTING_KEY,
                event, this::markPersistent, correlationData);
        try {
            var confirm = correlationData.getFuture().get(timeoutMillis, TimeUnit.MILLISECONDS);
            return confirm != null && confirm.ack() && correlationData.getReturned() == null;
        } catch (Exception exception) {
            log.warn("RabbitMQ outbox publication did not confirm eventId={}", event.eventId());
            return false;
        }
    }

    private Message markPersistent(Message message) {
        message.getMessageProperties().setDeliveryMode(
                MessageDeliveryMode.PERSISTENT
        );
        return message;
    }
}
