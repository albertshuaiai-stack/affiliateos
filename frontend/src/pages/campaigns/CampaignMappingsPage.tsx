import { EmptyState } from '@/components/feedback/EmptyState';
import { useI18n } from '@/i18n/useI18n';
import {
  Table,
  TableBody,
  TableCell,
  TableEmpty,
  TableHead,
  TableHeader,
  TableRow,
  TableWrapper,
} from '@/components/ui/table';
import { CampaignStatusBadge } from '@/features/campaigns/StatusBadge';
import { formatDateTime, textOrDash } from '@/lib/format';
import { useCampaignLayout } from './CampaignLayout';

/** Campaign → Mappings Tab（4.4）：只读；外部映射由投放执行服务回执后自动写入。 */
export function CampaignMappingsPage() {
  const { t } = useI18n();
  const { mappings } = useCampaignLayout();

  return (
    <div className="space-y-3">
      <p className="text-xs text-muted-foreground">{t('campaign.mappings.desc')}</p>
      <TableWrapper>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Traffic Source</TableHead>
              <TableHead>{t('campaign.mappings.col.account')}</TableHead>
              <TableHead>{t('campaign.mappings.col.external')}</TableHead>
              <TableHead>{t('campaign.mappings.col.internal')}</TableHead>
              <TableHead>Offer / Country</TableHead>
              <TableHead>mappingStatus</TableHead>
              <TableHead>externalStatus</TableHead>
              <TableHead>lastSyncedAt</TableHead>
              <TableHead>{t('campaign.common.updatedAt')}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {mappings.length > 0 ? (
              mappings.map((mapping) => (
                <TableRow key={mapping.id}>
                  <TableCell>{mapping.trafficSource}</TableCell>
                  <TableCell className="font-mono text-xs">{mapping.externalAccountId}</TableCell>
                  <TableCell className="font-mono text-xs">
                    <div>{textOrDash(mapping.externalCampaignId)}</div>
                    <div>{textOrDash(mapping.externalAdgroupId)}</div>
                    <div>{textOrDash(mapping.externalAdId)}</div>
                  </TableCell>
                  <TableCell className="font-mono text-xs">
                    <div title={mapping.campaignId}>{mapping.campaignId}</div>
                    <div title={mapping.adgroupId ?? ''}>{textOrDash(mapping.adgroupId)}</div>
                    <div title={mapping.adId ?? ''}>{textOrDash(mapping.adId)}</div>
                  </TableCell>
                  <TableCell className="text-xs">
                    <div className="font-mono">{textOrDash(mapping.offerId)}</div>
                    <div>{textOrDash(mapping.country)}</div>
                  </TableCell>
                  <TableCell>
                    <CampaignStatusBadge status={mapping.mappingStatus} />
                  </TableCell>
                  <TableCell>
                    <div>{textOrDash(mapping.externalStatus)}</div>
                    <div className="text-xs text-muted-foreground">
                      {formatDateTime(mapping.externalStatusAt)}
                    </div>
                  </TableCell>
                  <TableCell className="whitespace-nowrap">
                    {formatDateTime(mapping.lastSyncedAt)}
                  </TableCell>
                  <TableCell className="whitespace-nowrap">
                    {formatDateTime(mapping.updatedAt)}
                  </TableCell>
                </TableRow>
              ))
            ) : (
              <TableEmpty colSpan={9}>
                <EmptyState
                  title={t('campaign.mappings.emptyTitle')}
                  description={t('campaign.mappings.emptyDesc')}
                />
              </TableEmpty>
            )}
          </TableBody>
        </Table>
      </TableWrapper>
    </div>
  );
}
