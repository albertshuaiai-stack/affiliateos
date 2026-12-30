package com.affiliateos.backend.analytics.application;

import java.time.LocalDate;
import java.util.Collection;

/**
 * Fixed R3-05 disclosure text (指标词典 v1 §4.1), shared by the 4.10.4 report
 * meta and the 4.10.6 CSV export header so the wording cannot drift. It is the
 * only place where the phrase "不是净利润" appears; the names Realized Profit /
 * Net profit never appear (contribution margin estimate only).
 */
public final class AnalyticsDisclosure {

    private AnalyticsDisclosure() {
    }

    public static String build(
            LocalDate dateFrom,
            LocalDate dateTo,
            String currency,
            String dataState,
            Collection<String> flags
    ) {
        String scope = currency == null ? "按币种分列" : currency;
        String flagText = flags == null || flags.isEmpty() ? "无" : String.join(",", flags);
        String fx = flags != null && (flags.contains("FX_MISSING") || flags.contains("MULTI_CURRENCY"))
                ? "未含 FX" : "见行内 fx_rate_avg";
        return "本报表为可归因贡献毛利（估算）/贡献利润，不是净利润；未含其他成本（内容、工具/软件、人工、退款/税、其他渠道投放等）。"
                + "时间窗 " + dateFrom + "–" + dateTo + "（源账户本地日）｜币种 " + scope
                + "｜数据状态：" + dataState + " " + flagText
                + "｜公式 v2｜佣金折算：" + fx + "。";
    }
}
