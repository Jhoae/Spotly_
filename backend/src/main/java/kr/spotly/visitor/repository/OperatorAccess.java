package kr.spotly.visitor.repository;

import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class OperatorAccess {
    private final JdbcTemplate db;

    public OperatorAccess(@Qualifier("eventDataSource") DataSource source) {
        db = new JdbcTemplate(source);
    }

    public void requireOperator(UUID member) {
        if (!Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT FROM venue_catalog.operator_account WHERE member_id=?)", Boolean.class, member))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
