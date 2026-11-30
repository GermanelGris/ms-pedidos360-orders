package cl.duoc.pedidos360.orders.streaming;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import cl.duoc.pedidos360.orders.dto.OrderResponse;
import cl.duoc.pedidos360.orders.dto.RequestUser;
import cl.duoc.pedidos360.orders.event.OrderChangedEvent;

/**
 * Evento publicado en el tópico {@code pedidos360.orders.events} (JSON). Es el contrato con los consumidores:
 * se versiona con {@code schemaVersion} y solo lleva los datos del pedido que necesita la analítica.
 *
 * @param type          ORDER_CREATED u ORDER_STATUS_CHANGED
 * @param previousStatus null cuando el pedido se crea
 */
public record OrderStreamEvent(int schemaVersion,
                               String eventId,
                               Type type,
                               Instant occurredAt,
                               String source,
                               String traceId,
                               String correlationId,
                               Actor actor,
                               String previousStatus,
                               OrderSnapshot order) {

    public static final int SCHEMA_VERSION = 1;

    public enum Type { ORDER_CREATED, ORDER_STATUS_CHANGED }

    public record Actor(String id, String name, List<String> roles) {
    }

    public record OrderSnapshot(Long id, String customerId, String customerName, String status, BigDecimal total,
                                Instant createdAt, Instant deliveredAt, Long leadTimeMinutes, List<Item> items) {
    }

    public record Item(Long productId, String productName, int quantity, BigDecimal unitPrice, BigDecimal subtotal) {
    }

    /** Clave del mensaje: el id del pedido. Kafka la usa para elegir la partición. */
    public String key() {
        return String.valueOf(order.id());
    }

    static OrderStreamEvent from(OrderChangedEvent event, String eventId, String traceId, Instant now, String source) {
        OrderResponse order = event.order();
        Type type = event.previousStatus() == null ? Type.ORDER_CREATED : Type.ORDER_STATUS_CHANGED;
        List<Item> items = order.items() == null ? List.of() : order.items().stream()
                .map(i -> new Item(i.productId(), i.productName(), i.quantity(), i.unitPrice(), i.subtotal()))
                .toList();
        OrderSnapshot snapshot = new OrderSnapshot(order.id(), order.customerId(), order.customerName(),
                order.status().name(), order.total(), order.createdAt(), order.deliveredAt(), order.leadTimeMinutes(),
                items);
        return new OrderStreamEvent(SCHEMA_VERSION, eventId, type, now, source, traceId, "order-" + order.id(),
                actor(event.actor()), event.previousStatus() == null ? null : event.previousStatus().name(), snapshot);
    }

    private static Actor actor(RequestUser user) {
        return user == null ? null : new Actor(user.id(), user.name(), user.roles());
    }
}
