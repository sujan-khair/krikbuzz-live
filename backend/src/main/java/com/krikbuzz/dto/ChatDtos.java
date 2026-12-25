package com.krikbuzz.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public class ChatDtos {
    public record PostChatRequest(
            @NotBlank @Size(max = 400, message = "Message too long (max 400 characters)") String text
    ) {}

    public record ChatMessageDto(
            Long id,
            String matchId,
            Long userId,
            String userName,
            String userRole,
            String text,
            Instant createdAt
    ) {}

    public record ChatListResponse(List<ChatMessageDto> messages) {}
}
