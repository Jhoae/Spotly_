package kr.spotly.persistence.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 보관된 PostgreSQL Flyway JDBC V2의 타입·설명·체크섬을 검증하기 위한 메타데이터. */
public final class V2__import_legacy_events extends BaseJavaMigration {
    @Override
    public void migrate(Context context) {
        throw new IllegalStateException("구버전 행사 이관은 importLegacyEvents 작업으로 실행하세요.");
    }
}
