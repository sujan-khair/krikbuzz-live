package com.krikbuzz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.MatchDtos.InningsScore;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.service.ScorecardService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScorecardServiceTest {

    private final ScorecardService service = new ScorecardService(new ObjectMapper());

    private BallEvent ball(int seq, String batter, String bowler, int runsBat, int runsExtra,
                           boolean legal, String extraType, boolean wicket, String wicketType) {
        BallEvent b = new BallEvent();
        b.setMatchId("demo");
        b.setSeq(seq);
        b.setInnings(1);
        b.setOverNum(1);
        b.setBatter(batter);
        b.setNonStriker("Y. Jaiswal");
        b.setBowler(bowler);
        b.setRunsBat(runsBat);
        b.setRunsExtra(runsExtra);
        b.setTotalRuns(runsBat + runsExtra);
        b.setLegalBall(legal);
        b.setExtraType(extraType);
        b.setWicket(wicket);
        b.setWicketType(wicketType);
        b.setDismissedPlayer(wicket ? batter : null);
        b.setBadge(wicket ? "W" : ("WIDE".equals(extraType) ? "WD" : String.valueOf(runsBat)));
        return b;
    }

    @Test
    void legalBallsOnlyIncrementOversAndWidesDoNotCountAsBatterBalls() {
        List<BallEvent> balls = List.of(
                ball(1, "R. Sharma", "M. Starc", 4, 0, true, null, false, null),
                ball(2, "R. Sharma", "M. Starc", 0, 1, false, "WIDE", false, null), // illegal
                ball(3, "R. Sharma", "M. Starc", 6, 0, true, null, false, null),
                ball(4, "R. Sharma", "M. Starc", 0, 0, true, null, true, "CAUGHT")
        );

        InningsScore score = service.buildInningsScore(1, "India", "Australia", balls);

        assertEquals(11, score.runs());
        assertEquals(1, score.wickets());
        assertEquals(3, score.legalBalls());
        assertEquals("0.3", score.overs());
        assertEquals(1, score.extras());
        assertEquals(22.0, score.runRate());

        // R. Sharma faced 3 legal balls (wide excluded)
        assertEquals(10, score.batters().get(0).runs());
        assertEquals(3, score.batters().get(0).balls());
        assertEquals(1, score.batters().get(0).fours());
        assertEquals(1, score.batters().get(0).sixes());
        assertTrue(score.batters().get(0).out());
    }
}
