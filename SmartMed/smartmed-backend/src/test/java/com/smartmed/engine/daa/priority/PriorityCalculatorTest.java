package com.smartmed.engine.daa.priority;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class PriorityCalculatorTest {

    private final PriorityCalculator calc = new PriorityCalculator();

    private static PriorityInputs in(long stock, long reorder, double rate, Criticality c, BatchExpiry... b) {
        return new PriorityInputs(stock, reorder, rate, c, List.of(b));
    }

    @Test void stockUrgencyIsNormalised() {
        assertEquals(1.0, PriorityCalculator.stockUrgency(0, 100));
        assertEquals(0.5, PriorityCalculator.stockUrgency(100, 100), 1e-9);
        assertEquals(0.0, PriorityCalculator.stockUrgency(200, 100), 1e-9);
        assertEquals(0.0, PriorityCalculator.stockUrgency(5000, 100));
    }

    @Test void consumptionUrgencyUsesDaysOfCover() {
        assertEquals(0.0, calc.consumptionUrgency(100, 0));
        assertEquals(1.0, calc.consumptionUrgency(0, 5));
        assertEquals(0.5, calc.consumptionUrgency(70, 10), 1e-9);   // 7 days of 14-day horizon
        assertEquals(0.0, calc.consumptionUrgency(1000, 10), 1e-9);
    }

    @Test void expiryRiskWeighsProximityByQuantity() {
        assertEquals(0.0, PriorityCalculator.expiryRisk(List.of()));
        assertEquals(0.0, PriorityCalculator.expiryRisk(List.of(new BatchExpiry(10, 90))));
        assertEquals(1.0, PriorityCalculator.expiryRisk(List.of(new BatchExpiry(10, -3))), 1e-9);
        assertEquals(0.5, PriorityCalculator.expiryRisk(List.of(new BatchExpiry(10, 15))), 1e-9);
        // half the stock expires today (risk 1), half is safe -> 0.5
        assertEquals(0.5, PriorityCalculator.expiryRisk(List.of(new BatchExpiry(50, 0), new BatchExpiry(50, 200))), 1e-9);
    }

    @Test void scoreIsWeightedSumOnZeroToHundredScale() {
        PriorityBreakdown worst = calc.calculate(in(0, 100, 10, Criticality.CRITICAL, new BatchExpiry(0, -1)));
        // stock=1, consumption=1, criticality=1, expiry=0 (no quantity) -> 100*(0.4+0.25+0.2)=85
        assertEquals(85.0, worst.score(), 1e-9);
        PriorityBreakdown calm = calc.calculate(in(1000, 100, 1, Criticality.LOW, new BatchExpiry(1000, 300)));
        assertEquals(100 * 0.20 * 0.25, calm.score(), 1e-9);
    }

    @Test void weightsAreNormalisedAndConfigurable() {
        PriorityCalculator onlyStock = new PriorityCalculator(new PriorityWeights(5, 0, 0, 0));
        assertEquals(100.0, onlyStock.calculate(in(0, 10, 0, Criticality.LOW)).score(), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> new PriorityWeights(0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new PriorityWeights(-1, 1, 1, 1));
    }

    @Test void moreUrgentMedicineScoresHigher() {
        double urgent = calc.calculate(in(10, 100, 20, Criticality.CRITICAL, new BatchExpiry(10, 5))).score();
        double relaxed = calc.calculate(in(150, 100, 2, Criticality.LOW, new BatchExpiry(150, 200))).score();
        assertTrue(urgent > relaxed);
    }

    @Test void workedExampleFromTheDocumentation() {
        // documentation/architecture/priority-scoring.md: Insulin, CRITICAL, reorder 80, stock 22, 12/day, expiry in 60 days
        PriorityBreakdown b = calc.calculate(in(22, 80, 12, Criticality.CRITICAL, new BatchExpiry(22, 60)));
        assertEquals(0.8625, b.stockUrgency(), 1e-9);
        assertEquals(1 - (22.0 / 12) / 14, b.consumptionUrgency(), 1e-9);
        assertEquals(0.0, b.expiryRisk(), 1e-9);
        assertEquals(76.23, b.score(), 0.005);
    }

    @Test void supplierLeadTimeIsNotAnInput() {
        // compile-time guarantee: PriorityInputs has no lead-time component
        assertEquals(5, PriorityInputs.class.getRecordComponents().length);
    }
}
