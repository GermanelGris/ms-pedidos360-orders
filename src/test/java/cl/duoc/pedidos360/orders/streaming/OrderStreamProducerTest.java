package cl.duoc.pedidos360.orders.streaming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import cl.duoc.pedidos360.orders.config.KafkaStreamingProperties;
import cl.duoc.pedidos360.orders.config.KafkaStreamingProperties.TopicSpec;
import cl.duoc.pedidos360.orders.dto.RequestUser;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent;
import cl.duoc.pedidos360.orders.dto.OrderResponse;
import cl.duoc.pedidos360.orders.model.OrderStatus;

class OrderStreamProducerTest {

    static final KafkaStreamingProperties PROPERTIES = new KafkaStreamingProperties(true,
            new KafkaStreamingProperties.Topics(new TopicSpec("pedidos360.orders.events", 3, 3, Map.of())));

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, OrderStreamEvent> kafka = mock(KafkaTemplate.class);
    private final OrderStreamProducer producer = new OrderStreamProducer(kafka, PROPERTIES, "ms-pedidos360-orders");
    private final RequestUser operador = new RequestUser("op-1", "Operador Uno", List.of("Operador"));

    @Test
    @SuppressWarnings("unchecked")
    void publicaConKeyDelPedidoYHeadersDeTrazabilidad() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<SendResult<String, OrderStreamEvent>>());

        producer.onOrderChanged(new OrderChangedEvent(order(OrderStatus.ACEPTADO),
                OrderStatus.CREADO, operador));

        ArgumentCaptor<ProducerRecord<String, OrderStreamEvent>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(captor.capture());
        ProducerRecord<String, OrderStreamEvent> record = captor.getValue();

        assertThat(record.topic()).isEqualTo("pedidos360.orders.events");
        assertThat(record.key()).isEqualTo("7");
        assertThat(record.partition()).as("la partición la decide el hash de la key").isNull();

        OrderStreamEvent event = record.value();
        assertThat(event.schemaVersion()).isEqualTo(OrderStreamEvent.SCHEMA_VERSION);
        assertThat(event.type()).isEqualTo(OrderStreamEvent.Type.ORDER_STATUS_CHANGED);
        assertThat(event.previousStatus()).isEqualTo("CREADO");
        assertThat(event.order().status()).isEqualTo("ACEPTADO");
        assertThat(event.order().items()).hasSize(1);
        assertThat(event.actor().name()).isEqualTo("Operador Uno");
        assertThat(event.correlationId()).isEqualTo("order-7");

        assertThat(header(record, OrderStreamProducer.HEADER_TYPE)).isEqualTo("ORDER_STATUS_CHANGED");
        assertThat(header(record, OrderStreamProducer.HEADER_EVENT_ID)).isEqualTo(event.eventId());
        assertThat(header(record, OrderStreamProducer.HEADER_SOURCE)).isEqualTo("ms-pedidos360-orders");
    }

    @Test
    @SuppressWarnings("unchecked")
    void pedidoNuevoEsOrderCreatedSinEstadoAnterior() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<SendResult<String, OrderStreamEvent>>());

        producer.onOrderChanged(new OrderChangedEvent(order(OrderStatus.CREADO), null, null));

        ArgumentCaptor<ProducerRecord<String, OrderStreamEvent>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(captor.capture());
        assertThat(captor.getValue().value().type()).isEqualTo(OrderStreamEvent.Type.ORDER_CREATED);
        assertThat(captor.getValue().value().previousStatus()).isNull();
        assertThat(captor.getValue().value().actor()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void brokersCaidosNoRompenElFlujoDelPedido() {
        when(kafka.send(any(ProducerRecord.class))).thenThrow(new KafkaException("Topic not present in metadata"));

        assertThatCode(() -> producer.onOrderChanged(
                new OrderChangedEvent(order(OrderStatus.CREADO), null, operador)))
                .doesNotThrowAnyException();
    }

    @Test
    @SuppressWarnings("unchecked")
    void errorAsincronoQuedaEnElFuturoSinPropagarse() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("NOT_ENOUGH_REPLICAS")));

        CompletableFuture<?> result = producer.publish(OrderStreamEvent.from(
                new OrderChangedEvent(order(OrderStatus.CREADO), null, operador),
                "evt-1", "trace-1", Instant.now(), "ms-pedidos360-orders"));

        assertThat(result).isCompletedExceptionally();
    }

    static OrderResponse order(OrderStatus status) {
        return new OrderResponse(7L, "cliente-1", "Cliente Uno", status, Set.of(), new BigDecimal("17980"),
                Instant.now(), Instant.now(), null, null,
                List.of(new OrderResponse.Item(1L, "Pizza", 2, new BigDecimal("8990"), new BigDecimal("17980"))));
    }

    private static String header(ProducerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
