package com.aidjstudio.ai_dj_studio.service;

import com.aidjstudio.ai_dj_studio.dto.track.AcousticFeaturesDto;
import com.aidjstudio.ai_dj_studio.dto.track.AdminCreateTrackRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventDto;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TrackAcousticProfileResponse;
import com.aidjstudio.ai_dj_studio.dto.track.TrackResponse;
import com.aidjstudio.ai_dj_studio.dto.track.UpdateAcousticProfileRequest;
import com.aidjstudio.ai_dj_studio.entity.Track;
import com.aidjstudio.ai_dj_studio.entity.TrackTimelineEvent;
import com.aidjstudio.ai_dj_studio.exception.InvalidTrackMetadataException;
import com.aidjstudio.ai_dj_studio.repository.TrackRepository;
import com.aidjstudio.ai_dj_studio.repository.TrackTimelineEventRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class TrackService {

    private static final Pattern CAMELOT_PATTERN = Pattern.compile("^(1[0-2]|[1-9])[ABab]$");
    private static final BigDecimal MAX_BPM = new BigDecimal("9999.99");

    private final TrackRepository trackRepository;
    private final TrackTimelineEventRepository timelineEventRepository;
    private final ObjectMapper objectMapper;

    public Flux<TrackResponse> getAllTracks() {
        return trackRepository.findAll()
                .map(TrackResponse::fromEntity);
    }

    public Mono<TrackResponse> getTrackById(Long id) {
        return trackRepository.findById(id)
                .switchIfEmpty(Mono.error(
                        new IllegalArgumentException("Track not found with id: " + id)
                ))
                .map(TrackResponse::fromEntity);
    }

    public Mono<TrackAcousticProfileResponse> getAcousticProfileByTrackId(Long id) {
        return trackRepository.findById(id)
                .switchIfEmpty(Mono.error(
                        new IllegalArgumentException("Track not found with id: " + id)
                ))
                .flatMap(track -> {
                    String normalizedKey = validateAndNormalizeCamelotKey(track);
                    validateAcousticMetrics(track);

                    return timelineEventRepository.findByTrackIdOrderByTsSecondsAsc(id)
                            .map(this::mapTimelineEvent)
                            .collectList()
                            .map(timelineEvents -> buildAcousticProfileResponse(track, normalizedKey, timelineEvents));
                });
    }

    @Transactional
    public Mono<TrackAcousticProfileResponse> createTrackWithAcousticProfile(AdminCreateTrackRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(new InvalidTrackMetadataException("Track creation payload must not be null"));
            }

            validateCreateTrackFields(request);
            String normalizedKey = normalizeAndValidateCamelotInput(request.getCamelotKey());
            validateAcousticInputs(request.getBpm(), request.getEnergy(), request.getValence());
            validateTimelineRequests(request.getTimeline());

            Track newTrack = new Track(
                    null,
                    request.getTitle().trim(),
                    request.getArtist().trim(),
                    request.getDurationSeconds(),
                    request.getAudioAssetUrl() != null ? request.getAudioAssetUrl().trim() : null,
                    request.getBpm(),
                    normalizedKey,
                    request.getEnergy(),
                    request.getValence()
            );

            return trackRepository.save(newTrack)
                    .flatMap(savedTrack -> persistTimelineIfProvided(savedTrack.getId(), request.getTimeline(), false)
                            .then(timelineEventRepository.findByTrackIdOrderByTsSecondsAsc(savedTrack.getId())
                                    .map(this::mapTimelineEvent)
                                    .collectList())
                            .map(timelineEvents -> buildAcousticProfileResponse(savedTrack, normalizedKey, timelineEvents)));
        });
    }

    @Transactional
    public Mono<TrackAcousticProfileResponse> upsertAcousticProfile(Long trackId, UpdateAcousticProfileRequest request) {
        return Mono.defer(() -> {
            if (trackId == null) {
                return Mono.error(new InvalidTrackMetadataException("Track ID must not be null"));
            }
            if (request == null) {
                return Mono.error(new InvalidTrackMetadataException("Acoustic profile payload must not be null"));
            }

            String normalizedKey = normalizeAndValidateCamelotInput(request.getCamelotKey());
            validateAcousticInputs(request.getBpm(), request.getEnergy(), request.getValence());
            validateTimelineRequests(request.getTimeline());

            return trackRepository.findById(trackId)
                    .switchIfEmpty(Mono.error(
                            new IllegalArgumentException("Track not found with id: " + trackId)
                    ))
                    .flatMap(existingTrack -> {
                        existingTrack.setBpm(request.getBpm());
                        existingTrack.setCamelotKey(normalizedKey);
                        existingTrack.setEnergy(request.getEnergy());
                        existingTrack.setValence(request.getValence());

                        return trackRepository.save(existingTrack)
                                .flatMap(savedTrack -> persistTimelineIfProvided(
                                                savedTrack.getId(),
                                                request.getTimeline(),
                                                request.getTimeline() != null
                                        )
                                        .then(timelineEventRepository.findByTrackIdOrderByTsSecondsAsc(savedTrack.getId())
                                                .map(this::mapTimelineEvent)
                                                .collectList())
                                        .map(timelineEvents -> buildAcousticProfileResponse(savedTrack, normalizedKey, timelineEvents)));
                    });
        });
    }

    public Mono<TimelineEventDto> addTimelineEvent(Long trackId, TimelineEventRequest request) {
        return Mono.defer(() -> {
            if (trackId == null) {
                return Mono.error(new InvalidTrackMetadataException("Track ID must not be null"));
            }
            validateTimelineRequest(request);

            return trackRepository.findById(trackId)
                    .switchIfEmpty(Mono.error(
                            new IllegalArgumentException("Track not found with id: " + trackId)
                    ))
                    .flatMap(track -> {
                        TrackTimelineEvent event = buildTimelineEntity(track.getId(), null, request);
                        return timelineEventRepository.save(event)
                                .map(this::mapTimelineEvent);
                    });
        });
    }

    public Mono<TimelineEventDto> updateTimelineEvent(Long trackId, Long eventId, TimelineEventRequest request) {
        return Mono.defer(() -> {
            if (trackId == null || eventId == null) {
                return Mono.error(new InvalidTrackMetadataException("Track ID and timeline event ID must not be null"));
            }
            validateTimelineRequest(request);

            return trackRepository.findById(trackId)
                    .switchIfEmpty(Mono.error(
                            new IllegalArgumentException("Track not found with id: " + trackId)
                    ))
                    .flatMap(track -> timelineEventRepository.findByIdAndTrackId(eventId, trackId)
                            .switchIfEmpty(Mono.error(
                                    new IllegalArgumentException("Timeline event not found with id: " + eventId + " for track: " + trackId)
                            ))
                            .flatMap(existingEvent -> {
                                existingEvent.setTsSeconds(request.getTs());
                                existingEvent.setEventType(request.getType().trim());
                                existingEvent.setPayload(serializeTimelinePayload(request.getText().trim()));
                                return timelineEventRepository.save(existingEvent)
                                        .map(this::mapTimelineEvent);
                            }));
        });
    }

    private Mono<Void> persistTimelineIfProvided(
            Long trackId,
            List<TimelineEventRequest> timelineRequests,
            boolean replaceExisting
    ) {
        Mono<Void> deleteStep = replaceExisting
                ? timelineEventRepository.deleteByTrackId(trackId)
                : Mono.empty();

        if (timelineRequests == null || timelineRequests.isEmpty()) {
            return deleteStep;
        }

        List<TrackTimelineEvent> entities = timelineRequests.stream()
                .map(req -> buildTimelineEntity(trackId, null, req))
                .toList();

        return deleteStep.thenMany(timelineEventRepository.saveAll(entities)).then();
    }

    private TrackTimelineEvent buildTimelineEntity(Long trackId, Long eventId, TimelineEventRequest request) {
        return TrackTimelineEvent.builder()
                .id(eventId)
                .trackId(trackId)
                .tsSeconds(request.getTs())
                .eventType(request.getType().trim())
                .payload(serializeTimelinePayload(request.getText().trim()))
                .build();
    }

    private Json serializeTimelinePayload(String text) {
        try {
            String json = objectMapper.writeValueAsString(Map.of("text", text));
            return Json.of(json);
        } catch (Exception ex) {
            throw new InvalidTrackMetadataException("Unable to serialize timeline event payload");
        }
    }

    private TrackAcousticProfileResponse buildAcousticProfileResponse(
            Track track,
            String normalizedKey,
            List<TimelineEventDto> timelineEvents
    ) {
        return TrackAcousticProfileResponse.builder()
                .trackId(track.getId())
                .title(track.getTitle())
                .artist(track.getArtist())
                .acoustic(AcousticFeaturesDto.builder()
                        .bpm(track.getBpm())
                        .camelotKey(normalizedKey)
                        .energy(track.getEnergy())
                        .valence(track.getValence())
                        .build())
                .timeline(timelineEvents != null ? timelineEvents : Collections.emptyList())
                .build();
    }

    private void validateCreateTrackFields(AdminCreateTrackRequest request) {
        if (request.getTitle() == null || request.getTitle().trim().isEmpty()) {
            throw new InvalidTrackMetadataException("Title is required");
        }
        if (request.getTitle().trim().length() > 255) {
            throw new InvalidTrackMetadataException("Title must not exceed 255 characters");
        }
        if (request.getArtist() == null || request.getArtist().trim().isEmpty()) {
            throw new InvalidTrackMetadataException("Artist is required");
        }
        if (request.getArtist().trim().length() > 255) {
            throw new InvalidTrackMetadataException("Artist must not exceed 255 characters");
        }
        if (request.getDurationSeconds() == null || request.getDurationSeconds() <= 0) {
            throw new InvalidTrackMetadataException("Duration seconds must be positive");
        }
    }

    private String normalizeAndValidateCamelotInput(String camelotKey) {
        if (camelotKey == null || camelotKey.trim().isEmpty()) {
            throw new InvalidTrackMetadataException("Camelot key must be one of the 24 valid codes (1A-12A or 1B-12B)");
        }
        String trimmed = camelotKey.trim();
        if (!CAMELOT_PATTERN.matcher(trimmed).matches()) {
            throw new InvalidTrackMetadataException("Camelot key must be one of the 24 valid codes (1A-12A or 1B-12B)");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    private void validateAcousticInputs(BigDecimal bpm, BigDecimal energy, BigDecimal valence) {
        if (bpm == null || bpm.compareTo(BigDecimal.ZERO) <= 0 || bpm.compareTo(MAX_BPM) > 0) {
            throw new InvalidTrackMetadataException("BPM must be positive and at most 9999.99");
        }
        if (energy == null || energy.compareTo(BigDecimal.ZERO) < 0 || energy.compareTo(BigDecimal.ONE) > 0) {
            throw new InvalidTrackMetadataException("Energy must be between 0.0 and 1.0");
        }
        if (valence == null || valence.compareTo(BigDecimal.ZERO) < 0 || valence.compareTo(BigDecimal.ONE) > 0) {
            throw new InvalidTrackMetadataException("Valence must be between 0.0 and 1.0");
        }
    }

    private void validateTimelineRequests(List<TimelineEventRequest> timeline) {
        if (timeline == null) {
            return;
        }
        for (TimelineEventRequest eventRequest : timeline) {
            validateTimelineRequest(eventRequest);
        }
    }

    private void validateTimelineRequest(TimelineEventRequest request) {
        if (request == null) {
            throw new InvalidTrackMetadataException("Timeline event must not be null");
        }
        if (request.getTs() == null || request.getTs() < 0) {
            throw new InvalidTrackMetadataException("Timeline timestamp (ts) must be zero or positive");
        }
        if (request.getType() == null || request.getType().trim().isEmpty()) {
            throw new InvalidTrackMetadataException("Timeline event type is required");
        }
        if (request.getType().trim().length() > 50) {
            throw new InvalidTrackMetadataException("Timeline event type must not exceed 50 characters");
        }
        if (request.getText() == null || request.getText().trim().isEmpty()) {
            throw new InvalidTrackMetadataException("Timeline event text is required");
        }
    }

    private String validateAndNormalizeCamelotKey(Track track) {
        if (track.getCamelotKey() == null) {
            throw new IllegalArgumentException("Track acoustic profile not found or incomplete for id: " + track.getId());
        }
        String trimmed = track.getCamelotKey().trim();
        if (!CAMELOT_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Track acoustic profile not found or incomplete for id: " + track.getId());
        }
        return trimmed.toUpperCase();
    }

    private void validateAcousticMetrics(Track track) {
        if (track.getBpm() == null || track.getBpm().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Track acoustic profile not found or incomplete for id: " + track.getId());
        }
        if (track.getEnergy() == null || track.getEnergy().compareTo(BigDecimal.ZERO) < 0 || track.getEnergy().compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Track acoustic profile not found or incomplete for id: " + track.getId());
        }
        if (track.getValence() == null || track.getValence().compareTo(BigDecimal.ZERO) < 0 || track.getValence().compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Track acoustic profile not found or incomplete for id: " + track.getId());
        }
    }

    private TimelineEventDto mapTimelineEvent(TrackTimelineEvent event) {
        String text = null;
        if (event.getPayload() != null) {
            String jsonStr = event.getPayload().asString();
            try {
                JsonNode root = objectMapper.readTree(jsonStr);
                if (root.has("text")) {
                    text = root.get("text").asText();
                } else if (root.isTextual()) {
                    text = root.asText();
                } else {
                    text = jsonStr;
                }
            } catch (Exception e) {
                text = jsonStr;
            }
        }
        return TimelineEventDto.builder()
                .id(event.getId())
                .ts(event.getTsSeconds())
                .type(event.getEventType())
                .text(text)
                .build();
    }
}
