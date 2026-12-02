package com.aidjstudio.ai_dj_studio.repository;

import com.aidjstudio.ai_dj_studio.entity.DjLounge;
import com.aidjstudio.ai_dj_studio.entity.LoungeStatus;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;

public interface DjLoungeRepository
        extends ReactiveCrudRepository<DjLounge, Long> {

    Mono<Boolean> existsByInviteCode(String inviteCode);

    Mono<DjLounge> findByInviteCode(String inviteCode);

    Flux<DjLounge> findByHostUserIdOrderByCreatedAtDesc(Long hostUserId);

    Flux<DjLounge> findByHostUserIdAndStatusInOrderByCreatedAtDesc(
            Long hostUserId,
            Collection<LoungeStatus> statuses
    );
}
