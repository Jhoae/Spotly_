package kr.spotly.maintenance;

import java.net.URI;
import java.util.Set;
import kr.spotly.persistence.WorkflowPersistenceConfiguration;
import kr.spotly.workflow.repository.WorkflowDeliveryRepository;
import kr.spotly.workflow.service.ApprovalService;
import kr.spotly.workflow.service.JiraApprovalSource;
import kr.spotly.workflow.service.JiraApprovalSync;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Jira의 현재 승인을 작업용 MySQL에 한 번 반영하고 종료한다. */
public final class JiraApprovalImport {
    private JiraApprovalImport() {}

    // 일반 앱의 컴포넌트 탐색에 등록하지 않는다. 이 명령은 작업 DB와 Jira 원본만 사용한다.
    @EnableAutoConfiguration
    @Import({WorkflowPersistenceConfiguration.class, WorkflowDeliveryRepository.class, ApprovalService.class,
            JiraApprovalSource.class, JiraApprovalSync.class})
    static class WorkflowConfiguration {}

    public static void main(String[] args) {
        try {
            String issueKey = issueKey(args);
            var application = new SpringApplicationBuilder(WorkflowConfiguration.class)
                    .web(WebApplicationType.NONE)
                    .initializers(context -> validateSettings(context.getEnvironment()));
            try (var context = application.run("--spring.main.web-application-type=none",
                    "--spring.main.banner-mode=off", "--logging.level.root=OFF")) {
                System.out.println(reconcile(issueKey, context.getBean(JiraApprovalSync.class),
                        context.getBean(JdbcTemplate.class)));
            }
        } catch (Exception failure) {
            // 원인 체인에는 원격 주소나 요청 세부 정보가 있을 수 있어 설정 오류만 선별해 출력한다.
            Throwable cause = failure;
            while (!(cause instanceof SettingsException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            System.err.println(cause instanceof SettingsException ? cause.getMessage()
                    : "Jira 원본 조회 또는 로컬 MySQL 기록에 실패했습니다. Jira 읽기 권한과 로컬 DB 연결을 확인하세요.");
            System.exit(1);
        }
    }

    static String issueKey(String[] args) {
        if (args.length != 1 || args[0].length() > 100 || !args[0].matches("[A-Z][A-Z0-9_]*-[1-9][0-9]*")) {
            throw new SettingsException("Jira 이슈 키 하나를 지정하세요. 예: SPOT-4");
        }
        return args[0];
    }

    static void validateSettings(Environment environment) {
        for (String name : new String[]{"spotly.workflow.approver-id", "spotly.jira.site", "spotly.jira.project-key",
                "spotly.jira.ready-status-id", "spotly.jira.email", "spotly.jira.api-token"}) {
            if (environment.getProperty(name, "").isBlank()) {
                throw new SettingsException("필수 설정을 입력하세요: " + name);
            }
        }
        String url = environment.getProperty("spring.datasource.hikari.jdbc-url");
        if (url == null) {
            url = environment.getProperty("spring.datasource.url", "");
        }
        try {
            URI target = URI.create(url.startsWith("jdbc:") ? url.substring(5) : "");
            if ("mysql".equals(target.getScheme()) && target.getHost() != null
                    && Set.of("localhost", "127.0.0.1", "[::1]").contains(target.getHost())
                    && target.getUserInfo() == null) return;
        } catch (IllegalArgumentException ignored) {
            // 입력 URL에는 자격 증명이 포함될 수 있다.
        }
        throw new SettingsException("작업 DB 주소를 로컬 MySQL로 지정하세요. 예: jdbc:mysql://127.0.0.1:13306/spotly_fixture");
    }

    static String reconcile(String issueKey, JiraApprovalSync approvals, JdbcTemplate mysql) {
        ApprovalService.Result result = approvals.reconcile(issueKey);
        String jobs = mysql.query("""
                SELECT id, approval_revision, input_version, COUNT(*) OVER () AS job_count
                FROM workflow_job WHERE issue_key = ? ORDER BY id DESC LIMIT 1
                """, rows -> {
                    if (!rows.next()) return "이 이슈의 누적 작업 0건";
                    return "최근 작업 ID " + rows.getLong("id") + " · 승인 버전 " + rows.getLong("approval_revision")
                            + " · 입력 버전 " + rows.getLong("input_version") + " · 이 이슈의 누적 작업 "
                            + rows.getLong("job_count") + "건";
                }, issueKey);
        return "이슈 " + issueKey + " · 처리 결과 " + result + " · " + jobs;
    }

    private static class SettingsException extends IllegalArgumentException {
        SettingsException(String message) {
            super(message);
        }
    }
}
