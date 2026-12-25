package com.krikbuzz.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public class AskDtos {
    public record AskRequest(
            @NotBlank @Size(max = 300) String question
    ) {}

    public record AskResponse(
            String answer,
            boolean grounded,
            boolean refused,
            String model,
            List<String> factsUsed
    ) {}
}
