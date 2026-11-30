package com.app.leafsfu.coordination;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafsfu.coordination.MemcachedSupport.MemcachedStore;
import net.spy.memcached.CASResponse;
import net.spy.memcached.CASValue;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MemcachedIndexTest {

    private final MemcachedStore store = mock(MemcachedStore.class);
    private final MemcachedIndex index = new MemcachedIndex(store, JsonMapper.builder().build());

    @Test
    void createsIndexWhenAbsent() {
        when(store.gets("sfu:nodes")).thenReturn(null);
        when(store.add("sfu:nodes", 0, "[\"node-a\"]")).thenReturn(true);

        index.add("sfu:nodes", "node-a");

        verify(store).add("sfu:nodes", 0, "[\"node-a\"]");
    }

    @Test
    void retriesCompareAndSwapAfterConcurrentUpdate() {
        when(store.gets("sfu:nodes"))
                .thenReturn(new CASValue<>(1L, "[]"))
                .thenReturn(new CASValue<>(2L, "[\"node-a\"]"));
        when(store.cas("sfu:nodes", 1L, 0, "[\"node-b\"]")).thenReturn(CASResponse.EXISTS);
        when(store.cas("sfu:nodes", 2L, 0, "[\"node-a\",\"node-b\"]")).thenReturn(CASResponse.OK);

        index.add("sfu:nodes", "node-b");

        verify(store).cas("sfu:nodes", 1L, 0, "[\"node-b\"]");
        verify(store).cas("sfu:nodes", 2L, 0, "[\"node-a\",\"node-b\"]");
    }

    @Test
    void doesNotDuplicateAnExistingIndexEntry() {
        when(store.gets("sfu:nodes")).thenReturn(new CASValue<>(1L, "[\"node-a\"]"));

        index.add("sfu:nodes", "node-a");

        verify(store, never()).cas("sfu:nodes", 1L, 0, "[\"node-a\"]");
    }

    @Test
    void rejectsMalformedIndexData() {
        when(store.get("sfu:nodes")).thenReturn("not-json");

        assertThrows(IllegalStateException.class, () -> index.get("sfu:nodes"));
    }

    @Test
    void returnsEmptyIndexWhenKeyDoesNotExist() {
        when(store.get("sfu:nodes")).thenReturn(null);

        assertEquals(java.util.List.of(), index.get("sfu:nodes"));
    }
}
