package com.krikbuzz.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "ball_events",
    uniqueConstraints = @UniqueConstraint(name = "uk_match_seq", columnNames = {"match_id", "seq"}),
    indexes = {
        @Index(name = "idx_ball_match_seq", columnList = "match_id, seq"),
        @Index(name = "idx_ball_match_innings_over", columnList = "match_id, innings, over_num")
    }
)
public class BallEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(nullable = false)
    private int seq;

    @Column(nullable = false)
    private int cycleNumber = 1;

    @Column(nullable = false)
    private int innings;

    /** 1-indexed over number (e.g., 1 for 0.1..0.6, 2 for 1.1..1.6) */
    @Column(name = "over_num", nullable = false)
    private int overNum;

    /** Legal ball number within the over (1..6), or 0/current for extras */
    @Column(nullable = false)
    private int ballInOver;

    @Column(nullable = false, length = 12)
    private String overLabel;

    @Column(nullable = false, length = 80)
    private String battingTeam;

    @Column(nullable = false, length = 80)
    private String bowlingTeam;

    @Column(nullable = false, length = 80)
    private String batter;

    @Column(nullable = false, length = 80)
    private String nonStriker;

    @Column(nullable = false, length = 80)
    private String bowler;

    @Column(nullable = false)
    private int runsBat;

    @Column(nullable = false)
    private int runsExtra;

    @Column(nullable = false)
    private int totalRuns;

    @Column(nullable = false)
    private boolean legalBall = true;

    @Column(length = 24)
    private String extraType; // WIDE, NO_BALL, BYE, LEG_BYE, or null

    @Column(nullable = false)
    private boolean wicket = false;

    @Column(length = 120)
    private String wicketType; // CAUGHT, BOWLED, LBW, RUN_OUT, STUMPED

    @Column(length = 80)
    private String dismissedPlayer;

    @Column(nullable = false, length = 20)
    private String badge; // 0, 1, 2, 3, 4, 6, W, WD, NB

    @Column(length = 512)
    private String commentary;

    @Column(nullable = false)
    private boolean aiGenerated = false;

    @Column(nullable = false)
    private Instant timestamp = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public int getSeq() { return seq; }
    public void setSeq(int seq) { this.seq = seq; }
    public int getCycleNumber() { return cycleNumber; }
    public void setCycleNumber(int cycleNumber) { this.cycleNumber = cycleNumber; }
    public int getInnings() { return innings; }
    public void setInnings(int innings) { this.innings = innings; }
    public int getOverNum() { return overNum; }
    public void setOverNum(int overNum) { this.overNum = overNum; }
    public int getBallInOver() { return ballInOver; }
    public void setBallInOver(int ballInOver) { this.ballInOver = ballInOver; }
    public String getOverLabel() { return overLabel; }
    public void setOverLabel(String overLabel) { this.overLabel = overLabel; }
    public String getBattingTeam() { return battingTeam; }
    public void setBattingTeam(String battingTeam) { this.battingTeam = battingTeam; }
    public String getBowlingTeam() { return bowlingTeam; }
    public void setBowlingTeam(String bowlingTeam) { this.bowlingTeam = bowlingTeam; }
    public String getBatter() { return batter; }
    public void setBatter(String batter) { this.batter = batter; }
    public String getNonStriker() { return nonStriker; }
    public void setNonStriker(String nonStriker) { this.nonStriker = nonStriker; }
    public String getBowler() { return bowler; }
    public void setBowler(String bowler) { this.bowler = bowler; }
    public int getRunsBat() { return runsBat; }
    public void setRunsBat(int runsBat) { this.runsBat = runsBat; }
    public int getRunsExtra() { return runsExtra; }
    public void setRunsExtra(int runsExtra) { this.runsExtra = runsExtra; }
    public int getTotalRuns() { return totalRuns; }
    public void setTotalRuns(int totalRuns) { this.totalRuns = totalRuns; }
    public boolean isLegalBall() { return legalBall; }
    public void setLegalBall(boolean legalBall) { this.legalBall = legalBall; }
    public String getExtraType() { return extraType; }
    public void setExtraType(String extraType) { this.extraType = extraType; }
    public boolean isWicket() { return wicket; }
    public void setWicket(boolean wicket) { this.wicket = wicket; }
    public String getWicketType() { return wicketType; }
    public void setWicketType(String wicketType) { this.wicketType = wicketType; }
    public String getDismissedPlayer() { return dismissedPlayer; }
    public void setDismissedPlayer(String dismissedPlayer) { this.dismissedPlayer = dismissedPlayer; }
    public String getBadge() { return badge; }
    public void setBadge(String badge) { this.badge = badge; }
    public String getCommentary() { return commentary; }
    public void setCommentary(String commentary) { this.commentary = commentary; }
    public boolean isAiGenerated() { return aiGenerated; }
    public void setAiGenerated(boolean aiGenerated) { this.aiGenerated = aiGenerated; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}
