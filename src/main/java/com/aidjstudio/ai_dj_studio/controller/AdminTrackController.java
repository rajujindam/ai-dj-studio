package com.aidjstudio.ai_dj_studio.controller;

import com.aidjstudio.ai_dj_studio.dto.track.AdminCreateTrackRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventDto;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TrackAcousticProfileResponse;
import com.aidjstudio.ai_dj_studio.dto.track.UpdateAcousticProfileRequest;
import com.aidjstudio.ai_dj_studio.service.TrackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/admin/tracks")
@RequiredArgsConstructor
public class AdminTrackController {

    private final TrackService trackService;

    @PostMapping
    public Mono<ResponseEntity<TrackAcousticProfileResponse>> createTrackWithAcousticProfile(
            @Valid @RequestBody AdminCreateTrackRequest request
    ) {
        return trackService.createTrackWithAcousticProfile(request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PutMapping("/{trackId}/acoustic-profile")
    public Mono<ResponseEntity<TrackAcousticProfileResponse>> upsertAcousticProfile(
            @PathVariable Long trackId,
            @Valid @RequestBody UpdateAcousticProfileRequest request
    ) {
        return trackService.upsertAcousticProfile(trackId, request)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{trackId}/timeline")
    public Mono<ResponseEntity<TimelineEventDto>> addTimelineEvent(
            @PathVariable Long trackId,
            @Valid @RequestBody TimelineEventRequest request
    ) {
        return trackService.addTimelineEvent(trackId, request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PutMapping("/{trackId}/timeline/{eventId}")
    public Mono<ResponseEntity<TimelineEventDto>> updateTimelineEvent(
            @PathVariable Long trackId,
            @PathVariable Long eventId,
            @Valid @RequestBody TimelineEventRequest request
    ) {
        return trackService.updateTimelineEvent(trackId, eventId, request)
                .map(ResponseEntity::ok);
    }
}
