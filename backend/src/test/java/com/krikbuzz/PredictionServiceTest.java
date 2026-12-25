package com.krikbuzz;

import com.krikbuzz.service.PredictionService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PredictionServiceTest {

    @Test
    void bucketMappingMatchesSpec() {
        assertEquals("0-5", PredictionService.bucketForRuns(0));
        assertEquals("0-5", PredictionService.bucketForRuns(5));
        assertEquals("6-10", PredictionService.bucketForRuns(6));
        assertEquals("6-10", PredictionService.bucketForRuns(10));
        assertEquals("11+", PredictionService.bucketForRuns(11));
        assertEquals("11+", PredictionService.bucketForRuns(24));
    }

    @Test
    void scoringAwards10ExactAnd3AdjacentAnd0Far() {
        assertEquals(10, PredictionService.computePoints("0-5", "0-5"));
        assertEquals(10, PredictionService.computePoints("6-10", "6-10"));
        assertEquals(10, PredictionService.computePoints("11+", "11+"));

        assertEquals(3, PredictionService.computePoints("0-5", "6-10"));
        assertEquals(3, PredictionService.computePoints("6-10", "0-5"));
        assertEquals(3, PredictionService.computePoints("6-10", "11+"));
        assertEquals(3, PredictionService.computePoints("11+", "6-10"));

        assertEquals(0, PredictionService.computePoints("0-5", "11+"));
        assertEquals(0, PredictionService.computePoints("11+", "0-5"));
    }
}
