package com.aidjstudio.ai_dj_studio.service;

import com.aidjstudio.ai_dj_studio.dto.recommendation.UserTasteProfile;
import com.aidjstudio.ai_dj_studio.dto.sentiment.SentimentBucket;
import com.aidjstudio.ai_dj_studio.entity.ChatMessage;
import com.aidjstudio.ai_dj_studio.entity.DjLounge;
import com.aidjstudio.ai_dj_studio.entity.LoungeParticipant;
import com.aidjstudio.ai_dj_studio.entity.LoungeParticipantRole;
import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import com.aidjstudio.ai_dj_studio.entity.SoundclashBattle;
import com.aidjstudio.ai_dj_studio.repository.ChatMessageRepository;
import com.aidjstudio.ai_dj_studio.repository.DjLoungeRepository;
import com.aidjstudio.ai_dj_studio.repository.LoungeParticipantRepository;
import com.aidjstudio.ai_dj_studio.repository.SoundclashBattleRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock
    private DjLoungeRepository djLoungeRepository;

    @Mock
    private LoungeParticipantRepository loungeParticipantRepository;

    @Mock
    private SoundclashBattleRepository soundclashBattleRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ContentBasedRecommendationService contentBasedRecommendationService;

    private Clock fixedClock;
    private DashboardService dashboardService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-04-01T12:00:00Z"), ZoneOffset.UTC);
        dashboardService = new DashboardService(
                djLoungeRepository,
                loungeParticipantRepository,
                soundclashBattleRepository,
                chatMessageRepository,
                contentBasedRecommendationService,
                fixedClock
        );
    }

    @Test
    void getSessionAnalytics_reconcilesManuallyVerifiableEndedSession() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 4, 1, 10, 0, 0);
        LocalDateTime endedAt = LocalDateTime.of(2026, 4, 1, 10, 45, 0); // 2700 seconds

        DjLounge lounge = DjLounge.builder()
                .id(10L)
                .hostUserId(100L)
                .status(LoungeStatus.ENDED)
                .createdAt(createdAt)
                .endedAt(endedAt)
                .build();

        // Manually verifiable participant timeline:
        // 10:02 -> u201 joins (listeners=1)
        // 10:05 -> u202 joins (listeners=2)
        // 10:10 -> u203 joins (listeners=3) -> PEAK = 3 listeners (4 including host)
        // 10:15 -> u201 leaves (listeners=2)
        // 10:18 -> u201 rejoins (listeners=3), stays until endedAt
        // 10:20 -> u203 leaves (listeners=2)
        // 10:25 -> u202 leaves (listeners=1)
        List<LoungeParticipant> participants = List.of(
                new LoungeParticipant(1L, 10L, 201L, LoungeParticipantRole.LISTENER, false,
                        createdAt.plusMinutes(2), createdAt.plusMinutes(15)),
                new LoungeParticipant(2L, 10L, 202L, LoungeParticipantRole.CO_DJ, false,
                        createdAt.plusMinutes(5), createdAt.plusMinutes(25)),
                new LoungeParticipant(3L, 10L, 203L, LoungeParticipantRole.LISTENER, false,
                        createdAt.plusMinutes(10), createdAt.plusMinutes(20)),
                new LoungeParticipant(4L, 10L, 201L, LoungeParticipantRole.LISTENER, false,
                        createdAt.plusMinutes(18), null)
        );

        List<SoundclashBattle> battles = List.of(
                SoundclashBattle.builder().id(51L).loungeId(10L).status("RESOLVED").build(),
                SoundclashBattle.builder().id(52L).loungeId(10L).status("CANCELLED").build()
        );

        List<ChatMessage> messages = List.of(
                ChatMessage.builder().id(1L).loungeId(10L).userId(201L)
                        .sentimentScore(new BigDecimal("0.800")).tsSeconds(100)
                        .createdAt(createdAt.plusMinutes(3)).build(),
                ChatMessage.builder().id(2L).loungeId(10L).userId(202L)
                        .sentimentScore(new BigDecimal("0.400")).tsSeconds(200)
                        .createdAt(createdAt.plusMinutes(6)).build(),
                ChatMessage.builder().id(3L).loungeId(10L).userId(203L)
                        .sentimentScore(new BigDecimal("-0.200")).tsSeconds(300)
                        .createdAt(createdAt.plusMinutes(11)).build(),
                ChatMessage.builder().id(4L).loungeId(10L).userId(201L)
                        .sentimentScore(new BigDecimal("-0.600")).tsSeconds(400)
                        .createdAt(createdAt.plusMinutes(22)).build()
        );

        when(djLoungeRepository.findById(10L)).thenReturn(Mono.just(lounge));
        when(loungeParticipantRepository.findByLoungeIdOrderByJoinedAtAsc(10L))
                .thenReturn(Flux.fromIterable(participants));
        when(soundclashBattleRepository.findByLoungeIdOrderByOpenedAtDesc(10L))
                .thenReturn(Flux.fromIterable(battles));
        when(chatMessageRepository.findByLoungeIdOrderByCreatedAtAsc(10L))
                .thenReturn(Flux.fromIterable(messages));

        StepVerifier.create(dashboardService.getSessionAnalytics(10L, 100L))
                .assertNext(analytics -> {
                    assertEquals(10L, analytics.getLoungeId());
                    assertEquals(LoungeStatus.ENDED, analytics.getStatus());
                    assertEquals(2700L, analytics.getDurationSeconds());
                    assertEquals("CREATED_TO_ENDED", analytics.getDurationBasis());

                    assertEquals(3, analytics.getPeakConcurrentListeners());
                    assertEquals(4, analytics.getPeakConcurrentParticipants());
                    assertEquals(4, analytics.getTotalMembershipSessions());
                    assertEquals(3, analytics.getUniqueNonHostParticipants());

                    assertEquals(2, analytics.getSoundclashCount());
                    assertEquals(1, analytics.getResolvedSoundclashCount());

                    assertEquals(4, analytics.getChatMessageCount());
                    assertEquals(new BigDecimal("0.100"), analytics.getAverageSentimentScore());
                    assertEquals(4, analytics.getSentimentTimeline().size());

                    assertEquals(SentimentBucket.POSITIVE, analytics.getSentimentTimeline().get(0).getBucket());
                    assertEquals(new BigDecimal("0.800"), analytics.getSentimentTimeline().get(0).getCumulativeAverageScore());
                    assertEquals(new BigDecimal("0.600"), analytics.getSentimentTimeline().get(1).getCumulativeAverageScore());
                    assertEquals(SentimentBucket.NEGATIVE, analytics.getSentimentTimeline().get(2).getBucket());
                    assertEquals(new BigDecimal("0.333"), analytics.getSentimentTimeline().get(2).getCumulativeAverageScore());
                    assertEquals(new BigDecimal("0.100"), analytics.getSentimentTimeline().get(3).getCumulativeAverageScore());

                    assertNull(analytics.getAiQuestionCount());
                    assertTrue(analytics.getMetricNotes().containsKey("aiQuestionCount"));
                })
                .verifyComplete();
    }

    @Test
    void getSessionAnalytics_allowsFormerParticipantAndComputesLiveDurationFromClock() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 4, 1, 11, 40, 0); // 20 mins before fixedClock 12:00:00
        DjLounge liveLounge = DjLounge.builder()
                .id(11L)
                .hostUserId(100L)
                .status(LoungeStatus.LIVE)
                .createdAt(createdAt)
                .build();

        LoungeParticipant formerParticipant = new LoungeParticipant(
                5L, 11L, 205L, LoungeParticipantRole.LISTENER, false,
                createdAt.plusMinutes(1), createdAt.plusMinutes(5)
        );

        when(djLoungeRepository.findById(11L)).thenReturn(Mono.just(liveLounge));
        when(loungeParticipantRepository.findByLoungeIdOrderByJoinedAtAsc(11L))
                .thenReturn(Flux.just(formerParticipant));
        when(soundclashBattleRepository.findByLoungeIdOrderByOpenedAtDesc(11L)).thenReturn(Flux.empty());
        when(chatMessageRepository.findByLoungeIdOrderByCreatedAtAsc(11L)).thenReturn(Flux.empty());

        StepVerifier.create(dashboardService.getSessionAnalytics(11L, 205L))
                .assertNext(analytics -> {
                    assertEquals(1200L, analytics.getDurationSeconds());
                    assertEquals("CREATED_TO_NOW_LIVE", analytics.getDurationBasis());
                    assertEquals(2, analytics.getPeakConcurrentParticipants());
                    assertEquals(1, analytics.getPeakConcurrentListeners());
                    assertNull(analytics.getAverageSentimentScore());
                    assertTrue(analytics.getSentimentTimeline().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void getSessionAnalytics_forLegacyEndedLoungeWithoutEndedAt_doesNotInventDuration() {
        DjLounge legacyEnded = DjLounge.builder()
                .id(12L)
                .hostUserId(100L)
                .status(LoungeStatus.ENDED)
                .createdAt(LocalDateTime.of(2026, 4, 1, 9, 0, 0))
                .endedAt(null)
                .build();

        when(djLoungeRepository.findById(12L)).thenReturn(Mono.just(legacyEnded));
        when(loungeParticipantRepository.findByLoungeIdOrderByJoinedAtAsc(12L)).thenReturn(Flux.empty());
        when(soundclashBattleRepository.findByLoungeIdOrderByOpenedAtDesc(12L)).thenReturn(Flux.empty());
        when(chatMessageRepository.findByLoungeIdOrderByCreatedAtAsc(12L)).thenReturn(Flux.empty());

        StepVerifier.create(dashboardService.getSessionAnalytics(12L, 100L))
                .assertNext(analytics -> {
                    assertNull(analytics.getDurationSeconds());
                    assertEquals("ENDED_AT_MISSING", analytics.getDurationBasis());
                })
                .verifyComplete();
    }

    @Test
    void getSessionAnalytics_whenUserNeverJoinedOrHosted_throwsAccessDenied() {
        DjLounge lounge = DjLounge.builder()
                .id(13L)
                .hostUserId(100L)
                .status(LoungeStatus.LIVE)
                .createdAt(LocalDateTime.of(2026, 4, 1, 11, 0, 0))
                .build();

        when(djLoungeRepository.findById(13L)).thenReturn(Mono.just(lounge));
        when(loungeParticipantRepository.findByLoungeIdOrderByJoinedAtAsc(13L)).thenReturn(Flux.empty());

        StepVerifier.create(dashboardService.getSessionAnalytics(13L, 999L))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void getSessionAnalytics_whenLoungeMissing_throwsIllegalArgumentException() {
        when(djLoungeRepository.findById(999L)).thenReturn(Mono.empty());

        StepVerifier.create(dashboardService.getSessionAnalytics(999L, 100L))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void getLoungeHistory_combinesHostedAndAttendedWithoutLosingRejoinHistory() {
        LocalDateTime t1 = LocalDateTime.of(2026, 4, 1, 8, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 4, 1, 10, 0, 0);

        DjLounge hostedLounge = DjLounge.builder()
                .id(1L)
                .hostUserId(100L)
                .inviteCode("SP-HOST")
                .vibeProfile(Json.of("\"Melodic Techno\""))
                .status(LoungeStatus.ENDED)
                .createdAt(t1)
                .endedAt(t1.plusMinutes(30))
                .build();

        DjLounge attendedLounge = DjLounge.builder()
                .id(2L)
                .hostUserId(200L)
                .inviteCode("SP-ATTN")
                .status(LoungeStatus.LIVE)
                .createdAt(t2)
                .build();

        // User 100 joined lounge 2, left, then rejoined as CO_DJ
        List<LoungeParticipant> visits = List.of(
                new LoungeParticipant(11L, 2L, 100L, LoungeParticipantRole.CO_DJ, false, t2.plusMinutes(15), null),
                new LoungeParticipant(10L, 2L, 100L, LoungeParticipantRole.LISTENER, false, t2.plusMinutes(2), t2.plusMinutes(10))
        );

        when(djLoungeRepository.findByHostUserIdOrderByCreatedAtDesc(100L)).thenReturn(Flux.just(hostedLounge));
        when(loungeParticipantRepository.findByUserIdOrderByJoinedAtDesc(100L)).thenReturn(Flux.fromIterable(visits));
        when(djLoungeRepository.findAllById(anyIterable())).thenReturn(Flux.just(attendedLounge));

        StepVerifier.create(dashboardService.getLoungeHistory(100L).collectList())
                .assertNext(history -> {
                    assertEquals(2, history.size());

                    // Most recent activity (attendedLounge at 10:15) comes first
                    assertEquals(2L, history.get(0).getLoungeId());
                    assertEquals("CO_DJ", history.get(0).getUserRoleInLounge());
                    assertEquals(2, history.get(0).getVisitCount());
                    assertEquals(t2.plusMinutes(2), history.get(0).getFirstJoinedAt());
                    assertEquals(t2.plusMinutes(15), history.get(0).getLastJoinedAt());
                    assertNull(history.get(0).getLastLeftAt());
                    assertTrue(history.get(0).isCurrentlyActive());

                    assertEquals(1L, history.get(1).getLoungeId());
                    assertEquals("HOST", history.get(1).getUserRoleInLounge());
                    assertEquals(1800L, history.get(1).getDurationSeconds());
                    assertEquals(0, history.get(1).getVisitCount());
                    assertFalse(history.get(1).isCurrentlyActive());
                })
                .verifyComplete();
    }

    @Test
    void getQuickRejoinRooms_filtersLockedOrFullRoomsForDepartedUsersAndPrioritizesLive() {
        LocalDateTime base = LocalDateTime.of(2026, 4, 1, 11, 0, 0);

        DjLounge hostedScheduled = DjLounge.builder()
                .id(1L).hostUserId(100L).inviteCode("SP-HOST")
                .status(LoungeStatus.SCHEDULED).isLocked(true).maxParticipants(10).createdAt(base)
                .build();

        DjLounge activeLive = DjLounge.builder()
                .id(2L).hostUserId(200L).inviteCode("SP-LIVE")
                .status(LoungeStatus.LIVE).isLocked(false).maxParticipants(10).createdAt(base.plusMinutes(10))
                .build();

        DjLounge lockedAfterLeaving = DjLounge.builder()
                .id(3L).hostUserId(200L).inviteCode("SP-LOCK")
                .status(LoungeStatus.LIVE).isLocked(true).maxParticipants(10).createdAt(base.plusMinutes(20))
                .build();

        DjLounge fullAfterLeaving = DjLounge.builder()
                .id(4L).hostUserId(200L).inviteCode("SP-FULL")
                .status(LoungeStatus.LIVE).isLocked(false).maxParticipants(1).createdAt(base.plusMinutes(30))
                .build();

        DjLounge endedRoom = DjLounge.builder()
                .id(5L).hostUserId(200L).inviteCode("SP-DEAD")
                .status(LoungeStatus.ENDED).isLocked(false).maxParticipants(10).createdAt(base.plusMinutes(40))
                .build();

        List<LoungeParticipant> participations = List.of(
                new LoungeParticipant(20L, 2L, 100L, LoungeParticipantRole.LISTENER, false, base.plusMinutes(12), null),
                new LoungeParticipant(21L, 3L, 100L, LoungeParticipantRole.LISTENER, false, base.plusMinutes(21), base.plusMinutes(22)),
                new LoungeParticipant(22L, 4L, 100L, LoungeParticipantRole.LISTENER, false, base.plusMinutes(31), base.plusMinutes(32)),
                new LoungeParticipant(23L, 5L, 100L, LoungeParticipantRole.LISTENER, false, base.plusMinutes(41), null)
        );

        when(djLoungeRepository.findByHostUserIdAndStatusInOrderByCreatedAtDesc(eq(100L), any()))
                .thenReturn(Flux.just(hostedScheduled));
        when(loungeParticipantRepository.findByUserIdOrderByJoinedAtDesc(100L))
                .thenReturn(Flux.fromIterable(participations));
        when(djLoungeRepository.findAllById(anyIterable()))
                .thenReturn(Flux.just(activeLive, lockedAfterLeaving, fullAfterLeaving, endedRoom));

        when(loungeParticipantRepository.findByLoungeIdAndLeftAtIsNullOrderByJoinedAtAsc(1L))
                .thenReturn(Flux.empty());
        when(loungeParticipantRepository.findByLoungeIdAndLeftAtIsNullOrderByJoinedAtAsc(2L))
                .thenReturn(Flux.just(participations.get(0)));
        when(loungeParticipantRepository.findByLoungeIdAndLeftAtIsNullOrderByJoinedAtAsc(4L))
                .thenReturn(Flux.just(new LoungeParticipant(99L, 4L, 300L, LoungeParticipantRole.LISTENER, false, base, null)));

        StepVerifier.create(dashboardService.getQuickRejoinRooms(100L).collectList())
                .assertNext(rooms -> {
                    assertEquals(2, rooms.size());
                    // LIVE first, then SCHEDULED hosted room (even though locked, host can enter)
                    assertEquals(2L, rooms.get(0).getLoungeId());
                    assertEquals(LoungeStatus.LIVE, rooms.get(0).getStatus());
                    assertEquals(2, rooms.get(0).getActiveParticipantCount()); // 1 listener + host
                    assertTrue(rooms.get(0).isActiveMember());

                    assertEquals(1L, rooms.get(1).getLoungeId());
                    assertEquals("HOST", rooms.get(1).getUserRoleInLounge());
                    assertEquals(1, rooms.get(1).getActiveParticipantCount());
                })
                .verifyComplete();
    }

    @Test
    void getAcousticTasteProfile_delegatesToContentBasedRecommendationService() {
        UserTasteProfile profile = UserTasteProfile.builder()
                .userId(100L)
                .averageBpm(new BigDecimal("126.00"))
                .dominantCamelotKey("9A")
                .averageEnergy(new BigDecimal("0.80"))
                .averageValence(new BigDecimal("0.65"))
                .positiveInteractionCount(4)
                .coldStart(false)
                .build();

        when(contentBasedRecommendationService.getUserTasteProfile(100L)).thenReturn(Mono.just(profile));

        StepVerifier.create(dashboardService.getAcousticTasteProfile(100L))
                .assertNext(res -> {
                    assertEquals(100L, res.getUserId());
                    assertEquals("9A", res.getDominantCamelotKey());
                })
                .verifyComplete();

        verify(contentBasedRecommendationService).getUserTasteProfile(100L);
    }
}
