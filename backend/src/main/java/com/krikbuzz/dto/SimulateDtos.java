package com.krikbuzz.dto;

public class SimulateDtos {
    /**
     * Optional admin overrides when calling POST /api/matches/:id/simulate.
     * action: "ball" (default), "pause", "resume", "reset"
     * outcome: "0", "1", "2", "3", "4", "6", "W", "WD", "NB" (optional forced outcome)
     */
    public record SimulateRequest(
            String action,
            String outcome
    ) {}
}
