package com.aidjstudio.ai_dj_studio.controller;

import com.aidjstudio.ai_dj_studio.dto.dashboard.LoungeHistoryItemResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.QuickRejoinRoomResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.SessionAnalyticsResponse;
import com.aidjstudio.ai_dj_studio.dto.recommendation.UserTasteProfile;
import com.aidjstudio.ai_dj_studio.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping("/lounges/history")
    public Flux<LoungeHistoryItemResponse> getLoungeHistory(
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long authenticatedUserId = Long.valueOf(jwt.getSubject());
        return dashboardService.getLoungeHistory(authenticatedUserId);
    }

    @GetMapping("/lounges/quick-rejoin")
    public Flux<QuickRejoinRoomResponse> getQuickRejoinRooms(
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long authenticatedUserId = Long.valueOf(jwt.getSubject());
        return dashboardService.getQuickRejoinRooms(authenticatedUserId);
    }

    @GetMapping("/taste-profile")
    public Mono<ResponseEntity<UserTasteProfile>> getTasteProfile(
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long authenticatedUserId = Long.valueOf(jwt.getSubject());
        return dashboardService.getAcousticTasteProfile(authenticatedUserId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/lounges/{loungeId}/analytics")
    public Mono<ResponseEntity<SessionAnalyticsResponse>> getSessionAnalytics(
            @PathVariable Long loungeId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long authenticatedUserId = Long.valueOf(jwt.getSubject());
        return dashboardService.getSessionAnalytics(loungeId, authenticatedUserId)
                .map(ResponseEntity::ok);
    }
}
