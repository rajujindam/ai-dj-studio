package com.aidjstudio.ai_dj_studio.repository;

import com.aidjstudio.ai_dj_studio.entity.TrackTimelineEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;

public interface TrackTimelineEventRepository extends ReactiveCrudRepository<TrackTimelineEvent, Long> {

    Flux<TrackTimelineEvent> findByTrackIdOrderByTsSecondsAsc(Long trackId);

    Flux<TrackTimelineEvent> findByTrackIdInOrderByTsSecondsAsc(Collection<Long> trackIds);

    Mono<TrackTimelineEvent> findByIdAndTrackId(Long id, Long trackId);

    Mono<Void> deleteByTrackId(Long trackId);
}
