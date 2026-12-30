package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.CampaignMetric;
import com.affiliateos.backend.analytics.domain.DailyMetric;
import com.affiliateos.backend.analytics.domain.ExportReportType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Phase A CSV export writer (4.10.6, R3-05 方案 A):
 * <ul>
 *   <li>UTF-8 with BOM (Excel friendly);</li>
 *   <li>file header {@code #} comment lines carrying the full R3-05 disclosure
 *       (same text as the report meta - the file is self-describing on its
 *       own; a side-car .meta would be optional only);</li>
 *   <li>every data row has {@code formula_version}, {@code data_state} and
 *       {@code flags} columns;</li>
 *   <li>CSV cells are quoted/escaped (comma, quote, CR/LF) and formula
 *       injection is neutralised: a value starting with = + - @ (or a tab/CR)
 *       is prefixed with a single quote;</li>
 *   <li>money/ratio values are 6-digit HALF_UP strings; NULL is an empty cell.</li>
 * </ul>
 * Realized Profit / net profit never appear except in the disclosure negation.
 */
public final class AnalyticsCsvWriter {

    private static final String BOM = "\uFEFF";

    private AnalyticsCsvWriter() {
    }

    public static byte[] build(
            ExportReportType reportType,
            ExportParams params,
            String dataState,
            String disclosure,
            List<DailyMetric> dailyRows,
            List<CampaignMetric> campaignRows
    ) {
        StringBuilder out = new StringBuilder();
        out.append(BOM);
        out.append("# ").append(disclosure.replace('\n', ' ').replace('\r', ' ')).append('\n');
        out.append("# reportType=").append(reportType.name())
                .append("; dateFrom=").append(params.dateFrom())
                .append("; dateTo=").append(params.dateTo())
                .append("; currency=").append(params.currency() == null ? "(per-currency)" : params.currency())
                .append("; formulaVersion=v2\n");
        if (reportType == ExportReportType.OVERVIEW_TREND) {
            out.append("metric_date,currency,impressions,clicks,cost_amount,conversions_pending,"
                    + "conversions_approved,conversions_rejected,conversions_reversed,commission_pending,"
                    + "commission_approved,commission_rejected,commission_reversed,unmatched_conversions,"
                    + "unmatched_commission,fx_rate_avg,formula_version,data_state,flags\n");
            for (DailyMetric row : dailyRows) {
                out.append(cell(row.getMetricDate() == null ? null : row.getMetricDate().toString())).append(',');
                out.append(cell(row.getCurrency())).append(',');
                out.append(row.getImpressions()).append(',');
                out.append(row.getClicks()).append(',');
                out.append(cell(num(row.getCostAmount()))).append(',');
                out.append(row.getConversionsPending()).append(',');
                out.append(row.getConversionsApproved()).append(',');
                out.append(row.getConversionsRejected()).append(',');
                out.append(row.getConversionsReversed()).append(',');
                out.append(cell(num(row.getCommissionPending()))).append(',');
                out.append(cell(num(row.getCommissionApproved()))).append(',');
                out.append(cell(num(row.getCommissionRejected()))).append(',');
                out.append(cell(num(row.getCommissionReversed()))).append(',');
                out.append(row.getUnmatchedConversions()).append(',');
                out.append(cell(num(row.getUnmatchedCommission()))).append(',');
                out.append(cell(row.getFxRateAvg() == null ? null : row.getFxRateAvg().toPlainString())).append(',');
                out.append(cell(row.getFormulaVersion())).append(',');
                out.append(cell(dataState)).append(',');
                out.append(cell(String.join("|", row.getFlags()))).append('\n');
            }
        } else {
            out.append("metric_date,currency,campaign_id,campaign_name,offer_id,offer_name,channel,"
                    + "channel_label,content_asset_id,impressions,clicks,cost_amount,conversions_pending,"
                    + "conversions_approved,conversions_rejected,conversions_reversed,commission_pending,"
                    + "commission_approved,commission_rejected,commission_reversed,fx_rate_avg,"
                    + "formula_version,data_state,flags\n");
            for (CampaignMetric row : campaignRows) {
                out.append(cell(row.getMetricDate() == null ? null : row.getMetricDate().toString())).append(',');
                out.append(cell(row.getCurrency())).append(',');
                out.append(cell(row.getCampaignId() == null ? null : row.getCampaignId().toString())).append(',');
                out.append(cell(row.getCampaignName())).append(',');
                out.append(cell(row.getOfferId() == null ? null : row.getOfferId().toString())).append(',');
                out.append(cell(row.getOfferName())).append(',');
                out.append(cell(row.getChannel())).append(',');
                out.append(cell(row.getChannelLabel())).append(',');
                out.append(cell(row.getContentAssetId() == null ? null : row.getContentAssetId().toString())).append(',');
                out.append(row.getImpressions()).append(',');
                out.append(row.getClicks()).append(',');
                out.append(cell(num(row.getCostAmount()))).append(',');
                out.append(row.getConversionsPending()).append(',');
                out.append(row.getConversionsApproved()).append(',');
                out.append(row.getConversionsRejected()).append(',');
                out.append(row.getConversionsReversed()).append(',');
                out.append(cell(num(row.getCommissionPending()))).append(',');
                out.append(cell(num(row.getCommissionApproved()))).append(',');
                out.append(cell(num(row.getCommissionRejected()))).append(',');
                out.append(cell(num(row.getCommissionReversed()))).append(',');
                out.append(cell(row.getFxRateAvg() == null ? null : row.getFxRateAvg().toPlainString())).append(',');
                out.append(cell(row.getFormulaVersion())).append(',');
                out.append(cell(dataState)).append(',');
                out.append(cell(String.join("|", row.getFlags()))).append('\n');
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    static String cell(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                text = "'" + text;
            }
        }
        boolean quote = text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        if (quote) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static String num(BigDecimal value) {
        return value == null ? "" : value.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
