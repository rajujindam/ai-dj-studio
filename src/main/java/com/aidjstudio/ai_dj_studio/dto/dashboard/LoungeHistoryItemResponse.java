package com.aidjstudio.ai_dj_studio.dto.dashboard;

import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoungeHistoryItemResponse {

    private Long loungeId;
    private String inviteCode;
    private LoungeStatus status;
    private String userRoleInLounge;
    private String vibeProfile;
    private Long currentTrackId;
    private LocalDateTime createdAt;
    private LocalDateTime endedAt;
    private Long durationSeconds;
    private LocalDateTime firstJoinedAt;
    private LocalDateTime lastJoinedAt;
    private LocalDateTime lastLeftAt;
    private int visitCount;
    private boolean currentlyActive;
}
