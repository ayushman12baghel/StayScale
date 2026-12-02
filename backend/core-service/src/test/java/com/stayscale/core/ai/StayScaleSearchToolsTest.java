package com.stayscale.core.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StayScaleSearchToolsTest {

    @Test
    void toolAnnotationHasReturnDirectAndCapturesSanitizedFilters() throws Exception {
        Method m = StayScaleSearchTools.class.getMethod(
                "applyHotelSearchFilters",
                String.class, String.class, String.class, String.class,
                Integer.class, Integer.class, Long.class, Double.class,
                Integer.class, List.class, String.class
        );
        Tool toolAnn = m.getAnnotation(Tool.class);
        assertNotNull(toolAnn, "Expected Spring AI @Tool annotation");
        assertTrue(toolAnn.returnDirect(), "returnDirect=true keeps single-turn LLM latency low");
        assertEquals("applyHotelSearchFilters", toolAnn.name());

        LocalDate today = LocalDate.now();
        StayScaleSearchTools tools = new StayScaleSearchTools(today, new SearchFilterSanitizer(), new ObjectMapper());
        String json = tools.applyHotelSearchFilters(
                "Bangalore", null,
                today.plusDays(2).toString(), today.plusDays(5).toString(),
                3, 1, 7500L, 8.5, 4,
                List.of("swimming pool", "wifi"), "price_asc"
        );

        assertNotNull(tools.getCapturedFilters());
        assertEquals("Bengaluru", tools.getCapturedFilters().city());
        assertEquals(750_000L, tools.getCapturedFilters().maxPriceMinor());
        assertEquals(List.of("Pool", "Free WiFi"), tools.getCapturedFilters().amenities());
        assertTrue(json.contains("Bengaluru"));
    }
}
