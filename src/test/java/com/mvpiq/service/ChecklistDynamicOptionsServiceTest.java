package com.mvpiq.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChecklistDynamicOptionsServiceTest {
    @Test
    void rejectsUnapprovedSqlWithoutExecutingIt() {
        EntityManager entityManager = mock(EntityManager.class);
        ChecklistDynamicOptionsService service = new ChecklistDynamicOptionsService();
        service.entityManager = entityManager;
        service.objectMapper = new ObjectMapper();

        assertTrue(service.getDynamicOptions("SQL", "DELETE FROM users").isEmpty());
        verifyNoInteractions(entityManager);
    }

    @Test
    void permitsOnlyReviewedBasketballReferenceQuery() {
        EntityManager entityManager = mock(EntityManager.class);
        Query query = mock(Query.class);
        ChecklistDynamicOptionsService service = new ChecklistDynamicOptionsService();
        service.entityManager = entityManager;
        service.objectMapper = new ObjectMapper();

        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(java.util.Collections.singletonList(new Object[]{"U16", "Under 16", 1}));

        var options = service.getDynamicOptions("SQL",
                "SELECT bc.code  AS value_code, bc.organization || ' - ' || bc.\"name\" AS value_label FROM public.basket_categories bc;");

        assertEquals(1, options.size());
        assertEquals("U16", options.get(0).getValueCode());
        verify(entityManager).createNativeQuery(anyString());
    }
}
