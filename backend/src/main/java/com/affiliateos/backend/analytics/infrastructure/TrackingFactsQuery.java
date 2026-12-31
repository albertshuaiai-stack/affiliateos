package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.application.TrackingFacts;
import com.affiliateos.backend.analytics.application.TrackingFacts.AccountFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.CampaignFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.ConversionFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.CostFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.FxFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.MappingFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.OfferFact;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only SQL reader for 4.6 tracking facts (4.10 §9: 4.10 reads 4.6 tables
 * read-only and never writes/mutates them; no 4.6 classes are referenced).
 * All queries are workspace-scoped.
 */
@Component
public class TrackingFactsQuery {

    private final JdbcTemplate jdbcTemplate;

    public TrackingFactsQuery(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public TrackingFacts load(UUID workspaceId, LocalDate from, LocalDate to, Instant asOf) {
        List<CostFact> costs = jdbcTemplate.query(
                """
                SELECT report_date, currency, google_ads_customer_id, google_ads_campaign_id,
                       google_ads_adgroup_id, impressions, clicks, cost
                FROM google_ads_daily_metrics
                WHERE workspace_id = ? AND report_date BETWEEN ? AND ?
                ORDER BY report_date, currency, google_ads_customer_id,
                         google_ads_campaign_id, google_ads_adgroup_id
                """,
                (rs, rowNum) -> new CostFact(
                        rs.getObject("report_date", LocalDate.class),
                        rs.getString("currency"),
                        rs.getString("google_ads_customer_id"),
                        rs.getString("google_ads_campaign_id"),
                        rs.getString("google_ads_adgroup_id"),
                        rs.getLong("impressions"),
                        rs.getLong("clicks"),
                        scale(rs.getBigDecimal("cost"))
                ),
                workspaceId, Date.valueOf(from), Date.valueOf(to)
        );

        List<ConversionFact> conversions = jdbcTemplate.query(
                """
                SELECT COALESCE(campaign_local_date,
                                (conversion_time AT TIME ZONE 'UTC')::date,
                                (received_at AT TIME ZONE 'UTC')::date) AS bucket_date,
                       campaign_local_date,
                       match_status, status, commission_amount, commission_currency,
                       campaign_id, offer_id, external_account_id
                FROM conversions
                WHERE workspace_id = ? AND is_test = false
                  AND COALESCE(campaign_local_date,
                               (conversion_time AT TIME ZONE 'UTC')::date,
                               (received_at AT TIME ZONE 'UTC')::date) BETWEEN ? AND ?
                ORDER BY bucket_date, id
                """,
                (rs, rowNum) -> {
                    LocalDate bucketDate = rs.getObject("bucket_date", LocalDate.class);
                    LocalDate localDate = rs.getObject("campaign_local_date", LocalDate.class);
                    String matchStatus = rs.getString("match_status");
                    boolean attributed = localDate != null && "MATCHED".equals(matchStatus);
                    return new ConversionFact(
                            bucketDate,
                            attributed,
                            rs.getString("status"),
                            matchStatus,
                            rs.getBigDecimal("commission_amount"),
                            rs.getString("commission_currency"),
                            rs.getObject("campaign_id", UUID.class),
                            rs.getObject("offer_id", UUID.class),
                            rs.getString("external_account_id")
                    );
                },
                workspaceId, Date.valueOf(from), Date.valueOf(to)
        );

        List<MappingFact> mappings = jdbcTemplate.query(
                """
                SELECT external_account_id, external_campaign_id, external_adgroup_id,
                       campaign_id, offer_id
                FROM campaign_ad_mappings
                WHERE workspace_id = ? AND traffic_source = 'GOOGLE_ADS'
                  AND mapping_status = 'ACTIVE'
                  AND external_ad_id = ''
                ORDER BY external_account_id, external_campaign_id, external_adgroup_id, id
                """,
                (rs, rowNum) -> new MappingFact(
                        rs.getString("external_account_id"),
                        rs.getString("external_campaign_id"),
                        rs.getString("external_adgroup_id"),
                        rs.getObject("campaign_id", UUID.class),
                        rs.getObject("offer_id", UUID.class)
                ),
                workspaceId
        );

        List<CampaignFact> campaigns = jdbcTemplate.query(
                """
                SELECT c.id, c.name, c.content_asset_id, ts.code AS channel_code
                FROM campaigns c
                LEFT JOIN traffic_sources ts ON ts.id = c.traffic_source_id
                WHERE c.workspace_id = ?
                """,
                (rs, rowNum) -> new CampaignFact(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getObject("content_asset_id", UUID.class),
                        rs.getString("channel_code")
                ),
                workspaceId
        );

        List<OfferFact> offers = jdbcTemplate.query(
                "SELECT id, name FROM offers WHERE workspace_id = ?",
                (rs, rowNum) -> new OfferFact(
                        rs.getObject("id", UUID.class),
                        rs.getString("name")
                ),
                workspaceId
        );

        List<AccountFact> accounts = jdbcTemplate.query(
                """
                SELECT external_account_id, currency
                FROM traffic_source_accounts
                WHERE workspace_id = ? AND traffic_source = 'GOOGLE_ADS'
                """,
                (rs, rowNum) -> new AccountFact(
                        rs.getString("external_account_id"),
                        rs.getString("currency")
                ),
                workspaceId
        );

        List<FxFact> fxRates = jdbcTemplate.query(
                """
                SELECT base_currency, quote_currency, effective_from, version, rate
                FROM fx_rates
                WHERE fetched_at <= ?
                ORDER BY base_currency, quote_currency, effective_from DESC, version DESC
                """,
                (rs, rowNum) -> new FxFact(
                        rs.getString("base_currency"),
                        rs.getString("quote_currency"),
                        rs.getObject("effective_from", LocalDate.class),
                        rs.getInt("version"),
                        rs.getBigDecimal("rate")
                ),
                Timestamp.from(asOf == null ? Instant.now() : asOf)
        );

        return new TrackingFacts(costs, conversions, mappings, campaigns, offers, accounts, fxRates);
    }

    public record SourceFreshness(Instant lastSuccessAt, LocalDate maxMetricDate) {
    }

    /**
     * Freshness of the 4.6 cost source: last visible write time and max
     * report_date (account-local day) for the workspace.
     */
    public SourceFreshness costFreshness(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                """
                SELECT max(updated_at) AS last_at, max(report_date) AS max_date
                FROM google_ads_daily_metrics
                WHERE workspace_id = ?
                """,
                (rs, rowNum) -> new SourceFreshness(
                        toInstant(rs.getTimestamp("last_at")),
                        rs.getObject("max_date", LocalDate.class)),
                workspaceId
        );
    }

