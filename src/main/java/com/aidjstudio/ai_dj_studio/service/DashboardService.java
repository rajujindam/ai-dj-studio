package com.aidjstudio.ai_dj_studio.service;

import com.aidjstudio.ai_dj_studio.dto.dashboard.LoungeHistoryItemResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.QuickRejoinRoomResponse;
import com.aidjstudio.ai_dj_studio.dto.dashboard.SentimentTimelinePoint;
import com.aidjstudio.ai_dj_studio.dto.dashboard.SessionAnalyticsResponse;
import com.aidjstudio.ai_dj_studio.dto.recommendation.UserTasteProfile;
import com.aidjstudio.ai_dj_studio.dto.sentiment.SentimentBucket;
import com.aidjstudio.ai_dj_studio.entity.ChatMessage;
import com.aidjstudio.ai_dj_studio.entity.DjLounge;
import com.aidjstudio.ai_dj_studio.entity.LoungeParticipant;
import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import com.aidjstudio.ai_dj_studio.entity.SoundclashBattle;
import com.aidjstudio.ai_dj_studio.repository.ChatMessageRepository;
import com.aidjstudio.ai_dj_studio.repository.DjLoungeRepository;
import com.aidjstudio.ai_dj_studio.repository.LoungeParticipantRepository;
import com.aidjstudio.ai_dj_studio.repository.SoundclashBattleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DashboardService {

    private static final BigDecimal POSITIVE_THRESHOLD = new BigDecimal("0.050");
    private static final BigDecimal NEGATIVE_THRESHOLD = new BigDecimal("-0.050");

    private final DjLoungeRepository djLoungeRepository;
    private final LoungeParticipantRepository loungeParticipantRepository;
    private final SoundclashBattleRepository soundclashBattleRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ContentBasedRecommendationService contentBasedRecommendationService;
    private final Clock clock;

    @Autowired
    public DashboardService(
            DjLoungeRepository djLoungeRepository,
            LoungeParticipantRepository loungeParticipantRepository,
            SoundclashBattleRepository soundclashBattleRepository,
            ChatMessageRepository chatMessageRepository,
            ContentBasedRecommendationService contentBasedRecommendationService
    ) {
        this(
                djLoungeRepository,
                loungeParticipantRepository,
                soundclashBattleRepository,
                chatMessageRepository,
                contentBasedRecommendationService,
                Clock.systemDefaultZone()
        );
    }

    public DashboardService(
            DjLoungeRepository djLoungeRepository,
            LoungeParticipantRepository loungeParticipantRepository,
            SoundclashBattleRepository soundclashBattleRepository,
            ChatMessageRepository chatMessageRepository,
            ContentBasedRecommendationService contentBasedRecommendationService,
            Clock clock
    ) {
        this.djLoungeRepository = djLoungeRepository;
        this.loungeParticipantRepository = loungeParticipantRepository;
        this.soundclashBattleRepository = soundclashBattleRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.contentBasedRecommendationService = contentBasedRecommendationService;
        this.clock = clock != null ? clock : Clock.systemDefaultZone();
    }

    /**
     * Returns the authenticated user's lounge history (both hosted and attended lounges),
     * reconciling multiple join/leave rows per lounge without losing prior visits.
     */
    public Flux<LoungeHistoryItemResponse> getLoungeHistory(Long authenticatedUserId) {
        if (authenticatedUserId == null) {
            return Flux.error(new AccessDeniedException("User must be authenticated"));
        }

        Mono<List<DjLounge>> hostedMono = djLoungeRepository
                .findByHostUserIdOrderByCreatedAtDesc(authenticatedUserId)
                .collectList();

        Mono<List<LoungeParticipant>> participationsMono = loungeParticipantRepository
                .findByUserIdOrderByJoinedAtDesc(authenticatedUserId)
                .collectList();

        return Mono.zip(hostedMono, participationsMono)
                .flatMapMany(tuple -> {
                    List<DjLounge> hostedLounges = tuple.getT1();
                    List<LoungeParticipant> participations = tuple.getT2();

                    Map<Long, DjLounge> loungeMap = new HashMap<>();
                    for (DjLounge lounge : hostedLounges) {
                        loungeMap.put(lounge.getId(), lounge);
                    }

                    Map<Long, List<LoungeParticipant>> participationsByLounge = participations.stream()
                            .collect(Collectors.groupingBy(LoungeParticipant::getLoungeId));

                    Set<Long> missingLoungeIds = participationsByLounge.keySet().stream()
                            .filter(id -> !loungeMap.containsKey(id))
                            .collect(Collectors.toSet());

                    Mono<Map<Long, DjLounge>> allLoungesMono = missingLoungeIds.isEmpty()
                            ? Mono.just(loungeMap)
                            : djLoungeRepository.findAllById(missingLoungeIds)
                                    .doOnNext(l -> loungeMap.put(l.getId(), l))
                                    .then(Mono.just(loungeMap));

                    return allLoungesMono.flatMapMany(resolvedMap -> {
                        LocalDateTime now = LocalDateTime.now(clock);
                        List<LoungeHistoryItemResponse> items = new ArrayList<>();

                        for (DjLounge lounge : resolvedMap.values()) {
                            List<LoungeParticipant> userVisits = participationsByLounge.getOrDefault(
                                    lounge.getId(), List.of()
                            );
                            items.add(buildHistoryItem(lounge, authenticatedUserId, userVisits, now));
                        }

                        items.sort(Comparator
                                .comparing(DashboardService::sortActivityTimestamp, Comparator.nullsLast(Comparator.reverseOrder()))
                                .thenComparing(LoungeHistoryItemResponse::getLoungeId, Comparator.reverseOrder()));

                        return Flux.fromIterable(items);
                    });
                });
    }

    /**
     * Returns active (non-ended) rooms the authenticated user can quickly rejoin or resume
     * as host, active member, or prior participant (when unlocked and within capacity).
     */
    public Flux<QuickRejoinRoomResponse> getQuickRejoinRooms(Long authenticatedUserId) {
        if (authenticatedUserId == null) {
            return Flux.error(new AccessDeniedException("User must be authenticated"));
        }

        Mono<List<DjLounge>> activeHostedMono = djLoungeRepository
                .findByHostUserIdAndStatusInOrderByCreatedAtDesc(
                        authenticatedUserId,
                        List.of(LoungeStatus.LIVE, LoungeStatus.SCHEDULED)
                )
                .collectList();

        Mono<List<LoungeParticipant>> participationsMono = loungeParticipantRepository
                .findByUserIdOrderByJoinedAtDesc(authenticatedUserId)
                .collectList();

        return Mono.zip(activeHostedMono, participationsMono)
                .flatMapMany(tuple -> {
                    List<DjLounge> activeHosted = tuple.getT1();
                    List<LoungeParticipant> participations = tuple.getT2();

                    Map<Long, DjLounge> candidateLounges = new HashMap<>();
                    for (DjLounge lounge : activeHosted) {
                        candidateLounges.put(lounge.getId(), lounge);
                    }

                    Map<Long, List<LoungeParticipant>> participationsByLounge = participations.stream()
                            .collect(Collectors.groupingBy(LoungeParticipant::getLoungeId));

                    Set<Long> missingLoungeIds = participationsByLounge.keySet().stream()
                            .filter(id -> !candidateLounges.containsKey(id))
                            .collect(Collectors.toSet());

                    Mono<Map<Long, DjLounge>> resolvedMono = missingLoungeIds.isEmpty()
                            ? Mono.just(candidateLounges)
                            : djLoungeRepository.findAllById(missingLoungeIds)
                                    .filter(l -> l.getStatus() == LoungeStatus.LIVE || l.getStatus() == LoungeStatus.SCHEDULED)
                                    .doOnNext(l -> candidateLounges.put(l.getId(), l))
                                    .then(Mono.just(candidateLounges));

                    return resolvedMono.flatMapMany(loungeMap ->
                            Flux.fromIterable(loungeMap.values())
                                    .flatMap(lounge -> buildQuickRejoinIfEligible(
                                            lounge,
                                            authenticatedUserId,
                                            participationsByLounge.getOrDefault(lounge.getId(), List.of())
                                    ))
                                    .sort(Comparator
                                            .comparing((QuickRejoinRoomResponse r) -> r.getStatus() == LoungeStatus.LIVE ? 0 : 1)
                                            .thenComparing(QuickRejoinRoomResponse::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                                            .thenComparing(QuickRejoinRoomResponse::getLoungeId, Comparator.reverseOrder()))
                    );
                });
    }

    /**
     * Delegates to the content-based acoustic taste profile engine so dashboard consumers
     * use the same single source of truth as recommendations.
     */
    public Mono<UserTasteProfile> getAcousticTasteProfile(Long authenticatedUserId) {
        if (authenticatedUserId == null) {
            return Mono.error(new AccessDeniedException("User must be authenticated"));
        }
        return contentBasedRecommendationService.getUserTasteProfile(authenticatedUserId);
    }

    /**
     * Calculates and reconciles session analytics strictly from persisted event tables:
     * dj_lounges, lounge_participants, soundclash_battles, and chat_messages.
     */
    public Mono<SessionAnalyticsResponse> getSessionAnalytics(Long loungeId, Long authenticatedUserId) {
        if (loungeId == null) {
            return Mono.error(new IllegalArgumentException("Lounge ID cannot be null"));
        }
        if (authenticatedUserId == null) {
            return Mono.error(new AccessDeniedException("User must be authenticated"));
        }

        return djLoungeRepository.findById(loungeId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Lounge not found with id: " + loungeId)))
                .flatMap(lounge -> loungeParticipantRepository.findByLoungeIdOrderByJoinedAtAsc(loungeId)
                        .collectList()
                        .flatMap(participants -> {
                            boolean isHost = Objects.equals(lounge.getHostUserId(), authenticatedUserId);
                            boolean isParticipant = participants.stream()
                                    .anyMatch(p -> Objects.equals(p.getUserId(), authenticatedUserId));

                            if (!isHost && !isParticipant) {
                                return Mono.error(new AccessDeniedException(
                                        "Only the lounge host or session participants can view session analytics"
                                ));
                            }

                            Mono<List<SoundclashBattle>> battlesMono = soundclashBattleRepository
                                    .findByLoungeIdOrderByOpenedAtDesc(loungeId)
                                    .collectList();

                            Mono<List<ChatMessage>> chatMono = chatMessageRepository
                                    .findByLoungeIdOrderByCreatedAtAsc(loungeId)
                                    .collectList();

                            return Mono.zip(battlesMono, chatMono)
                                    .map(data -> assembleSessionAnalytics(lounge, participants, data.getT1(), data.getT2()));
                        }));
    }

    private Mono<QuickRejoinRoomResponse> buildQuickRejoinIfEligible(
            DjLounge lounge,
            Long userId,
            List<LoungeParticipant> visits
    ) {
        boolean isHost = Objects.equals(lounge.getHostUserId(), userId);
        boolean hasActiveMembership = visits.stream().anyMatch(v -> v.getLeftAt() == null);
        boolean locked = Boolean.TRUE.equals(lounge.getIsLocked());

        // Non-host users who already left cannot quick-rejoin a locked room
        if (!isHost && !hasActiveMembership && locked) {
            return Mono.empty();
        }

        return loungeParticipantRepository.findByLoungeIdAndLeftAtIsNullOrderByJoinedAtAsc(lounge.getId())
                .count()
                .flatMap(activeListeners -> {
                    int activeListenerCount = activeListeners.intValue();
                    Integer maxParticipants = lounge.getMaxParticipants();

                    if (!isHost && !hasActiveMembership && maxParticipants != null && activeListenerCount >= maxParticipants) {
                        return Mono.empty();
                    }

                    String role = resolveUserRoleInLounge(lounge, userId, visits);
                    return Mono.just(QuickRejoinRoomResponse.builder()
                            .loungeId(lounge.getId())
                            .inviteCode(lounge.getInviteCode())
                            .status(lounge.getStatus())
                            .userRoleInLounge(role)
                            .currentTrackId(lounge.getCurrentTrackId())
                            .locked(locked)
                            .maxParticipants(maxParticipants)
                            .activeParticipantCount(activeListenerCount + 1) // active listeners + host
                            .activeMember(isHost || hasActiveMembership)
                            .createdAt(lounge.getCreatedAt())
                            .build());
                });
    }

    private LoungeHistoryItemResponse buildHistoryItem(
            DjLounge lounge,
            Long userId,
            List<LoungeParticipant> visits,
            LocalDateTime now
    ) {
        boolean isHost = Objects.equals(lounge.getHostUserId(), userId);
        boolean hasActiveMembership = visits.stream().anyMatch(v -> v.getLeftAt() == null);

        LocalDateTime firstJoinedAt = visits.stream()
                .map(LoungeParticipant::getJoinedAt)
                .filter(Objects::nonNull)
                .min(LocalDateTime::compareTo)
                .orElse(null);

        LocalDateTime lastJoinedAt = visits.stream()
                .map(LoungeParticipant::getJoinedAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);

        LocalDateTime lastLeftAt = hasActiveMembership
                ? null
                : visits.stream()
                        .map(LoungeParticipant::getLeftAt)
                        .filter(Objects::nonNull)
                        .max(LocalDateTime::compareTo)
                        .orElse(null);

        DurationCalculation duration = calculateDuration(lounge, now);

        return LoungeHistoryItemResponse.builder()
                .loungeId(lounge.getId())
                .inviteCode(lounge.getInviteCode())
                .status(lounge.getStatus())
                .userRoleInLounge(resolveUserRoleInLounge(lounge, userId, visits))
                .vibeProfile(lounge.getVibeProfile() != null ? lounge.getVibeProfile().asString() : null)
                .currentTrackId(lounge.getCurrentTrackId())
                .createdAt(lounge.getCreatedAt())
                .endedAt(lounge.getEndedAt())
                .durationSeconds(duration.seconds())
                .firstJoinedAt(firstJoinedAt)
                .lastJoinedAt(lastJoinedAt)
                .lastLeftAt(lastLeftAt)
                .visitCount(visits.size())
                .currentlyActive(lounge.getStatus() != LoungeStatus.ENDED && (isHost || hasActiveMembership))
                .build();
    }

    private SessionAnalyticsResponse assembleSessionAnalytics(
            DjLounge lounge,
            List<LoungeParticipant> participants,
            List<SoundclashBattle> battles,
            List<ChatMessage> messages
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        DurationCalculation duration = calculateDuration(lounge, now);

        int peakListeners = calculatePeakConcurrentListeners(lounge, participants);
        int peakParticipants = peakListeners + 1; // Host is tracked in dj_lounges.host_user_id, not lounge_participants

        int uniqueNonHostParticipants = (int) participants.stream()
                .map(LoungeParticipant::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        int resolvedBattles = (int) battles.stream()
                .filter(b -> "RESOLVED".equalsIgnoreCase(b.getStatus()))
                .count();

        List<ChatMessage> orderedMessages = messages.stream()
                .sorted(Comparator
                        .comparing(ChatMessage::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(ChatMessage::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        SentimentTimelineResult sentimentResult = buildSentimentTimeline(orderedMessages);

        Map<String, String> metricNotes = new LinkedHashMap<>();
        metricNotes.put(
                "aiQuestionCount",
                "Unavailable: POST /api/v1/tracks/{id}/qna (TrackQnaService) is currently track-scoped and does not persist lounge-scoped Q&A events."
        );
        metricNotes.put(
                "durationSeconds",
                "Calculated from dj_lounges.created_at to ended_at (or current time when LIVE); dj_lounges does not store a separate started_at timestamp."
        );
        metricNotes.put(
                "peakConcurrentParticipants",
                "Reconciled via sweep-line over persisted lounge_participants [joined_at, left_at] intervals plus host (+1); WebSocket connections are in-memory only."
        );

        return SessionAnalyticsResponse.builder()
                .loungeId(lounge.getId())
                .status(lounge.getStatus())
                .hostUserId(lounge.getHostUserId())
                .createdAt(lounge.getCreatedAt())
                .endedAt(lounge.getEndedAt())
                .durationSeconds(duration.seconds())
                .durationBasis(duration.basis())
                .peakConcurrentParticipants(peakParticipants)
                .peakConcurrentListeners(peakListeners)
                .totalMembershipSessions(participants.size())
                .uniqueNonHostParticipants(uniqueNonHostParticipants)
                .soundclashCount(battles.size())
                .resolvedSoundclashCount(resolvedBattles)
                .chatMessageCount(orderedMessages.size())
                .averageSentimentScore(sentimentResult.averageScore())
                .sentimentTimeline(sentimentResult.timeline())
                .aiQuestionCount(null)
                .metricNotes(metricNotes)
                .build();
    }

    private int calculatePeakConcurrentListeners(DjLounge lounge, List<LoungeParticipant> participants) {
        if (participants.isEmpty()) {
            return 0;
        }

        record ConcurrencyEvent(LocalDateTime time, int delta) {}

        List<ConcurrencyEvent> events = new ArrayList<>();
        LocalDateTime sessionEndFallback = (lounge.getStatus() == LoungeStatus.ENDED && lounge.getEndedAt() != null)
                ? lounge.getEndedAt()
                : null;

        for (LoungeParticipant participant : participants) {
            LocalDateTime joinedAt = participant.getJoinedAt();
            if (joinedAt == null) {
                continue;
            }
            events.add(new ConcurrencyEvent(joinedAt, 1));

            LocalDateTime leftAt = participant.getLeftAt() != null ? participant.getLeftAt() : sessionEndFallback;
            if (leftAt != null) {
                if (leftAt.isBefore(joinedAt)) {
                    leftAt = joinedAt;
                }
                events.add(new ConcurrencyEvent(leftAt, -1));
            }
        }

        // Process JOIN (+1) before LEAVE (-1) on identical timestamps so count never dips below zero
        events.sort(Comparator
                .comparing(ConcurrencyEvent::time)
                .thenComparing(ConcurrencyEvent::delta, Comparator.reverseOrder()));

        int current = 0;
        int peak = 0;
        for (ConcurrencyEvent event : events) {
            current += event.delta();
            if (current > peak) {
                peak = current;
            }
        }
        return peak;
    }

    private record SentimentTimelineResult(BigDecimal averageScore, List<SentimentTimelinePoint> timeline) {}

    private SentimentTimelineResult buildSentimentTimeline(List<ChatMessage> orderedMessages) {
        List<SentimentTimelinePoint> timeline = new ArrayList<>();
        BigDecimal runningSum = BigDecimal.ZERO;
        int scoredCount = 0;

        for (ChatMessage msg : orderedMessages) {
            BigDecimal score = msg.getSentimentScore();
            BigDecimal cumulativeAvg = null;
            SentimentBucket bucket = SentimentBucket.NEUTRAL;

            if (score != null) {
                runningSum = runningSum.add(score);
                scoredCount++;
                cumulativeAvg = runningSum.divide(BigDecimal.valueOf(scoredCount), 3, RoundingMode.HALF_UP);
                bucket = toBucket(score);
            } else if (scoredCount > 0) {
                cumulativeAvg = runningSum.divide(BigDecimal.valueOf(scoredCount), 3, RoundingMode.HALF_UP);
            }

            timeline.add(SentimentTimelinePoint.builder()
                    .messageId(msg.getId())
                    .timestamp(msg.getCreatedAt())
                    .tsSeconds(msg.getTsSeconds())
                    .sentimentScore(score)
                    .bucket(bucket)
                    .cumulativeAverageScore(cumulativeAvg)
                    .build());
        }

        BigDecimal overallAvg = scoredCount > 0
                ? runningSum.divide(BigDecimal.valueOf(scoredCount), 3, RoundingMode.HALF_UP)
                : null;

        return new SentimentTimelineResult(overallAvg, timeline);
    }

    private SentimentBucket toBucket(BigDecimal score) {
        if (score.compareTo(POSITIVE_THRESHOLD) > 0) {
            return SentimentBucket.POSITIVE;
        }
        if (score.compareTo(NEGATIVE_THRESHOLD) < 0) {
            return SentimentBucket.NEGATIVE;
        }
        return SentimentBucket.NEUTRAL;
    }

    private record DurationCalculation(Long seconds, String basis) {}

    private DurationCalculation calculateDuration(DjLounge lounge, LocalDateTime now) {
        if (lounge.getCreatedAt() == null) {
            return new DurationCalculation(null, "CREATED_AT_MISSING");
        }
        if (lounge.getStatus() == LoungeStatus.ENDED) {
            if (lounge.getEndedAt() == null) {
                return new DurationCalculation(null, "ENDED_AT_MISSING");
            }
            long seconds = Math.max(0L, ChronoUnit.SECONDS.between(lounge.getCreatedAt(), lounge.getEndedAt()));
            return new DurationCalculation(seconds, "CREATED_TO_ENDED");
        }
        if (lounge.getStatus() == LoungeStatus.LIVE) {
            long seconds = Math.max(0L, ChronoUnit.SECONDS.between(lounge.getCreatedAt(), now));
            return new DurationCalculation(seconds, "CREATED_TO_NOW_LIVE");
        }
        return new DurationCalculation(0L, "SCHEDULED_NOT_STARTED");
    }

    private String resolveUserRoleInLounge(DjLounge lounge, Long userId, List<LoungeParticipant> visits) {
        if (Objects.equals(lounge.getHostUserId(), userId)) {
            return "HOST";
        }
        return visits.stream()
                .filter(v -> v.getJoinedAt() != null)
                .max(Comparator.comparing(LoungeParticipant::getJoinedAt))
                .or(() -> visits.stream().findFirst())
                .map(v -> v.getRole() != null ? v.getRole().name() : "LISTENER")
                .orElse("LISTENER");
    }

    private static LocalDateTime sortActivityTimestamp(LoungeHistoryItemResponse item) {
        return item.getLastJoinedAt() != null ? item.getLastJoinedAt() : item.getCreatedAt();
    }
}
