package com.stayscale.core.dto.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NaturalSearchRequest(
        @NotBlank(message = "Please enter a natural-language search query")
        @Size(min = 2, max = 300, message = "Query must be between 2 and 300 characters")
        String query,
        Integer page,
        Integer size
) {}
