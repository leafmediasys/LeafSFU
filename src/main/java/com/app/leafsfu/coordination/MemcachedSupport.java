package com.app.leafsfu.coordination;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.spy.memcached.CASResponse;
import net.spy.memcached.CASValue;
import net.spy.memcached.MemcachedClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "true")
public class MemcachedSupport {

    @Bean(destroyMethod = "shutdown")
    MemcachedClient memcachedClient(
            @Value("${sfu.memcached.host}") String host,
            @Value("${sfu.memcached.port}") int port) throws IOException {
        return new MemcachedClient(new InetSocketAddress(host, port));
    }

    @Bean
    public MemcachedStore memcachedStore(MemcachedClient client) {
        return new MemcachedStore(client);
    }

    @Bean
    public MemcachedIndex memcachedIndex(MemcachedStore store, tools.jackson.databind.ObjectMapper objectMapper) {
        return new MemcachedIndex(store, objectMapper);
    }

    public static final class MemcachedStore {
        private static final long OPERATION_TIMEOUT_SECONDS = 5;

        private final MemcachedClient client;

        private MemcachedStore(MemcachedClient client) {
            this.client = client;
        }

        public String get(String key) {
            Object value = client.get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof String text) {
                return text;
            }
            throw new IllegalStateException("Unexpected non-string value stored for Memcached key " + key);
        }

        public boolean add(String key, int expirationSeconds, String value) {
            return await(client.add(key, expirationSeconds, value), "add " + key);
        }

        public void set(String key, int expirationSeconds, String value) {
            if (!await(client.set(key, expirationSeconds, value), "set " + key)) {
                throw new IllegalStateException("Memcached rejected set for key " + key);
            }
        }

        public void delete(String key) {
            await(client.delete(key), "delete " + key);
        }

        public CASValue<Object> gets(String key) {
            return client.gets(key);
        }

        public CASResponse cas(String key, long casId, int expirationSeconds, String value) {
            return client.cas(key, casId, expirationSeconds, value);
        }

        private static boolean await(Future<Boolean> result, String operation) {
            try {
                Boolean succeeded = result.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                return Boolean.TRUE.equals(succeeded);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted during Memcached " + operation, exception);
            } catch (ExecutionException | TimeoutException exception) {
                throw new IllegalStateException("Memcached " + operation + " failed", exception);
            }
        }
    }
}
