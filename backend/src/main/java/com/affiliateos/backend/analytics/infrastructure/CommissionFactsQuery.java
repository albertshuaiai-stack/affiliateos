package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.application.CommissionFacts;
import com.affiliateos.backend.analytics.application.CommissionFacts.Fact;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only SQL reader for the 4.7 commission read contract (view
 * commission_facts = current state projection; 4.10 never writes 4.7 tables
 * and references no 4.7 classes). Also exposes the 4.7 source freshness
 * (latest observation recorded_at / max metric_date) for the data-freshness
 * endpoint. All queries are workspace-scoped.
 */
@Component
public class CommissionFactsQuery {

    private final JdbcTemplate jdbcTemplate;

    public CommissionFactsQuery(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Fact> load(UUID workspaceId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query(
                """
                SELECT cf.id, cf.offer_id, cf.campaign_id, cf.network_account_id,
                       cf.amount, cf.currency, cf.status, cf.metric_date,
                       o.name AS offer_name, na.label AS network_label
                FROM commission_facts cf
                LEFT JOIN offers o
                       ON o.id = cf.offer_id AND o.workspace_id = cf.workspace_id
                LEFT JOIN network_accounts na
                       ON na.id = cf.network_account_id AND na.workspace_id = cf.workspace_id
                WHERE cf.workspace_id = ? AND cf.metric_date BETWEEN ? AND ?
                ORDER BY cf.metric_date, cf.currency, cf.status, cf.offer_id, cf.network_account_id, cf.id
                """,
                (rs, rowNum) -> new Fact(
                        rs.getObject("id", UUID.class),
                        rs.getObject("offer_id", UUID.class),
                        rs.getObject("campaign_id", UUID.class),
                        rs.getObject("network_account_id", UUID.class),
                        rs.getBigDecimal("amount"),
                        rs.getString("currency"),
                        rs.getString("status"),
                        rs.getObject("metric_date", LocalDate.class),
                        rs.getString("offer_name"),
                        rs.getString("network_label")
                ),
                workspaceId, Date.valueOf(from), Date.valueOf(to)
        );
    }

    /**
     * 4.7 source freshness: latest observation recorded_at (system record
     * time, R3-02 double-time) and latest commission metric_date.
     */
    public TrackingFactsQuery.SourceFreshness freshness(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                """
                SELECT (SELECT MAX(recorded_at) FROM commission_platform_observations WHERE workspace_id = ?) AS last_success_at,
                       (SELECT MAX(metric_date) FROM commission_facts WHERE workspace_id = ?) AS max_metric_date
                """,
                (rs, rowNum) -> {
                    java.sql.Timestamp last = rs.getTimestamp("last_success_at");
                    return new TrackingFactsQuery.SourceFreshness(
                            last == null ? null : last.toInstant(),
                            rs.getObject("max_metric_date", LocalDate.class));
                },
                workspaceId, workspaceId
        );
    }
}
