package com.app.leafsfu.coordination;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.spy.memcached.CASResponse;
import net.spy.memcached.CASValue;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

public class MemcachedIndex {
    private static final int MAX_CAS_ATTEMPTS = 100;

    private final MemcachedSupport.MemcachedStore store;
    private final ObjectMapper objectMapper;

    MemcachedIndex(MemcachedSupport.MemcachedStore store, ObjectMapper objectMapper) {
        this.store = store;
        this.objectMapper = objectMapper;
    }

    public List<String> get(String key) {
        String value = store.get(key);
        return value == null ? List.of() : deserialize(value, key);
    }

    public void add(String key, String value) {
        update(key, value, true);
    }

    public void remove(String key, String value) {
        update(key, value, false);
    }

    private void update(String key, String value, boolean add) {
        for (int attempt = 0; attempt < MAX_CAS_ATTEMPTS; attempt++) {
            CASValue<Object> current = store.gets(key);
            if (current == null) {
                if (!add || store.add(key, 0, serialize(List.of(value)))) {
                    return;
                }
                continue;
            }

            if (!(current.getValue() instanceof String json)) {
                throw new IllegalStateException("Unexpected index value stored for Memcached key " + key);
            }
            List<String> entries = new ArrayList<>(deserialize(json, key));
            if (add && entries.contains(value)) {
                return;
            }
            boolean changed = add ? entries.add(value) : entries.remove(value);
            if (!changed) {
                return;
            }

            CASResponse response = store.cas(key, current.getCas(), 0, serialize(entries));
            if (response == CASResponse.OK) {
                return;
            }
        }
        throw new IllegalStateException("Could not update Memcached index " + key + " after CAS retries");
    }

    private String serialize(List<String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize Memcached index", exception);
        }
    }

    private List<String> deserialize(String value, String key) {
        try {
            String[] entries = objectMapper.readValue(value, String[].class);
            return Arrays.asList(entries);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid Memcached index for key " + key, exception);
        }
    }
}
