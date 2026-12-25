package com.krikbuzz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.AskDtos.AskResponse;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.Match;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.ScorecardService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiServiceTest {

    @Test
    void moderatesAbusiveMessagesAndAllowsCleanMessages() {
        AiService ai = new AiService(null, null, null, new ObjectMapper());
        assertTrue(ai.moderateChat("you stupid idiot match fixer").flagged());
        assertFalse(ai.moderateChat("What a cracking cover drive by Kohli!").flagged());
    }

    @Test
    void refusesOutOfScopeQuestionsAndAnswersGroundedTopScorer() {
        ObjectMapper mapper = new ObjectMapper();
        ScorecardService scService = new ScorecardService(mapper);
        AiService ai = new AiService(null, null, null, mapper);

        Match m = new Match();
        m.setId("demo");
        m.setTitle("IND vs AUS");
        m.setTeamA("India"); m.setTeamAShort("IND");
        m.setTeamB("Australia"); m.setTeamBShort("AUS");
        m.setVenue("Wankhede");
        m.setCurrentInnings(1);
        m.setOversLimit(5);

        BallEvent b = new BallEvent();
        b.setMatchId("demo"); b.setSeq(1); b.setInnings(1); b.setOverNum(1); b.setOverLabel("0.1");
        b.setBatter("V. Kohli"); b.setNonStriker("R. Sharma"); b.setBowler("M. Starc");
        b.setRunsBat(6); b.setTotalRuns(6); b.setLegalBall(true); b.setBadge("6");
        b.setCommentary("SIX by Kohli");

        ScorecardDto sc = scService.buildScorecard(m, List.of(b), List.of());

        AskResponse answer = ai.askMatch(sc, List.of(b), "Who is the top scorer?");
        assertFalse(answer.refused());
        assertTrue(answer.answer().contains("V. Kohli"));
        assertTrue(answer.answer().contains("6"));

        AskResponse refused = ai.askMatch(sc, List.of(b), "What is the weather forecast tomorrow?");
        assertTrue(refused.refused());
        assertTrue(refused.grounded());
    }

    @Test
    void numericGroundingValidatorRejectsHallucinatedStats() {
        String facts = "Bat(India) V. Kohli: 42(28) 4s=4 6s=2 SR=150.00\nInnings 1: India 98/3 in 8.0 ov (RR 12.25)";
        assertTrue(AiService.isGroundedNumbers("V. Kohli leads with 42 runs off 28 balls (SR 150.0).", facts));
        assertFalse(AiService.isGroundedNumbers("V. Kohli leads with 78 runs off 28 balls.", facts));
        assertFalse(AiService.isGroundedNumbers("India's run rate is 15.75.", facts));
    }
}
