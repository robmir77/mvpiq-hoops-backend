package com.mvpiq.dto.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroqChatCompletionRequestDTO {
    private String model;
    private List<Message> messages;
    private Double temperature;

    @JsonProperty("include_reasoning")
    private Boolean includeReasoning;

    @JsonProperty("max_completion_tokens")
    private Integer maxCompletionTokens;

    @JsonProperty("reasoning_effort")
    private String reasoningEffort;

    @JsonProperty("response_format")
    private Map<String, Object> responseFormat;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Message {
        private String role;
        private String content;
    }
}
