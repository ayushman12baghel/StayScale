package com.stayscale.core.experiment;

/**
 * Deterministic A/B experiment variants for StayScale search ranking.
 *
 * <ul>
 *   <li>{@link #CONTROL}: Strict lowest dynamic price ranking.</li>
 *   <li>{@link #TREATMENT}: Composite Deal Score balancing price, guest rating, cancellation flexibility, and breakfast.</li>
 * </ul>
 */
public enum ExperimentVariant {
    CONTROL("Price-First Baseline"),
    TREATMENT("Composite Deal Score");

    private final String label;

    ExperimentVariant(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
