import { useQuery } from '@tanstack/react-query';
import { useParams } from 'react-router';
import { getReportingSettings } from '@/api/analytics';
import { useI18n } from '@/i18n/useI18n';
import { queryKeys } from '@/lib/queryKeys';

/**
 * 分析页显示时区（小架口径；仅分析页，不驱动全站 UI）：
 * 手动覆盖 ao.tz > 报表显示设置 displayTimezone（非 AUTO/空 → 按其值）> 浏览器时区。
 * 设置里的「自动（浏览器时区）」提交浏览器 IANA（后端 ZoneId.of 不接受 AUTO）。
 */
export function useAnalyticsTimeZone(): string {
  const { timeZoneOverride, browserTz } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const settingsQuery = useQuery({
    queryKey: queryKeys.analytics.settings(ws),
    queryFn: () => getReportingSettings(ws),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const settingsTz = settingsQuery.data?.displayTimezone?.trim();
  if (timeZoneOverride) return timeZoneOverride;
  if (settingsTz && settingsTz !== 'AUTO') return settingsTz;
  return browserTz;
}
