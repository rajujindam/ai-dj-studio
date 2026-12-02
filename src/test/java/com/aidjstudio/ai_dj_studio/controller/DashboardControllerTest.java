package com.aidjstudio.ai_dj_studio.controller;

import com.aidjstudio.ai_dj_studio.dto.dashboard.LoungeHistoryItemResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.QuickRejoinRoomResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.SessionAnalyticsResponse;
import com.aidjstudio.ai_dj_studio.dto.recommendation.UserTasteProfile;
import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import com.aidjstudio.ai_dj_studio.service.DashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardControllerTest {

    @Mock
    private DashboardService dashboardService;

    private DashboardController controller;
    private Jwt testJwt;

    @BeforeEach
    void setUp() {
        controller = new DashboardController(dashboardService);
        testJwt = mock(Jwt.class);
        lenient().when(testJwt.getSubject()).thenReturn("100");
    }

    @Test
    void getLoungeHistory_delegatesWithJwtUserId() {
        LoungeHistoryItemResponse item = LoungeHistoryItemResponse.builder()
                .loungeId(10L)
                .inviteCode("SP-1234")
                .status(LoungeStatus.ENDED)
                .userRoleInLounge("HOST")
                .durationSeconds(600L)
                .build();

        when(dashboardService.getLoungeHistory(100L)).thenReturn(Flux.just(item));

        StepVerifier.create(controller.getLoungeHistory(testJwt))
                .assertNext(res -> {
                    assertThat(res.getLoungeId()).isEqualTo(10L);
                    assertThat(res.getDurationSeconds()).isEqualTo(600L);
                })
                .verifyComplete();

        verify(dashboardService).getLoungeHistory(100L);
    }

    @Test
    void getQuickRejoinRooms_delegatesWithJwtUserId() {
        QuickRejoinRoomResponse room = QuickRejoinRoomResponse.builder()
                .loungeId(20L)
                .inviteCode("SP-LIVE")
                .status(LoungeStatus.LIVE)
                .userRoleInLounge("LISTENER")
                .activeParticipantCount(3)
                .build();

        when(dashboardService.getQuickRejoinRooms(100L)).thenReturn(Flux.just(room));

        StepVerifier.create(controller.getQuickRejoinRooms(testJwt))
                .assertNext(res -> {
                    assertThat(res.getLoungeId()).isEqualTo(20L);
                    assertThat(res.getInviteCode()).isEqualTo("SP-LIVE");
                })
                .verifyComplete();

        verify(dashboardService).getQuickRejoinRooms(100L);
    }

    @Test
    void getTasteProfile_returnsOk() {
        UserTasteProfile profile = UserTasteProfile.builder()
                .userId(100L)
                .averageBpm(BigDecimal.valueOf(124.0))
                .dominantCamelotKey("8A")
                .build();

        when(dashboardService.getAcousticTasteProfile(100L)).thenReturn(Mono.just(profile));

        StepVerifier.create(controller.getTasteProfile(testJwt))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                    assertThat(response.getBody()).isNotNull();
                    assertThat(response.getBody().getDominantCamelotKey()).isEqualTo("8A");
                })
                .verifyComplete();

        verify(dashboardService).getAcousticTasteProfile(100L);
    }

    @Test
    void getSessionAnalytics_returnsOk() {
        SessionAnalyticsResponse analytics = SessionAnalyticsResponse.builder()
                .loungeId(10L)
                .durationSeconds(2700L)
                .peakConcurrentParticipants(4)
                .soundclashCount(2)
                .sentimentTimeline(List.of())
                .build();

        when(dashboardService.getSessionAnalytics(10L, 100L)).thenReturn(Mono.just(analytics));

        StepVerifier.create(controller.getSessionAnalytics(10L, testJwt))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                    assertThat(response.getBody()).isNotNull();
                    assertThat(response.getBody().getPeakConcurrentParticipants()).isEqualTo(4);
                    assertThat(response.getBody().getSoundclashCount()).isEqualTo(2);
                })
                .verifyComplete();

        verify(dashboardService).getSessionAnalytics(10L, 100L);
    }
}
