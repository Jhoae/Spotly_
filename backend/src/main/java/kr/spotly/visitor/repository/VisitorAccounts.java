package kr.spotly.visitor.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import kr.spotly.visitor.dto.VisitorAuth.Member;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("visitor-auth")
public class VisitorAccounts {
    public record Credentials(Member member, String hash) {}
    private final JdbcTemplate jdbc;

    public VisitorAccounts(@Qualifier("eventDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    public boolean register(Member member, String hash) {
        return jdbc.update("""
                INSERT INTO visitor_accounts(id, login_id, password_hash) VALUES (?, ?, ?)
                ON CONFLICT (login_id) DO NOTHING
                """, member.id(), member.loginId(), hash) == 1;
    }

    public Optional<Credentials> byLoginId(String loginId) {
        return jdbc.query("SELECT id, login_id, COALESCE(display_name, login_id) AS display_name, password_hash FROM visitor_accounts WHERE login_id = ?",
                (rs, row) -> new Credentials(member(rs), rs.getString("password_hash")), loginId)
                .stream().findFirst();
    }

    public Optional<Member> byId(UUID id) {
        return jdbc.query("SELECT id, login_id, COALESCE(display_name, login_id) AS display_name FROM visitor_accounts WHERE id = ?",
                (rs, row) -> member(rs), id).stream().findFirst();
    }

    private static Member member(ResultSet rs) throws SQLException {
        return new Member(rs.getObject("id", UUID.class), rs.getString("login_id"), rs.getString("display_name"));
    }
}
