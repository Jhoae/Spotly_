package kr.spotly.probe;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import kr.spotly.SpotlyApplication;
import kr.spotly.workflow.dto.ApprovalSnapshot;
import kr.spotly.workflow.service.ApprovalService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = SpotlyApplication.class, properties = "spotly.workflow.approver-id=risk-reviewer")
@AutoConfigureMockMvc
@ActiveProfiles({"public", "visitor-auth"})
@Testcontainers
class PrRiskProbe {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");
    @Container static final PostgreSQLContainer<?> EVENTS = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"))
            .withCopyToContainer(Transferable.of("#!/bin/sh\n", 0755), "/docker-entrypoint-initdb.d/10_postgis.sh");

    @DynamicPropertySource
    static void databases(DynamicPropertyRegistry props) {
        props.add("SPOTLY_DB_URL", MYSQL::getJdbcUrl);
        props.add("SPOTLY_DB_USERNAME", MYSQL::getUsername);
        props.add("SPOTLY_DB_PASSWORD", MYSQL::getPassword);
        props.add("SPOTLY_EVENT_DB_URL", EVENTS::getJdbcUrl);
        props.add("SPOTLY_EVENT_DB_USERNAME", EVENTS::getUsername);
        props.add("SPOTLY_EVENT_DB_PASSWORD", EVENTS::getPassword);
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        props.add("spotly.auth.jwt-key", () -> Base64.getEncoder().encodeToString(key));
    }

    @Autowired ApprovalService approvals;
    @Autowired @Qualifier("eventDataSource") DataSource events;
    @Autowired @Qualifier("dataSource") DataSource workflow;
    @Autowired MockMvc web;
    @Autowired ObjectMapper json;

    @Test
    void approval() {
        // Given — 승인된 작업이 대기 중일 때 동일 이슈에 최신 철회 이력이 도착한다.
        var ready = new ApprovalSnapshot("SPOT-501", 1, 1, true, 1L, "risk-reviewer");
        assertThat(approvals.receiveJira(ready)).isEqualTo(ApprovalService.Result.QUEUED);
        var revoked = new ApprovalSnapshot("SPOT-501", 2, 1, false, null, null);
        // When — 철회 후 예전 승인 알림이 한 번 더 도착한다.
        approvals.receiveJira(revoked);
        approvals.receiveJira(ready);
        // Then — 기존 작업 하나만 취소 상태로 남는다.
        assertThat(new JdbcTemplate(workflow).queryForList(
                "select status from workflow_job where issue_key=?", String.class, ready.issueKey()))
                .containsExactly("CANCELLED");
    }

    String account() throws Exception {
        String data = json.writeValueAsString(Map.of("loginId", UUID.randomUUID().toString(),
                "password", UUID.randomUUID().toString()));
        var signup = web.perform(post("/api/auth/signup").contentType("application/json").content(data))
                .andExpect(status().isCreated()).andReturn();
        return "Bearer " + json.readTree(signup.getResponse().getContentAsByteArray()).required("accessToken").asText();
    }

    @Test
    void booking() throws Exception {
        // Given — 독립 DB에 정원 1명인 회차와 회원 두 명을 준비한다.
        var db = new JdbcTemplate(events);
        long event = db.queryForObject("insert into events(title,start_date,end_date) " +
                "values ('PR 검증',current_date,current_date+2) returning id", Long.class);
        long session = db.queryForObject("insert into event_session(event_id,starts_at,cancel_before,capacity," +
                "meeting_place,authorization_reference) values (?,now()+interval '2 days',now()+interval '1 day'," +
                "1,'검사 장소','검사 회차') returning id", Long.class, event);
        var members = List.of(account(), account());
        var requestId = UUID.randomUUID().toString();
        var start = new CyclicBarrier(2);
        // When — 두 회원이 같은 회차를 동시에 신청한다.
        List<MvcResult> results;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var calls = members.stream().<Callable<MvcResult>>map(token -> () -> {
                start.await(10, TimeUnit.SECONDS);
                return web.perform(post("/api/member/sessions/" + session + "/booking")
                        .header("Authorization", token).header("Idempotency-Key", requestId)).andReturn();
            }).toList();
            var futures = pool.invokeAll(calls, 20, TimeUnit.SECONDS);
            results = List.of(futures.get(0).get(), futures.get(1).get());
        }
        // Then — 정확히 한 명만 예약하고 자신의 목록에서 확인한다. 취소하면 DB의 활성 예약이 사라진다.
        var statuses = results.stream().map(r -> r.getResponse().getStatus()).toList();
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        int winner = statuses.indexOf(200);
        String id = json.readTree(results.get(winner).getResponse().getContentAsByteArray()).required("id").asText();
        web.perform(get("/api/member/bookings").header("Authorization", members.get(1 - winner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        web.perform(get("/api/member/bookings").header("Authorization", members.get(winner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        web.perform(delete("/api/member/bookings/" + id).header("Authorization", members.get(1 - winner)))
                .andExpect(status().isNotFound());
        web.perform(delete("/api/member/bookings/" + id).header("Authorization", members.get(winner)))
                .andExpect(status().isOk());
        web.perform(post("/api/member/sessions/" + session + "/booking")
                        .header("Authorization", members.get(winner)).header("Idempotency-Key", requestId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("CANCELED"));
        assertThat(db.queryForObject("select count(*) from visitor_booking where session_id=? and canceled_at is null",
                Integer.class, session)).isZero();
    }
}
