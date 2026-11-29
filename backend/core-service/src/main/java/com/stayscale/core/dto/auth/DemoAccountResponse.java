package com.stayscale.core.dto.auth;

public record DemoAccountResponse(
        String userId,
        String email,
        String fullName,
        String demoPassword,
        String experimentVariant,
        int experimentBucket,
        String rankingStrategy
) {}
