package com.aidjstudio.ai_dj_studio.dto.dashboard;

import com.aidjstudio.ai_dj_studio.dto.sentiment.SentimentBucket;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SentimentTimelinePoint {

    private Long messageId;
    private LocalDateTime timestamp;
    private Integer tsSeconds;
    private BigDecimal sentimentScore;
    private SentimentBucket bucket;
    private BigDecimal cumulativeAverageScore;
}
