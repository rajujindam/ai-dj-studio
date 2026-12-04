package com.aidjstudio.ai_dj_studio.dto.track;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TimelineEventRequest {

    @NotNull(message = "Timestamp (ts) is required")
    @Min(value = 0, message = "Timestamp (ts) must be zero or positive")
    private Integer ts;

    @NotBlank(message = "Event type is required")
    @Size(max = 50, message = "Event type must not exceed 50 characters")
    private String type;

    @NotBlank(message = "Event text is required")
    private String text;
}
