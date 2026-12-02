package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;

import java.time.LocalDate;

/**
 * Strategy interface for natural-language travel query extraction across LLM providers
 * (Spring AI Ollama/Gemini @Tool execution) and our offline deterministic fallback.
 */
public interface NaturalQueryParser {

    ParseOutcome parse(String query, LocalDate today);

    record ParseOutcome(
            ParsedSearchFilters filters,
            String providerUsed,
            String modelName,
            boolean degradedMode
    ) {}
}
