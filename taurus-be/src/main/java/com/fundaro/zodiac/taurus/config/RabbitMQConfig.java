package com.fundaro.zodiac.taurus.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The queue of the uploaded PDFs. Its only consumer is the {@code @RabbitListener} on
 * {@link com.fundaro.zodiac.taurus.rabbitmq.Receiver}, with the container of Spring Boot: one PDF at a time, and a
 * rejected message goes to the dead letter queue ({@code spring.rabbitmq.listener.simple.default-requeue-rejected}).
 * A second container on the same queue converted two PDFs at once, doubling the load of the worker.
 */
@Configuration
public class RabbitMQConfig {

    public static final String topicExchangeName = "taurus.rabbitmq";

    public static final String queueNameListener = "upload.files";

    @Bean
    public Queue queue() {
        return DeadLetterQueueConfiguration.workQueue(queueNameListener);
    }

    @Bean
    public TopicExchange exchange() {
        return new TopicExchange(topicExchangeName);
    }

    @Bean
    public Binding binding(Queue queue, TopicExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with(queueNameListener);
    }

}
