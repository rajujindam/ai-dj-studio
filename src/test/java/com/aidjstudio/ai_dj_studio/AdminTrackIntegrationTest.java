package com.aidjstudio.ai_dj_studio;

import com.aidjstudio.ai_dj_studio.dto.track.AdminCreateTrackRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventDto;
import com.aidjstudio.ai_dj_studio.dto.track.TimelineEventRequest;
import com.aidjstudio.ai_dj_studio.dto.track.TrackAcousticProfileResponse;
import com.aidjstudio.ai_dj_studio.dto.track.UpdateAcousticProfileRequest;
import com.aidjstudio.ai_dj_studio.entity.Track;
import com.aidjstudio.ai_dj_studio.entity.TrackTimelineEvent;
import com.aidjstudio.ai_dj_studio.repository.TrackRepository;
import com.aidjstudio.ai_dj_studio.repository.TrackTimelineEventRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class AdminTrackIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private TrackRepository trackRepository;

    @Autowired
    private TrackTimelineEventRepository timelineEventRepository;

    @Autowired
    private JwtEncoder jwtEncoder;

    private Track existingTrack;
    private final List<Long> createdTrackIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Track track = new Track(
                null,
                "Seed Track For Admin",
                "Seed Artist",
                200,
                "https://cdn.aidj.com/audio/seed-admin.mp3",
                new BigDecimal("120.00"),
                "5A",
                new BigDecimal("0.600"),
                new BigDecimal("0.500")
        );
        existingTrack = trackRepository.save(track).block();
        assertNotNull(existingTrack);
        assertNotNull(existingTrack.getId());
        createdTrackIds.add(existingTrack.getId());
    }

    @AfterEach
    void tearDown() {
        for (Long trackId : createdTrackIds) {
            timelineEventRepository.deleteByTrackId(trackId).block();
            trackRepository.deleteById(trackId).block();
        }
        createdTrackIds.clear();
    }

    private String generateToken(String role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("ai-dj-studio")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .subject("1")
                .claim("email", role.toLowerCase() + "@example.com")
                .claim("role", role)
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private AdminCreateTrackRequest validCreateRequest() {
        return AdminCreateTrackRequest.builder()
                .title("Midnight Velvet")
                .artist("Elena Vance")
                .durationSeconds(245)
                .audioAssetUrl("https://cdn.aidj.com/audio/midnight-velvet.mp3")
                .bpm(new BigDecimal("124.50"))
                .camelotKey("9a")
                .energy(new BigDecimal("0.840"))
                .valence(new BigDecimal("0.620"))
                .timeline(List.of(
                        TimelineEventRequest.builder()
                                .ts(48)
                                .type("drop")
                                .text("Deep sub-bass drop enters cleanly.")
                                .build(),
                        TimelineEventRequest.builder()
                                .ts(12)
                                .type("sample_credit")
                                .text("Features vintage Rhodes loop from 1979.")
                                .build()
                ))
                .build();
    }

    private UpdateAcousticProfileRequest validUpdateRequest() {
        return UpdateAcousticProfileRequest.builder()
                .bpm(new BigDecimal("128.00"))
                .camelotKey("12B")
                .energy(new BigDecimal("0.910"))
                .valence(new BigDecimal("0.775"))
                .build();
    }

    // ==========================================
    // AUTHORIZATION & AUTHENTICATION TESTS
    // ==========================================

    @Test
    void createTrack_unauthenticated_shouldReturnUnauthorized() {
        webTestClient.post()
                .uri("/api/v1/admin/tracks")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(validCreateRequest())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void createTrack_listenerRole_shouldReturnForbidden() {
        String listenerToken = generateToken("LISTENER");

        webTestClient.post()
                .uri("/api/v1/admin/tracks")
                .headers(h -> h.setBearerAuth(listenerToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(validCreateRequest())
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void upsertAcousticProfile_hostRole_shouldReturnForbidden() {
        String hostToken = generateToken("HOST");

        webTestClient.put()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                .headers(h -> h.setBearerAuth(hostToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(validUpdateRequest())
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void addTimelineEvent_coDjRole_shouldReturnForbidden() {
        String coDjToken = generateToken("CO_DJ");

        webTestClient.post()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/timeline")
                .headers(h -> h.setBearerAuth(coDjToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new TimelineEventRequest(10, "intro", "Soft pad intro"))
                .exchange()
                .expectStatus().isForbidden();
    }

    // ==========================================
    // VALID PAYLOAD & PERSISTENCE TESTS
    // ==========================================

    @Test
    void createTrack_adminRole_validPayload_shouldPersistTrackAndOrderedTimeline() {
        String adminToken = generateToken("ADMIN");

        TrackAcousticProfileResponse response = webTestClient.post()
                .uri("/api/v1/admin/tracks")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(validCreateRequest())
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TrackAcousticProfileResponse.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(response);
        assertNotNull(response.getTrackId());
        createdTrackIds.add(response.getTrackId());

        assertEquals("Midnight Velvet", response.getTitle());
        assertEquals("Elena Vance", response.getArtist());
        assertEquals(new BigDecimal("124.50"), response.getAcoustic().getBpm());
        assertEquals("9A", response.getAcoustic().getCamelotKey());
        assertEquals(new BigDecimal("0.840"), response.getAcoustic().getEnergy());
        assertEquals(new BigDecimal("0.620"), response.getAcoustic().getValence());
        assertEquals(2, response.getTimeline().size());
        assertEquals(12, response.getTimeline().get(0).getTs());
        assertEquals(48, response.getTimeline().get(1).getTs());

        // Verify persistence directly in PostgreSQL
        Track persistedTrack = trackRepository.findById(response.getTrackId()).block();
        assertNotNull(persistedTrack);
        assertEquals("9A", persistedTrack.getCamelotKey());
        assertEquals(new BigDecimal("124.50"), persistedTrack.getBpm());

        List<TrackTimelineEvent> persistedEvents = timelineEventRepository
                .findByTrackIdOrderByTsSecondsAsc(response.getTrackId())
                .collectList()
                .block();
        assertNotNull(persistedEvents);
        assertEquals(2, persistedEvents.size());
        assertEquals("sample_credit", persistedEvents.get(0).getEventType());
        assertEquals("drop", persistedEvents.get(1).getEventType());

        // Verify via public GET acoustic-profile endpoint
        webTestClient.get()
                .uri("/api/v1/tracks/" + response.getTrackId() + "/acoustic-profile")
                .headers(h -> h.setBearerAuth(adminToken))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.acoustic.camelotKey").isEqualTo("9A")
                .jsonPath("$.timeline.length()").isEqualTo(2);
    }

    @Test
    void upsertAcousticProfile_adminRole_validBoundaryValues_shouldPersistChanges() {
        String adminToken = generateToken("ADMIN");

        // Pre-populate an existing timeline event to verify omission of timeline preserves it
        TrackTimelineEvent initialEvent = TrackTimelineEvent.builder()
                .trackId(existingTrack.getId())
                .tsSeconds(5)
                .eventType("intro")
                .payload(Json.of("{\"text\":\"Initial intro\"}"))
                .build();
        timelineEventRepository.save(initialEvent).block();

        UpdateAcousticProfileRequest boundaryUpdate = UpdateAcousticProfileRequest.builder()
                .bpm(new BigDecimal("92.00"))
                .camelotKey("1a")
                .energy(new BigDecimal("0.000"))
                .valence(new BigDecimal("1.000"))
                .build();

        webTestClient.put()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(boundaryUpdate)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.trackId").isEqualTo(existingTrack.getId())
                .jsonPath("$.acoustic.bpm").isEqualTo(92.0)
                .jsonPath("$.acoustic.camelotKey").isEqualTo("1A")
                .jsonPath("$.acoustic.energy").isEqualTo(0.0)
                .jsonPath("$.acoustic.valence").isEqualTo(1.0)
                .jsonPath("$.timeline.length()").isEqualTo(1);

        Track reloaded = trackRepository.findById(existingTrack.getId()).block();
        assertNotNull(reloaded);
        assertEquals("1A", reloaded.getCamelotKey());
        assertEquals(0, reloaded.getEnergy().compareTo(BigDecimal.ZERO));
        assertEquals(0, reloaded.getValence().compareTo(BigDecimal.ONE));

        // Now update with explicit timeline array to verify replacement
        UpdateAcousticProfileRequest replaceTimelineUpdate = UpdateAcousticProfileRequest.builder()
                .bpm(new BigDecimal("128.00"))
                .camelotKey("12B")
                .energy(new BigDecimal("0.750"))
                .valence(new BigDecimal("0.500"))
                .timeline(List.of(
                        new TimelineEventRequest(30, "trivia", "Replaced timeline entry.")
                ))
                .build();

        webTestClient.put()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(replaceTimelineUpdate)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.acoustic.camelotKey").isEqualTo("12B")
                .jsonPath("$.timeline.length()").isEqualTo(1)
                .jsonPath("$.timeline[0].type").isEqualTo("trivia")
                .jsonPath("$.timeline[0].text").isEqualTo("Replaced timeline entry.");
    }

    @Test
    void addAndUpdateTimelineEvent_adminRole_shouldPersistChanges() {
        String adminToken = generateToken("ADMIN");

        TimelineEventDto created = webTestClient.post()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/timeline")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new TimelineEventRequest(25, "bio", "Produced in Detroit."))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TimelineEventDto.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(created);
        assertNotNull(created.getId());
        assertEquals(25, created.getTs());
        assertEquals("bio", created.getType());
        assertEquals("Produced in Detroit.", created.getText());

        webTestClient.put()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/timeline/" + created.getId())
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new TimelineEventRequest(35, "trivia", "Produced in Detroit on analog tape."))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(created.getId())
                .jsonPath("$.ts").isEqualTo(35)
                .jsonPath("$.type").isEqualTo("trivia")
                .jsonPath("$.text").isEqualTo("Produced in Detroit on analog tape.");

        TrackTimelineEvent persisted = timelineEventRepository.findById(created.getId()).block();
        assertNotNull(persisted);
        assertEquals(35, persisted.getTsSeconds());
        assertEquals("trivia", persisted.getEventType());
    }

    // ==========================================
    // INVALID FIELD VALIDATION TESTS (400)
    // ==========================================

    @Test
    void upsertAcousticProfile_zeroOrNegativeBpm_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        for (BigDecimal badBpm : List.of(BigDecimal.ZERO, new BigDecimal("-120.00"))) {
            UpdateAcousticProfileRequest bad = validUpdateRequest();
            bad.setBpm(badBpm);

            webTestClient.put()
                    .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                    .headers(h -> h.setBearerAuth(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(bad)
                    .exchange()
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.message").isNotEmpty();
        }
    }

    @Test
    void upsertAcousticProfile_invalidCamelotKeys_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        for (String badKey : List.of("0A", "13A", "12C", "08A", "invalid", "")) {
            UpdateAcousticProfileRequest bad = validUpdateRequest();
            bad.setCamelotKey(badKey);

            webTestClient.put()
                    .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                    .headers(h -> h.setBearerAuth(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(bad)
                    .exchange()
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.message").isNotEmpty();
        }
    }

    @Test
    void upsertAcousticProfile_invalidEnergy_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        for (BigDecimal badEnergy : List.of(new BigDecimal("-0.01"), new BigDecimal("1.01"))) {
            UpdateAcousticProfileRequest bad = validUpdateRequest();
            bad.setEnergy(badEnergy);

            webTestClient.put()
                    .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                    .headers(h -> h.setBearerAuth(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(bad)
                    .exchange()
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.message").isNotEmpty();
        }
    }

    @Test
    void upsertAcousticProfile_invalidValence_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        for (BigDecimal badValence : List.of(new BigDecimal("-0.10"), new BigDecimal("1.20"))) {
            UpdateAcousticProfileRequest bad = validUpdateRequest();
            bad.setValence(badValence);

            webTestClient.put()
                    .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/acoustic-profile")
                    .headers(h -> h.setBearerAuth(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(bad)
                    .exchange()
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.message").isNotEmpty();
        }
    }

    @Test
    void createTrack_missingTitleOrNonPositiveDuration_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        AdminCreateTrackRequest blankTitle = validCreateRequest();
        blankTitle.setTitle("   ");

        webTestClient.post()
                .uri("/api/v1/admin/tracks")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(blankTitle)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo(400);

        AdminCreateTrackRequest zeroDuration = validCreateRequest();
        zeroDuration.setDurationSeconds(0);

        webTestClient.post()
                .uri("/api/v1/admin/tracks")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(zeroDuration)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo(400);
    }

    @Test
    void addTimelineEvent_invalidFields_shouldReturnBadRequest() {
        String adminToken = generateToken("ADMIN");

        List<TimelineEventRequest> badRequests = List.of(
                new TimelineEventRequest(-1, "drop", "Valid text"),
                new TimelineEventRequest(10, "   ", "Valid text"),
                new TimelineEventRequest(10, "drop", "   ")
        );

        for (TimelineEventRequest bad : badRequests) {
            webTestClient.post()
                    .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/timeline")
                    .headers(h -> h.setBearerAuth(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(bad)
                    .exchange()
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.message").isNotEmpty();
        }
    }

    // ==========================================
    // NOT-FOUND TESTS (404)
    // ==========================================

    @Test
    void upsertAcousticProfile_notFoundTrack_shouldReturnNotFound() {
        String adminToken = generateToken("ADMIN");

        webTestClient.put()
                .uri("/api/v1/admin/tracks/999999/acoustic-profile")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(validUpdateRequest())
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.status").isEqualTo(404)
                .jsonPath("$.message").isEqualTo("Track not found with id: 999999");
    }

    @Test
    void addTimelineEvent_notFoundTrack_shouldReturnNotFound() {
        String adminToken = generateToken("ADMIN");

        webTestClient.post()
                .uri("/api/v1/admin/tracks/999999/timeline")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new TimelineEventRequest(10, "intro", "Intro text"))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.status").isEqualTo(404)
                .jsonPath("$.message").isEqualTo("Track not found with id: 999999");
    }

    @Test
    void updateTimelineEvent_notFoundEventOrWrongTrack_shouldReturnNotFound() {
        String adminToken = generateToken("ADMIN");

        webTestClient.put()
                .uri("/api/v1/admin/tracks/" + existingTrack.getId() + "/timeline/999999")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new TimelineEventRequest(10, "intro", "Updated text"))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.status").isEqualTo(404);
    }
}
