package cl.duoc.pedidos360.orders.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Tópico que produce este microservicio. Al arrancar, KafkaAdmin lo crea si no existe (o le agrega particiones si
 * la configuración pide más); los mismos parámetros están en infra/kafka/topics.sh para crearlo sin la aplicación.
 *
 * <pre>
 * pedidos360.orders.events   3 particiones · RF 3 · cleanup.policy=delete · retención 7 días / 1 GiB por partición
 *                            key = id del pedido: todos los eventos de un pedido van a la misma partición (orden)
 * </pre>
 */
@Configuration
@ConditionalOnProperty(name = "pedidos360.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaTopicConfig {

    @Bean
    NewTopic ordersEventsTopic(KafkaStreamingProperties properties) {
        KafkaStreamingProperties.TopicSpec topic = properties.topics().ordersEvents();
        return TopicBuilder.name(topic.name())
                .partitions(topic.partitions())
                .replicas(topic.replicas())
                .configs(topic.configs())
                .build();
    }
}
