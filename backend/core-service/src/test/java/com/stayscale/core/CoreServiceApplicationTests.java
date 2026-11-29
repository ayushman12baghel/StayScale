package com.stayscale.core;

import com.stayscale.core.config.TraceIdFilter;
import com.stayscale.core.controller.HotelSearchController;
import com.stayscale.core.dto.CitySummaryResponse;
import com.stayscale.core.exception.GlobalExceptionHandler;
import com.stayscale.core.exception.InvalidSearchException;
import com.stayscale.core.exception.RateLimitExceededException;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter.RateLimitDecision;
import com.stayscale.core.service.HotelCatalogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class CoreServiceApplicationTests {

    @Mock
    private HotelCatalogService catalogService;

    @Mock
    private TokenBucketRateLimiter rateLimiter;

    @Test
    void controllerReturnsCitiesAndTraceIdHeader() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                        new HotelSearchController(catalogService, rateLimiter, new ExperimentService("ranking_v2")))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new TraceIdFilter())
                .build();

        when(catalogService.listCities()).thenReturn(List.of(
                new CitySummaryResponse("Goa", "India", 16, 340_000L, "INR",
                        "/images/hotels/goa-resort.jpg", "Sun & Sea", 15.54, 73.75)
        ));

        mockMvc.perform(get("/api/v1/hotels/cities"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$[0].city").value("Goa"))
                .andExpect(jsonPath("$[0].hotelCount").value(16));
    }

    @Test
    void returnsRfc7807ProblemDetailOnInvalidDates() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                        new HotelSearchController(catalogService, rateLimiter, new ExperimentService("ranking_v2")))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new TraceIdFilter())
                .build();

        when(rateLimiter.consumeOrThrow(eq("search"), any()))
                .thenReturn(new RateLimitDecision(true, 20, 19, 0L, 2.0, false));
        when(catalogService.searchHotels(any(), any(), any(), any(), anyInt(), anyInt(),
                any(), any(), any(), any(), any(), anyInt(), anyInt(), any()))
                .thenThrow(new InvalidSearchException("checkOut date must be strictly after checkIn date"));

        mockMvc.perform(get("/api/v1/hotels/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Search Parameters"))
                .andExpect(jsonPath("$.detail").value("checkOut date must be strictly after checkIn date"))
                .andExpect(jsonPath("$.traceId").exists());
    }

    @Test
    void returns429WithRetryAfterWhenSearchRateLimitExceeded() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                        new HotelSearchController(catalogService, rateLimiter, new ExperimentService("ranking_v2")))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new TraceIdFilter())
                .build();

        when(rateLimiter.consumeOrThrow(eq("search"), any()))
                .thenThrow(new RateLimitExceededException("Bucket exhausted", 3L, 20, 0));

        mockMvc.perform(get("/api/v1/hotels/search").param("city", "Goa"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(header().string("X-RateLimit-Limit", "20"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.title").value("Rate Limit Exceeded"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(3));
    }
}
