package com.krikbuzz.controller;

import com.krikbuzz.dto.MatchDtos.BallDto;
import com.krikbuzz.dto.SimulateDtos.SimulateRequest;
import com.krikbuzz.model.Match;
import com.krikbuzz.service.MatchSimulatorService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/matches/{id}/simulate")
public class AdminController {
    private final MatchSimulatorService simulatorService;

    public AdminController(MatchSimulatorService simulatorService) {
        this.simulatorService = simulatorService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> simulate(
            @PathVariable String id,
            @RequestBody(required = false) SimulateRequest request) {
        String action = (request == null || request.action() == null) ? "ball" : request.action().trim().toLowerCase();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("matchId", id);
        res.put("action", action);

        switch (action) {
            case "pause" -> {
                Match m = simulatorService.setPaused(id, true);
                res.put("paused", m.isSimulatorPaused());
            }
            case "resume" -> {
                Match m = simulatorService.setPaused(id, false);
                res.put("paused", m.isSimulatorPaused());
            }
            case "reset" -> {
                Match m = simulatorService.resetCycle(id);
                res.put("cycleNumber", m.getCycleNumber());
                res.put("status", m.getStatus());
            }
            default -> {
                BallDto ball = simulatorService.simulateNextBall(id, request == null ? null : request.outcome());
                res.put("ball", ball);
            }
        }
        return res;
    }
}
