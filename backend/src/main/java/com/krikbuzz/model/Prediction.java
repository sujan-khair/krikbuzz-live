package com.krikbuzz.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "predictions",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_pred_match_user_innings_over",
        columnNames = {"match_id", "user_id", "cycle_number", "innings", "over_num"}
    ),
    indexes = @Index(name = "idx_pred_match", columnList = "match_id, cycle_number, innings, over_num")
)
public class Prediction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 120)
    private String userName;

    @Column(name = "cycle_number", nullable = false)
    private int cycleNumber = 1;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_num", nullable = false)
    private int overNum;

    @Column(nullable = false, length = 10)
    private String bucket; // 0-5, 6-10, 11+

    @Column(nullable = false)
    private boolean scored = false;

    private Integer actualRuns;

    @Column(length = 10)
    private String actualBucket;

    @Column(nullable = false)
    private int pointsAwarded = 0;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public int getCycleNumber() { return cycleNumber; }
    public void setCycleNumber(int cycleNumber) { this.cycleNumber = cycleNumber; }
    public int getInnings() { return innings; }
    public void setInnings(int innings) { this.innings = innings; }
    public int getOverNum() { return overNum; }
    public void setOverNum(int overNum) { this.overNum = overNum; }
    public String getBucket() { return bucket; }
    public void setBucket(String bucket) { this.bucket = bucket; }
    public boolean isScored() { return scored; }
    public void setScored(boolean scored) { this.scored = scored; }
    public Integer getActualRuns() { return actualRuns; }
    public void setActualRuns(Integer actualRuns) { this.actualRuns = actualRuns; }
    public String getActualBucket() { return actualBucket; }
    public void setActualBucket(String actualBucket) { this.actualBucket = actualBucket; }
    public int getPointsAwarded() { return pointsAwarded; }
    public void setPointsAwarded(int pointsAwarded) { this.pointsAwarded = pointsAwarded; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
