package cl.duoc.pedidos360.orders.streaming;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import cl.duoc.pedidos360.orders.config.KafkaStreamingProperties;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent;

/**
 * Productor Kafka: publica cada {@link OrderChangedEvent} confirmado en {@code pedidos360.orders.events}.
 *
 * <ul>
 *   <li>Solo después del commit: un pedido revertido nunca llega al tópico.</li>
 *   <li>Key = id del pedido: sus eventos quedan en una sola partición, en el orden en que ocurrieron.</li>
 *   <li>Headers {@code eventType}, {@code eventId}, {@code traceId} y {@code source} para filtrar y trazar sin
 *       deserializar el cuerpo.</li>
 *   <li>Envío asíncrono con acks=all e idempotencia (application.yml); el resultado (partición/offset o error)
 *       queda en el log. Un broker caído no revierte el pedido ni rompe la respuesta HTTP.</li>
 * </ul>
 *
 * Complementa (no reemplaza) a los publicadores de RabbitMQ: RabbitMQ lleva comandos de trabajo y eventos para
 * report/audit; Kafka guarda el historial reproducible de eventos para la analítica en tiempo real.
 */
@Component
@ConditionalOnProperty(name = "pedidos360.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OrderStreamProducer {

    static final String HEADER_TYPE = "eventType";
    static final String HEADER_EVENT_ID = "eventId";
    static final String HEADER_TRACE_ID = "traceId";
    static final String HEADER_SOURCE = "source";

    private static final Logger log = LoggerFactory.getLogger(OrderStreamProducer.class);

    private final KafkaTemplate<String, OrderStreamEvent> kafka;
    private final String topic;
    private final String source;

    public OrderStreamProducer(KafkaTemplate<String, OrderStreamEvent> kafka, KafkaStreamingProperties properties,
                               @Value("${spring.application.name}") String source) {
        this.kafka = kafka;
        this.topic = properties.topics().ordersEvents().name();
        this.source = source;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChangedEvent event) {
        publish(OrderStreamEvent.from(event, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                Instant.now(), source));
    }

    CompletableFuture<SendResult<String, OrderStreamEvent>> publish(OrderStreamEvent event) {
        ProducerRecord<String, OrderStreamEvent> record = new ProducerRecord<>(topic, null, event.key(), event,
                headers(event));
        try {
            return kafka.send(record).whenComplete((result, error) -> {
                if (error == null) {
                    log.info("Evento {} del pedido #{} publicado en {}-{}@{}", event.type(), event.order().id(),
                            topic, result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                } else {
                    log.error("Kafka no confirmó el evento {} ({}) del pedido #{}: {}", event.type(),
                            event.eventId(), event.order().id(), error.getMessage());
                }
            });
        } catch (RuntimeException ex) {
            // Sin metadata del clúster (brokers caídos) send() falla al vencer max.block.ms
            log.error("No fue posible publicar en Kafka el evento {} del pedido #{}: {}", event.type(),
                    event.order().id(), ex.getMessage());
            return CompletableFuture.failedFuture(ex);
        }
    }

    private List<Header> headers(OrderStreamEvent event) {
        return List.of(
                header(HEADER_TYPE, event.type().name()),
                header(HEADER_EVENT_ID, event.eventId()),
                header(HEADER_TRACE_ID, event.traceId()),
                header(HEADER_SOURCE, event.source()));
    }

    private static Header header(String name, String value) {
        return new RecordHeader(name, value == null ? null : value.getBytes(StandardCharsets.UTF_8));
    }
}
