package cl.duoc.pedidos360.orders.config;

import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Tópicos de Kafka que produce el microservicio, leídos de {@code pedidos360.kafka} en application.yml.
 * Ninguna otra clase escribe nombres ni parámetros de tópicos en el código.
 */
@Validated
@ConfigurationProperties("pedidos360.kafka")
public record KafkaStreamingProperties(boolean enabled, @Valid @NotNull Topics topics) {

    public record Topics(@Valid @NotNull TopicSpec ordersEvents) {
    }

    /**
     * Definición de un tópico: particiones (paralelismo máximo de cada consumer group), factor de replicación
     * y configuración propia del flujo (retención, cleanup policy, min.insync.replicas...).
     */
    public record TopicSpec(@NotBlank String name,
                            @Min(1) @Max(50) int partitions,
                            @Min(1) @Max(5) int replicas,
                            Map<String, String> configs) {

        public TopicSpec {
            configs = configs == null ? Map.of() : Map.copyOf(configs);
        }
    }
}
