package com.krikbuzz.controller;

import com.krikbuzz.dto.ChatDtos.ChatListResponse;
import com.krikbuzz.dto.ChatDtos.ChatMessageDto;
import com.krikbuzz.dto.ChatDtos.PostChatRequest;
import com.krikbuzz.security.JwtService;
import com.krikbuzz.service.ChatService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matches/{id}/chat")
public class ChatController {
    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    public ChatListResponse getMessages(@PathVariable String id) {
        return chatService.getRecentMessages(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageDto postMessage(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthPrincipal user,
            @Valid @RequestBody PostChatRequest request) {
        return chatService.postMessage(id, user, request.text());
    }
}
