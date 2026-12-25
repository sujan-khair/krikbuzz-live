package com.krikbuzz.config;

import com.krikbuzz.service.RealtimePublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.adapter.MessageListenerAdapter;

@Configuration
@ConditionalOnProperty(name = "krikbuzz.redis.enabled", havingValue = "true")
public class RedisConfig {
    private static final Logger log = LoggerFactory.getLogger(RedisConfig.class);

    @Bean
    public ChannelTopic krikbuzzTopic(@Value("${krikbuzz.redis.channel:krikbuzz:events}") String channel) {
        return new ChannelTopic(channel);
    }

    @Bean
    public MessageListenerAdapter messageListenerAdapter(RealtimePublisher realtimePublisher) {
        return new MessageListenerAdapter(realtimePublisher, "onRedisMessage");
    }

    @Bean
    public RedisMessageListenerContainer redisContainer(
            RedisConnectionFactory connectionFactory,
            MessageListenerAdapter listenerAdapter,
            ChannelTopic krikbuzzTopic) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(listenerAdapter, krikbuzzTopic);
        log.info("Redis Pub/Sub subscriber enabled on channel '{}'", krikbuzzTopic.getTopic());
        return container;
    }
}
