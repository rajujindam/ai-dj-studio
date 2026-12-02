package com.aidjstudio.ai_dj_studio.dto.dashboard;

import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionAnalyticsResponse {

    private Long loungeId;
    private LoungeStatus status;
    private Long hostUserId;
    private LocalDateTime createdAt;
    private LocalDateTime endedAt;
    private Long durationSeconds;
    private String durationBasis;
    private int peakConcurrentParticipants;
    private int peakConcurrentListeners;
    private int totalMembershipSessions;
    private int uniqueNonHostParticipants;
    private int soundclashCount;
    private int resolvedSoundclashCount;
    private int chatMessageCount;
    private BigDecimal averageSentimentScore;
    private List<SentimentTimelinePoint> sentimentTimeline;
    private Integer aiQuestionCount;
    private Map<String, String> metricNotes;
}
