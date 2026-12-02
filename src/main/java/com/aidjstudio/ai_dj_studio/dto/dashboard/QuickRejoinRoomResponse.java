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
public class QuickRejoinRoomResponse {

    private Long loungeId;
    private String inviteCode;
    private LoungeStatus status;
    private String userRoleInLounge;
    private Long currentTrackId;
    private boolean locked;
    private Integer maxParticipants;
    private int activeParticipantCount;
    private boolean activeMember;
    private LocalDateTime createdAt;
}
