package com.krikbuzz.controller;

import com.krikbuzz.dto.AskDtos.AskRequest;
import com.krikbuzz.dto.AskDtos.AskResponse;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.Match;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.MatchService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/matches/{id}/ask")
public class AskController {
    private final MatchRepository matchRepository;
    private final MatchService matchService;
    private final AiService aiService;

    public AskController(MatchRepository matchRepository,
                         MatchService matchService,
                         AiService aiService) {
        this.matchRepository = matchRepository;
        this.matchService = matchService;
        this.aiService = aiService;
    }

    @PostMapping
    public AskResponse ask(@PathVariable String id, @Valid @RequestBody AskRequest request) {
        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        ScorecardDto sc = matchService.getScorecard(id);
        List<BallEvent> cycleBalls = matchService.getCurrentCycleBalls(match);
        return aiService.askMatch(sc, cycleBalls, request.question());
    }
}
