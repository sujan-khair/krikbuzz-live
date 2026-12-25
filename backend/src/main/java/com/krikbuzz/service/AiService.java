package com.krikbuzz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.AskDtos.AskResponse;
import com.krikbuzz.dto.MatchDtos.BatterStat;
import com.krikbuzz.dto.MatchDtos.BowlerStat;
import com.krikbuzz.dto.MatchDtos.InningsScore;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.InningsSummary;
import com.krikbuzz.repository.BallEventRepository;
import com.krikbuzz.repository.InningsSummaryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Grounded AI Service for:
 *  1) Non-blocking 1-line ball commentary (never blocks live WebSocket fan-out)
 *  2) Grounded "Ask the match" Q&A with strict anti-hallucination guardrails
 *  3) Chat moderation returning block decision + reason (mapped to HTTP 422)
 *  4) Innings Summary with 3 data-backed highlights (G2)
 *
 * Uses Gemini REST API when krikbuzz.ai.api-key is configured; otherwise uses
 * a deterministic grounded engine with zero risk of invented statistics.
 */
@Service
public class AiService {
    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    private static final Pattern ABUSE_PATTERN = Pattern.compile(
            "\\b(idiot|stupid|moron|loser|bastard|bitch|fuck|fucking|shit|asshole|dick|slut|whore|" +
            "chutiya|madarchod|bhenchod|behenchod|harami|kutta|kamina|sala|randi|gandu|mc|bc|" +
            "kill yourself|kys|die|trash player|match fixer|terrorist|scam|hate you|shut up)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern OUT_OF_SCOPE_PATTERN = Pattern.compile(
            "\\b(weather|rain|temperature|forecast|umpires|umpire|ticket|tickets|prize|salary|net worth|" +
            "wife|girlfriend|married|age|height|birthday|world cup|next match|yesterday|last year|" +
            "stock|bitcoin|crypto|election|president|prime minister|movie|recipe|code|python|" +
            "who will win|predict the winner|betting|odds|fixed)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final BallEventRepository ballEventRepository;
    private final InningsSummaryRepository inningsSummaryRepository;
    private final RealtimePublisher realtimePublisher;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${krikbuzz.ai.api-key:}")
    private String apiKey;

    @Value("${krikbuzz.ai.model:gemini-3.8-flash}")
    private String model;

    @Value("${krikbuzz.ai.timeout-ms:4000}")
    private int timeoutMs;

    public AiService(BallEventRepository ballEventRepository,
                     InningsSummaryRepository inningsSummaryRepository,
                     RealtimePublisher realtimePublisher,
                     ObjectMapper objectMapper) {
        this.ballEventRepository = ballEventRepository;
        this.inningsSummaryRepository = inningsSummaryRepository;
        this.realtimePublisher = realtimePublisher;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    // ------------------------------------------------------------------
    // 1. Instant grounded fallback commentary (attached synchronously so
    //    every ball arrives immediately with crisp commentary)
    // ------------------------------------------------------------------
    public String instantCommentary(BallEvent b) {
        if (b.isWicket()) {
            String type = b.getWicketType() != null ? b.getWicketType().toLowerCase().replace('_', ' ') : "out";
            return b.getBowler() + " strikes! " + b.getDismissedPlayer() + " is " + type + " on " + b.getOverLabel() + ".";
        }
        if ("WIDE".equals(b.getExtraType())) {
            return "Wide ball from " + b.getBowler() + " — " + b.getTotalRuns() + " extra run(s) added.";
        }
        if ("NO_BALL".equals(b.getExtraType())) {
            return "No-ball by " + b.getBowler() + "! " + b.getTotalRuns() + " run(s) scored, free delivery ahead.";
        }
        return switch (b.getRunsBat()) {
            case 6 -> "MASSIVE SIX! " + b.getBatter() + " clears the ropes off " + b.getBowler() + "!";
            case 4 -> "FOUR! " + b.getBatter() + " finds the boundary off " + b.getBowler() + ".";
            case 3 -> "Three runs taken cleanly by " + b.getBatter() + " off " + b.getBowler() + ".";
            case 2 -> "Good running — " + b.getBatter() + " picks up 2 off " + b.getBowler() + ".";
            case 1 -> "Single taken by " + b.getBatter() + " off " + b.getBowler() + ", keeping the strike ticking.";
            default -> "Dot ball — tight line from " + b.getBowler() + " to " + b.getBatter() + ".";
        };
    }

    // ------------------------------------------------------------------
    // 2. Async LLM commentary enrichment (NEVER blocks live ball fan-out)
    // ------------------------------------------------------------------
    @Async("aiExecutor")
    public void enrichBallCommentaryAsync(Long ballId) {
        if (!hasLlmKey()) {
            return; // Instant grounded commentary is already live!
        }
        try {
            Optional<BallEvent> opt = ballEventRepository.findById(ballId);
            if (opt.isEmpty()) return;
            BallEvent b = opt.get();

            String prompt = String.format(
                    "Write EXACTLY ONE energetic cricket commentary sentence (max 20 words) using ONLY these facts. Do not invent any extra stats, fielding positions, speeds, or distances.\n" +
                    "Over: %s | Batter: %s | Bowler: %s | Runs off bat: %d | Extra: %s | Total runs: %d | Wicket: %s (%s)",
                    b.getOverLabel(), b.getBatter(), b.getBowler(), b.getRunsBat(),
                    b.getExtraType() == null ? "none" : b.getExtraType(),
                    b.getTotalRuns(), b.isWicket(), b.getWicketType() == null ? "none" : b.getWicketType()
            );

            String llmLine = callGemini(prompt);
            if (llmLine != null && !llmLine.isBlank()) {
                String clean = llmLine.replaceAll("[\\r\\n]+", " ").trim();
                if (clean.length() > 260) clean = clean.substring(0, 260);
                b.setCommentary(clean);
                b.setAiGenerated(true);
                ballEventRepository.save(b);

                Map<String, Object> patch = new LinkedHashMap<>();
                patch.put("type", "commentary_update");
                patch.put("matchId", b.getMatchId());
                patch.put("seq", b.getSeq());
                patch.put("commentary", clean);
                patch.put("aiGenerated", true);
                realtimePublisher.publish(b.getMatchId(), patch);
            }
        } catch (Exception e) {
            log.debug("Async AI commentary fallback kept: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 3. Chat moderation (blocks abuse with HTTP 422)
    // ------------------------------------------------------------------
    public ModerationResult moderateChat(String text) {
        if (text == null || text.isBlank()) {
            return new ModerationResult(true, "Empty message not allowed");
        }
        String trimmed = text.trim();
        if (ABUSE_PATTERN.matcher(trimmed).find()) {
            return new ModerationResult(true, "Abusive or disrespectful language is not permitted in fan chat.");
        }
        // Excessive repeated characters / spam check
        if (trimmed.matches(".*(.)\\1{9,}.*")) {
            return new ModerationResult(true, "Message flagged as repetitive spam.");
        }
        // Optional LLM moderation pass if API key is set
        if (hasLlmKey()) {
            try {
                String prompt = "Classify this cricket fan chat message for harassment, hate speech, profanity, or threats. " +
                        "Reply ONLY with 'ALLOW' or 'BLOCK: <short reason>'. Message: \"" + trimmed + "\"";
                String out = callGemini(prompt);
                if (out != null && out.trim().toUpperCase().startsWith("BLOCK")) {
                    String reason = out.contains(":") ? out.substring(out.indexOf(':') + 1).trim()
                            : "Flagged by AI content moderation";
                    return new ModerationResult(true, reason);
                }
            } catch (Exception e) {
                log.debug("LLM moderation skipped due to error: {}", e.getMessage());
            }
        }
        return new ModerationResult(false, "clean");
    }

    // ------------------------------------------------------------------
    // 4. Grounded "Ask the match" Q&A (zero hallucinations!)
    // ------------------------------------------------------------------
    public AskResponse askMatch(ScorecardDto sc, List<BallEvent> cycleBalls, String question) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) {
            return new AskResponse("Please ask a question about this match.", true, true, "guardrail", List.of());
        }

        // Strict refusal for questions outside stored match data
        if (OUT_OF_SCOPE_PATTERN.matcher(q).find()) {
            return new AskResponse(
                    "I can only answer questions using the live ball-by-ball data recorded for " + sc.title() +
                    ". I don't have data for that question (such as weather, forecasts, off-field details, or future outcomes).",
                    true, true, "grounded-guardrail", List.of("scope-check: out-of-scope")
            );
        }

        if (cycleBalls.isEmpty()) {
            return new AskResponse(
                    "No deliveries have been bowled yet in the current match cycle of " + sc.title() + ".",
                    true, true, "grounded-engine", List.of("balls_count=0")
            );
        }

        String factsBlock = buildFactsContext(sc, cycleBalls);
        List<String> factsList = Arrays.stream(factsBlock.split("\\n"))
                .filter(s -> !s.isBlank()).limit(10).toList();

        // If live LLM key is configured, use strict grounded prompt
        if (hasLlmKey()) {
            try {
                String prompt = "You are Krikbuzz Live's match analyst. Answer the fan's question using ONLY the verified match facts below. " +
                        "NEVER invent, extrapolate, or guess any number, stat, player, or event not listed in the facts. " +
                        "If the facts cannot answer the question, explicitly say the match data does not contain that information. " +
                        "Keep the answer concise (1-3 sentences).\n\nVERIFIED MATCH FACTS:\n" + factsBlock +
                        "\n\nQUESTION: " + q;
                String ans = callGemini(prompt);
                if (ans != null && !ans.isBlank()) {
                    String trimmedAns = ans.trim();
                    if (isGroundedNumbers(trimmedAns, factsBlock)) {
                        return new AskResponse(trimmedAns, true, false, model, factsList);
                    }
                    log.warn("Rejected LLM answer containing ungrounded numbers; falling back to deterministic engine.");
                }
            } catch (Exception e) {
                log.debug("LLM Ask failed, using deterministic grounded engine: {}", e.getMessage());
            }
        }

        return deterministicAnswer(sc, cycleBalls, q, factsList);
    }

    private AskResponse deterministicAnswer(ScorecardDto sc, List<BallEvent> cycleBalls, String rawQuestion, List<String> factsList) {
        String q = rawQuestion.toLowerCase();

        // Collect all batters & bowlers across both innings
        List<BatterStat> allBatters = new ArrayList<>();
        allBatters.addAll(sc.innings1().batters());
        allBatters.addAll(sc.innings2().batters());

        List<BowlerStat> allBowlers = new ArrayList<>();
        allBowlers.addAll(sc.innings1().bowlers());
        allBowlers.addAll(sc.innings2().bowlers());

        InningsScore active = sc.currentInnings() == 2 ? sc.innings2() : sc.innings1();

        // Top scorer / highest runs
        if (q.contains("top scorer") || q.contains("highest scorer") || q.contains("most runs") || q.contains("leading scorer") || q.contains("best batter") || q.contains("best batsman")) {
            Optional<BatterStat> top = allBatters.stream().max(Comparator.comparingInt(BatterStat::runs));
            if (top.isPresent()) {
                BatterStat b = top.get();
                return new AskResponse(
                        String.format("The top scorer so far is %s with %d runs off %d balls (%d fours, %d sixes, SR %.2f).",
                                b.name(), b.runs(), b.balls(), b.fours(), b.sixes(), b.strikeRate()),
                        true, false, "grounded-engine", factsList
                );
            }
        }

        // Most wickets / best bowler / top wicket taker
        if (q.contains("wicket taker") || q.contains("most wickets") || q.contains("top bowler") || q.contains("best bowler") || q.contains("leading bowler")) {
            Optional<BowlerStat> top = allBowlers.stream()
                    .max(Comparator.comparingInt(BowlerStat::wickets)
                            .thenComparing(Comparator.comparingDouble(BowlerStat::economy).reversed()));
            if (top.isPresent()) {
                BowlerStat bw = top.get();
                return new AskResponse(
                        String.format("The leading wicket-taker is %s with %d wicket(s) for %d runs in %s overs (economy %.2f).",
                                bw.name(), bw.wickets(), bw.runsConceded(), bw.overs(), bw.economy()),
                        true, false, "grounded-engine", factsList
                );
            }
        }

        // Sixes / fours / boundaries
        if (q.contains("six") || q.contains("four") || q.contains("boundar")) {
            int totalSixes = allBatters.stream().mapToInt(BatterStat::sixes).sum();
            int totalFours = allBatters.stream().mapToInt(BatterStat::fours).sum();
            Optional<BatterStat> sixKing = allBatters.stream().max(Comparator.comparingInt(BatterStat::sixes));
            String leader = sixKing.filter(s -> s.sixes() > 0)
                    .map(s -> " Most sixes: " + s.name() + " (" + s.sixes() + ").").orElse("");
            return new AskResponse(
                    String.format("So far in this match, %d fours and %d sixes have been hit (%d total boundaries).%s",
                            totalFours, totalSixes, totalFours + totalSixes, leader),
                    true, false, "grounded-engine", factsList
            );
        }

        // Run rate / required run rate / target
        if (q.contains("run rate") || q.contains("rrr") || q.contains("crr") || q.contains("target") || q.contains("need")) {
            String msg = String.format("Current score: %s %d/%d in %s overs (CRR %.2f).",
                    active.battingTeam(), active.runs(), active.wickets(), active.overs(), active.runRate());
            if (sc.target() != null) {
                msg += String.format(" Target is %d; %s need %d runs in %d balls (RRR %.2f).",
                        sc.target(), active.battingTeam(), sc.runsNeeded(), sc.ballsRemaining(), sc.requiredRunRate());
            }
            return new AskResponse(msg, true, false, "grounded-engine", factsList);
        }

        // Last ball / last over / recent
        if (q.contains("last ball") || q.contains("recent") || q.contains("latest")) {
            BallEvent last = cycleBalls.get(cycleBalls.size() - 1);
            return new AskResponse(
                    String.format("Latest delivery (seq #%d, %s): %s to %s — %s",
                            last.getSeq(), last.getOverLabel(), last.getBowler(), last.getBatter(), last.getCommentary()),
                    true, false, "grounded-engine", factsList
            );
        }

        // Specific player lookup
        for (BatterStat b : allBatters) {
            String first = b.name().toLowerCase().split(" ")[0];
            String last = b.name().toLowerCase().contains(" ") ? b.name().toLowerCase().substring(b.name().lastIndexOf(' ') + 1) : b.name().toLowerCase();
            if (q.contains(b.name().toLowerCase()) || q.contains(last) || (first.length() > 3 && q.contains(first))) {
                return new AskResponse(
                        String.format("%s has scored %d runs off %d balls (%d fours, %d sixes, SR %.2f) — %s.",
                                b.name(), b.runs(), b.balls(), b.fours(), b.sixes(), b.strikeRate(),
                                b.out() ? b.dismissal() : "not out"),
                        true, false, "grounded-engine", factsList
                );
            }
        }
        for (BowlerStat bw : allBowlers) {
            String last = bw.name().toLowerCase().contains(" ") ? bw.name().toLowerCase().substring(bw.name().lastIndexOf(' ') + 1) : bw.name().toLowerCase();
            if (q.contains(bw.name().toLowerCase()) || q.contains(last)) {
                return new AskResponse(
                        String.format("%s bowling figures: %d/%d in %s overs (economy %.2f).",
                                bw.name(), bw.wickets(), bw.runsConceded(), bw.overs(), bw.economy()),
                        true, false, "grounded-engine", factsList
                );
            }
        }

        // General score / summary
        if (q.contains("score") || q.contains("summary") || q.contains("status") || q.contains("happening") || q.contains("match")) {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("%s: %s %d/%d (%s ov, RR %.2f)",
                    sc.title(), sc.innings1().battingTeam(), sc.innings1().runs(), sc.innings1().wickets(),
                    sc.innings1().overs(), sc.innings1().runRate()));
            if (sc.innings2().legalBalls() > 0 || sc.currentInnings() == 2) {
                sb.append(String.format(" | %s %d/%d (%s ov, RR %.2f)",
                        sc.innings2().battingTeam(), sc.innings2().runs(), sc.innings2().wickets(),
                        sc.innings2().overs(), sc.innings2().runRate()));
            }
            sb.append(String.format(". Current partnership: %d runs off %d balls.",
                    sc.partnershipRuns(), sc.partnershipBalls()));
            return new AskResponse(sb.toString(), true, false, "grounded-engine", factsList);
        }

        // Strict refusal if no grounded answer matches
        return new AskResponse(
                "I couldn't find that specific detail in the stored ball-by-ball data for this match. " +
                "Try asking about the current score, top scorer, leading wicket-taker, run rate, boundaries, last ball, or a player currently in the match.",
                true, true, "grounded-guardrail", factsList
        );
    }

    // ------------------------------------------------------------------
    // 5. G2: AI Innings Summary with exactly 3 grounded highlights
    // ------------------------------------------------------------------
    public InningsSummary generateInningsSummary(String matchId, int cycleNumber, InningsScore inn) {
        String headline = String.format("%s finish on %d/%d in %s overs (RR %.2f)",
                inn.battingTeam(), inn.runs(), inn.wickets(), inn.overs(), inn.runRate());

        List<String> highlights = new ArrayList<>();
        inn.batters().stream().max(Comparator.comparingInt(BatterStat::runs)).ifPresent(top ->
                highlights.add(String.format("Top Batter: %s smashed %d (%d) with %d×4 and %d×6 (SR %.1f).",
                        top.name(), top.runs(), top.balls(), top.fours(), top.sixes(), top.strikeRate()))
        );
        inn.bowlers().stream()
                .max(Comparator.comparingInt(BowlerStat::wickets)
                        .thenComparing(Comparator.comparingDouble(BowlerStat::economy).reversed()))
                .ifPresent(bw ->
                        highlights.add(String.format("Pick of the Bowlers: %s took %d/%d in %s overs (Econ %.2f).",
                                bw.name(), bw.wickets(), bw.runsConceded(), bw.overs(), bw.economy()))
                );
        int fours = inn.batters().stream().mapToInt(BatterStat::fours).sum();
        int sixes = inn.batters().stream().mapToInt(BatterStat::sixes).sum();
        highlights.add(String.format("Boundary & Extras Pulse: %d fours, %d sixes, and %d extras in the innings.",
                fours, sixes, inn.extras()));

        while (highlights.size() < 3) {
            highlights.add("Total team score: " + inn.runs() + "/" + inn.wickets() + " across " + inn.overs() + " overs.");
        }

        try {
            InningsSummary summary = new InningsSummary();
            summary.setMatchId(matchId);
            summary.setCycleNumber(cycleNumber);
            summary.setInnings(inn.innings());
            summary.setBattingTeam(inn.battingTeam());
            summary.setHeadline(headline);
            summary.setHighlightsJson(objectMapper.writeValueAsString(highlights.subList(0, 3)));
            return inningsSummaryRepository.save(summary);
        } catch (Exception e) {
            log.warn("Could not persist innings summary: {}", e.getMessage());
            return null;
        }
    }

    private String buildFactsContext(ScorecardDto sc, List<BallEvent> cycleBalls) {
        StringBuilder sb = new StringBuilder();
        sb.append("Match: ").append(sc.title()).append(" at ").append(sc.venue()).append("\n");
        sb.append("Innings 1: ").append(sc.innings1().battingTeam()).append(" ")
          .append(sc.innings1().runs()).append("/").append(sc.innings1().wickets())
          .append(" in ").append(sc.innings1().overs()).append(" ov (RR ").append(sc.innings1().runRate()).append(")\n");
        if (sc.innings2().legalBalls() > 0 || sc.currentInnings() == 2) {
            sb.append("Innings 2: ").append(sc.innings2().battingTeam()).append(" ")
              .append(sc.innings2().runs()).append("/").append(sc.innings2().wickets())
              .append(" in ").append(sc.innings2().overs()).append(" ov (RR ").append(sc.innings2().runRate()).append(")\n");
        }
        if (sc.target() != null) {
            sb.append("Target: ").append(sc.target()).append(", Needed: ").append(sc.runsNeeded())
              .append(" off ").append(sc.ballsRemaining()).append(" balls (RRR ").append(sc.requiredRunRate()).append(")\n");
        }
        for (BatterStat b : sc.innings1().batters()) {
            sb.append("Bat(").append(sc.innings1().battingTeam()).append(") ").append(b.name())
              .append(": ").append(b.runs()).append("(").append(b.balls()).append(") 4s=").append(b.fours())
              .append(" 6s=").append(b.sixes()).append(" SR=").append(b.strikeRate()).append("\n");
        }
        for (BatterStat b : sc.innings2().batters()) {
            sb.append("Bat(").append(sc.innings2().battingTeam()).append(") ").append(b.name())
              .append(": ").append(b.runs()).append("(").append(b.balls()).append(") 4s=").append(b.fours())
              .append(" 6s=").append(b.sixes()).append(" SR=").append(b.strikeRate()).append("\n");
        }
        for (BowlerStat bw : sc.innings1().bowlers()) {
            sb.append("Bowl(").append(sc.innings1().bowlingTeam()).append(") ").append(bw.name())
              .append(": ").append(bw.wickets()).append("/").append(bw.runsConceded())
              .append(" in ").append(bw.overs()).append(" ov (Econ ").append(bw.economy()).append(")\n");
        }
        for (BowlerStat bw : sc.innings2().bowlers()) {
            sb.append("Bowl(").append(sc.innings2().bowlingTeam()).append(") ").append(bw.name())
              .append(": ").append(bw.wickets()).append("/").append(bw.runsConceded())
              .append(" in ").append(bw.overs()).append(" ov (Econ ").append(bw.economy()).append(")\n");
        }
        sb.append("Total balls recorded in cycle: ").append(cycleBalls.size()).append("\n");
        return sb.toString();
    }

    private boolean hasLlmKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    private String callGemini(String prompt) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + apiKey;
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of("temperature", 0.2, "maxOutputTokens", 180)
        );
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
            JsonNode root = objectMapper.readTree(resp.body());
            return root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText(null);
        }
        return null;
    }

    /**
     * Post-generation anti-hallucination guardrail: extracts numeric tokens from
     * an LLM response and verifies every non-trivial figure appears in the
     * authoritative factsBlock derived from stored BallEvent records.
     */
    public static boolean isGroundedNumbers(String answer, String factsBlock) {
        if (answer == null || answer.isBlank()) return false;
        Set<String> allowed = new HashSet<>();
        java.util.regex.Matcher factMatcher = Pattern.compile("\\d+(?:\\.\\d+)?").matcher(factsBlock == null ? "" : factsBlock);
        while (factMatcher.find()) {
            String token = factMatcher.group();
            allowed.add(token);
            // Also allow rounded integer or 1-decimal form of decimal stats (e.g. 12.00 -> 12 or 12.0)
            if (token.contains(".")) {
                try {
                    double d = Double.parseDouble(token);
                    allowed.add(String.valueOf((int) Math.round(d)));
                    allowed.add(String.format(Locale.US, "%.1f", d));
                    allowed.add(String.format(Locale.US, "%.2f", d));
                } catch (NumberFormatException ignored) {}
            }
        }
        // Small structural ordinals / counts used in phrasing (e.g. "1st innings", "2 wickets", "top 3")
        allowed.addAll(Set.of("0", "1", "2", "3"));

        java.util.regex.Matcher ansMatcher = Pattern.compile("\\d+(?:\\.\\d+)?").matcher(answer);
        while (ansMatcher.find()) {
            String num = ansMatcher.group();
            if (!allowed.contains(num)) {
                return false;
            }
        }
        return true;
    }

    public record ModerationResult(boolean flagged, String reason) {}
}
