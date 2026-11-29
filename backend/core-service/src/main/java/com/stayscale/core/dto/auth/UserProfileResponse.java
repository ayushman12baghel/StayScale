package com.stayscale.core.dto.auth;

import java.time.Instant;

public record UserProfileResponse(
        String id,
        String email,
        String fullName,
        String role,
        String experimentId,
        String experimentVariant,
        int experimentBucket,
        Instant createdAt
) {}
