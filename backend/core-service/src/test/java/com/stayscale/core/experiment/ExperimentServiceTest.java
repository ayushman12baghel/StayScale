package com.stayscale.core.experiment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExperimentServiceTest {

    private final ExperimentService service = new ExperimentService("ranking_v2");

    @Test
    void murmer3AssignmentIsDeterministicAcrossCalls() {
        var first = service.assignRanking("usr_demo_ayush");
        var second = service.assignRanking("usr_demo_ayush");

        assertEquals(first.variant(), second.variant());
        assertEquals(first.bucket(), second.bucket());
        assertTrue(first.bucket() >= 0 && first.bucket() < 100);
    }

    @Test
    void murmer3DistributesThousandUsersBalancedBetweenControlAndTreatment() {
        int controlCount = 0;
        int treatmentCount = 0;

        for (int i = 0; i < 1000; i++) {
            var assignment = service.assignRanking("usr_sim_" + i);
            if (assignment.variant() == ExperimentVariant.CONTROL) {
                controlCount++;
            } else {
                treatmentCount++;
            }
        }

        assertTrue(controlCount >= 400 && controlCount <= 600,
                "Expected balanced CONTROL cohort near 50%, got " + controlCount);
        assertTrue(treatmentCount >= 400 && treatmentCount <= 600,
                "Expected balanced TREATMENT cohort near 50%, got " + treatmentCount);
    }

    @Test
    void seededDemoTravelersMapToOppositeAbCohorts() {
        var ayush = service.assignRanking("usr_demo_ayush");
        var priya = service.assignRanking("usr_demo_priya");

        assertEquals(ExperimentVariant.CONTROL, ayush.variant());
        assertEquals(ExperimentVariant.TREATMENT, priya.variant());
    }
}
