package com.krikbuzz.service;

import com.krikbuzz.dto.ChatDtos.ChatListResponse;
import com.krikbuzz.dto.ChatDtos.ChatMessageDto;
import com.krikbuzz.model.ChatMessage;
import com.krikbuzz.repository.ChatMessageRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class ChatService {
    private final ChatMessageRepository chatMessageRepository;
    private final MatchRepository matchRepository;
    private final RateLimiterService rateLimiterService;
    private final AiService aiService;
    private final RealtimePublisher realtimePublisher;

    public ChatService(ChatMessageRepository chatMessageRepository,
                       MatchRepository matchRepository,
                       RateLimiterService rateLimiterService,
                       AiService aiService,
                       RealtimePublisher realtimePublisher) {
        this.chatMessageRepository = chatMessageRepository;
        this.matchRepository = matchRepository;
        this.rateLimiterService = rateLimiterService;
        this.aiService = aiService;
        this.realtimePublisher = realtimePublisher;
    }

    public ChatMessageDto postMessage(String matchId, JwtService.AuthPrincipal user, String text) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found");
        }

        // 1. Sliding-window rate limit: 5 messages per 10 seconds per user
        RateLimiterService.RateLimitResult limit = rateLimiterService.checkAndConsume("chat:" + user.id());
        if (!limit.allowed()) {
            long retrySecs = Math.max(1, (limit.retryAfterMs() + 999) / 1000);
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Rate limit exceeded (max 5 messages per 10 seconds). Retry in " + retrySecs + "s.");
        }

        // 2. AI Content Moderation -> HTTP 422 if abusive
        AiService.ModerationResult mod = aiService.moderateChat(text);
        if (mod.flagged()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Message blocked by AI moderation: " + mod.reason());
        }

        // 3. Persist & broadcast real-time chat message
        ChatMessage msg = new ChatMessage();
        msg.setMatchId(matchId);
        msg.setUserId(user.id());
        msg.setUserName(user.name());
        msg.setUserRole(user.role().asLower());
        msg.setText(text.trim());
        ChatMessage saved = chatMessageRepository.save(msg);

        ChatMessageDto dto = toDto(saved);
        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("type", "chat");
        evt.put("matchId", matchId);
        evt.put("message", dto);
        realtimePublisher.publish(matchId, evt);

        return dto;
    }

    public ChatListResponse getRecentMessages(String matchId) {
        List<ChatMessage> list = new ArrayList<>(chatMessageRepository.findTop50ByMatchIdOrderByCreatedAtDesc(matchId));
        Collections.reverse(list);
        return new ChatListResponse(list.stream().map(this::toDto).toList());
    }

    private ChatMessageDto toDto(ChatMessage m) {
        return new ChatMessageDto(m.getId(), m.getMatchId(), m.getUserId(), m.getUserName(),
                m.getUserRole(), m.getText(), m.getCreatedAt());
    }
}
