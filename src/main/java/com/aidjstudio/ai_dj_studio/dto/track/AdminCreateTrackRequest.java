package com.aidjstudio.ai_dj_studio.dto.track;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminCreateTrackRequest {

    @NotBlank(message = "Title is required")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    @NotBlank(message = "Artist is required")
    @Size(max = 255, message = "Artist must not exceed 255 characters")
    private String artist;

    @NotNull(message = "Duration seconds is required")
    @Positive(message = "Duration seconds must be positive")
    private Integer durationSeconds;

    private String audioAssetUrl;

    @NotNull(message = "BPM is required")
    @DecimalMin(value = "0.0", inclusive = false, message = "BPM must be positive")
    @DecimalMax(value = "9999.99", message = "BPM must not exceed 9999.99")
    private BigDecimal bpm;

    @NotBlank(message = "Camelot key is required")
    @Pattern(
            regexp = "^\\s*(1[0-2]|[1-9])[ABab]\\s*$",
            message = "Camelot key must be one of the 24 valid codes (1A-12A or 1B-12B)"
    )
    private String camelotKey;

    @NotNull(message = "Energy is required")
    @DecimalMin(value = "0.0", inclusive = true, message = "Energy must be between 0.0 and 1.0")
    @DecimalMax(value = "1.0", inclusive = true, message = "Energy must be between 0.0 and 1.0")
    private BigDecimal energy;

    @NotNull(message = "Valence is required")
    @DecimalMin(value = "0.0", inclusive = true, message = "Valence must be between 0.0 and 1.0")
    @DecimalMax(value = "1.0", inclusive = true, message = "Valence must be between 0.0 and 1.0")
    private BigDecimal valence;

    private List<@Valid TimelineEventRequest> timeline;
}
