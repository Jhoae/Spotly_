package kr.spotly.maintenance;

import java.util.Arrays;
import java.util.stream.Collectors;
import kr.spotly.persistence.WorkflowPersistenceConfiguration;
import kr.spotly.visitor.config.VisitorWebSecurity;
import kr.spotly.workflow.controller.LiveWorkerController;
import kr.spotly.workflow.controller.WorkflowIngressController;
import kr.spotly.workflow.controller.WorkerQueueController;
import kr.spotly.workflow.dto.LiveWorker;
import kr.spotly.workflow.repository.WorkflowDeliveryRepository;
import kr.spotly.workflow.service.ApprovalService;
import kr.spotly.workflow.service.JiraApprovalSource;
import kr.spotly.workflow.service.JiraApprovalSync;
import kr.spotly.workflow.service.LiveApprovedJob;
import kr.spotly.workflow.service.LiveWorkerService;
import kr.spotly.workflow.service.WorkerToken;
import kr.spotly.workflow.service.WorkflowIngressCredentials;
import kr.spotly.workflow.service.WorkerWakeups;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RequestPredicates;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

/** 로컬 작업자 전용 진입점. 행사 DB 없이 작업 MySQL과 Jira로 임대를 검증한다. */
public final class LocalWorkerServer {
    private LocalWorkerServer() {}

    @EnableAutoConfiguration
    @Import({WorkflowPersistenceConfiguration.class, WorkflowDeliveryRepository.class, ApprovalService.class,
            JiraApprovalSource.class, JiraApprovalSync.class, LiveApprovedJob.class, LiveWorkerService.class,
            WorkerToken.class, LiveWorkerController.class, VisitorWebSecurity.class, WorkerQueueController.class,
            WorkerWakeups.class, WorkflowIngressController.class, WorkflowIngressCredentials.class})
    static class WorkerConfiguration {
        // 이 진입점에서 작업별로 지정한 직전 시도만 재개한다. 일반 앱과 웹훅은 경로를 등록하지 않는다.
        @Bean
        @ConditionalOnProperty(name = "SPOTLY_LOCAL_RESUME_JOBS")
        RouterFunction<ServerResponse> localResume(WorkerToken token, LiveWorkerService worker,
                @Value("${SPOTLY_LOCAL_RESUME_JOBS}") String jobs) {
            var allowed = Arrays.stream(jobs.split(",", -1)).map(String::strip).map(entry -> {
                if (!entry.matches("[1-9][0-9]*:[1-9][0-9]*")) {
                    throw new IllegalArgumentException("재개 대상은 작업번호:직전시도 형식으로 지정하세요.");
                }
                return entry.split(":");
            }).collect(Collectors.toUnmodifiableMap(pair -> pair[0], pair -> Long.parseLong(pair[1])));
            return RouterFunctions.route().POST("/api/worker/jobs/{jobId:[0-9]+}/resume",
                    RequestPredicates.contentType(MediaType.APPLICATION_JSON), request -> {
                        if (!"127.0.0.1".equals(request.servletRequest().getRemoteAddr())) {
                            return ServerResponse.status(HttpStatus.FORBIDDEN).build();
                        }
                        if (!token.accepts(request.headers().firstHeader(HttpHeaders.AUTHORIZATION))) {
                            return ServerResponse.status(HttpStatus.UNAUTHORIZED)
                                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
                        }
                        String id = request.pathVariable("jobId");
                        var resume = request.body(LiveWorker.Resume.class);
                        if (!Long.valueOf(resume.attempt()).equals(allowed.get(id))) {
                            return ServerResponse.status(HttpStatus.FORBIDDEN).build();
                        }
                        try {
                            worker.resumeScope(Long.parseLong(id), resume);
                            return ServerResponse.noContent().build();
                        } catch (IllegalStateException unavailable) {
                            return ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE).build();
                        }
                    }).build();
        }
    }

    public static void main(String[] args) {
        String[] profiles = System.getenv("SPOTLY_JIRA_WEBHOOK_SECRET") == null
                ? new String[]{"live-worker"} : new String[]{"live-worker", "jira-intake"};
        var context = (ServletWebServerApplicationContext) new SpringApplicationBuilder(WorkerConfiguration.class)
                .profiles(profiles)
                .initializers(c -> JiraApprovalImport.validateSettings(c.getEnvironment()))
                .run("--server.address=127.0.0.1", "--server.port=" + System.getenv().getOrDefault("SPOTLY_LOCAL_WORKER_PORT", "0"),
                        "--spring.main.banner-mode=off",
                        "--logging.level.root=ERROR", "--spring.flyway.enabled=false");
        System.out.println("SPOTLY_WORKER_PORT=" + context.getWebServer().getPort());
    }
}