    /**
     * Freshness of the 4.6 conversion source: last visible write time and max
     * campaign_local_date for the workspace.
     */
    public SourceFreshness conversionFreshness(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                """
                SELECT max(received_at) AS last_at, max(campaign_local_date) AS max_date
                FROM conversions
                WHERE workspace_id = ?
                """,
                (rs, rowNum) -> new SourceFreshness(
                        toInstant(rs.getTimestamp("last_at")),
                        rs.getObject("max_date", LocalDate.class)),
                workspaceId
        );
    }

    /**
     * 4.6 metric_day_state coverage per report_date (GOOGLE_ADS) for the
     * window: value = [total cell states, COMPLETE cell states]. Used by the
     * 4.10.4 data-state rule (FINAL needs every data day COMPLETE).
     */
    public Map<LocalDate, int[]> metricDayStates(UUID workspaceId, LocalDate from, LocalDate to) {
        Map<LocalDate, int[]> states = new java.util.HashMap<>();
        jdbcTemplate.query(
                """
                SELECT report_date,
                       COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE state = 'COMPLETE') AS complete
                FROM metric_day_state
                WHERE workspace_id = ? AND traffic_source = 'GOOGLE_ADS'
                  AND report_date BETWEEN ? AND ?
                GROUP BY report_date
                """,
                rs -> {
                    states.put(
                            rs.getObject("report_date", LocalDate.class),
                            new int[]{rs.getInt("total"), rs.getInt("complete")});
                },
                workspaceId, Date.valueOf(from), Date.valueOf(to)
        );
        return states;
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
