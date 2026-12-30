import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getConversion, rematchConversions } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { StatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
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
import { attributionLevelLabel, formatInstant, moneyText } from '@/features/tracking/options';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

/** 转化详情（4.6，`/tracking/conversions/:id`）：基本信息 + 当前归因 + 状态历史 + 重新归因（tracking:manage）。 */
export function ConversionDetailPage() {
  const { ws = '', conversionId = '' } = useParams<{ ws: string; conversionId: string }>();
  const canManage = useCan('tracking:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [rematching, setRematching] = useState(false);
  const [rematchError, setRematchError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: queryKeys.tracking.conversion(ws, conversionId),
    queryFn: () => getConversion(ws, conversionId),
    enabled: ws.length > 0 && conversionId.length > 0,
  });

  if (query.isPending) return <PageSkeleton label="正在加载转化…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="转化不存在或已无权访问"
          description="该转化可能不存在，或你没有访问权限。"
          backTo={`/w/${ws}/tracking/conversions`}
          backLabel="返回转化列表"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载转化失败'}
        code={isApiError(error) ? error.code : undefined}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const { conversion, currentAttribution, statusHistory } = query.data;

  const doRematch = async () => {
    setRematching(true);
    setRematchError(null);
    try {
      const result = await rematchConversions(ws, { conversionIds: [conversion.id] });
      await queryClient.invalidateQueries({ queryKey: queryKeys.tracking.all(ws) });
      toast.success(
        `重新归因完成：尝试 ${result.tried}，匹配 ${result.matched}，未匹配 ${result.unmatched}。`,
      );
      setConfirmOpen(false);
    } catch (error) {
      setRematchError(isApiError(error) ? error.message : '重新归因失败，请稍后重试');
    } finally {
      setRematching(false);
    }
  };

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/tracking/conversions`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        ← 返回转化列表
      </Link>

      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-lg font-semibold">转化 {conversion.externalConversionId}</h2>
            <StatusBadge status={conversion.status} />
            {conversion.isTest ? (
              <span className="rounded bg-warning-soft px-1.5 py-0.5 text-xs text-warning-foreground">
                测试数据
              </span>
            ) : null}
          </div>
          <p className="text-xs text-muted-foreground">
            最后更新：{formatDateTime(conversion.updatedAt)}；归因版本 v
            {conversion.attributionVersion}
          </p>
        </div>
        {canManage ? (
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              setRematchError(null);
              setConfirmOpen(true);
            }}
          >
            重新归因
          </Button>
        ) : null}
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">基本信息</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <div className="text-muted-foreground">外部订单 ID</div>
              <div>{textOrDash(conversion.externalOrderId)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">平台 / 外部账号</div>
              <div>
                {textOrDash(conversion.trafficSource)} / {textOrDash(conversion.externalAccountId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">外部活动 / 广告组</div>
              <div>
                {textOrDash(conversion.externalCampaignId)} /{' '}
                {textOrDash(conversion.externalAdgroupId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">外部广告 / 点击 ID</div>
              <div>
                {textOrDash(conversion.externalAdId)} / {textOrDash(conversion.externalClickId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">Campaign</div>
              <div>
                {conversion.campaignId ? (
                  <Link
                    to={`/w/${ws}/campaigns/${conversion.campaignId}`}
                    className="text-primary underline-offset-4 hover:underline"
                  >
                    {conversion.campaignId}
                  </Link>
                ) : (
                  '—'
                )}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">Offer</div>
              <div>
                {conversion.offerId ? (
                  <Link
                    to={`/w/${ws}/affiliate/offers/${conversion.offerId}`}
                    className="text-primary underline-offset-4 hover:underline"
                  >
                    {conversion.offerId}
                  </Link>
                ) : (
                  '—'
                )}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">归因日（账户时区）</div>
              <div>{conversion.campaignLocalDate ?? '—'}</div>
            </div>
            <div>
              <div className="text-muted-foreground">转化时间</div>
              <div>{formatInstant(conversion.conversionTime)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">接收时间</div>
              <div>{formatInstant(conversion.receivedAt)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">最后事件时间</div>
              <div>{formatInstant(conversion.lastEventAt)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">金额</div>
              <div>{moneyText(conversion.amount, conversion.amountCurrency)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">佣金</div>
              <div>{moneyText(conversion.commissionAmount, conversion.commissionCurrency)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">匹配状态</div>
              <StatusBadge status={conversion.matchStatus} />
            </div>
            <div>
              <div className="text-muted-foreground">归因级别</div>
              <div>{attributionLevelLabel(conversion.attributionLevel)}</div>
            </div>
          </CardGrid>
          <details className="mt-4 rounded border bg-muted/30 p-2">
            <summary className="cursor-pointer text-xs text-muted-foreground">
              技术信息（内部 ID / 事件 ID / 归因方式）
            </summary>
            <div className="mt-2 grid gap-2 text-xs sm:grid-cols-2">
              <div>
                <div className="text-muted-foreground">转化 ID / 账号 ID</div>
                <div className="font-mono break-all">
                  {conversion.id} / {conversion.networkAccountId}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">广告组 ID</div>
                <div className="font-mono break-all">{textOrDash(conversion.adgroupId)}</div>
              </div>
              <div>
                <div className="text-muted-foreground">归因方式 / 窗口</div>
                <div>
                  {textOrDash(conversion.attributionMethod)} /{' '}
                  {textOrDash(conversion.attributionWindow)}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">归因模型版本</div>
                <div>{textOrDash(conversion.attributionModelVersion)}</div>
              </div>
              <div>
                <div className="text-muted-foreground">首次 / 最后事件 ID</div>
                <div className="font-mono break-all">
                  {textOrDash(conversion.firstWebhookEventId)} /{' '}
                  {textOrDash(conversion.lastWebhookEventId)}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">创建时间</div>
                <div>{formatDateTime(conversion.createdAt)}</div>
              </div>
            </div>
          </details>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">当前归因</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          {currentAttribution ? (
            <>
              <CardGrid>
                <div>
                  <div className="text-muted-foreground">归因版本</div>
                  <div>
                    v{currentAttribution.attributionVersion}
                    {currentAttribution.isCurrent ? '（当前）' : ''}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">归因级别</div>
                  <div>{attributionLevelLabel(currentAttribution.attributionLevel)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">归因状态</div>
                  <StatusBadge status={currentAttribution.attributionStatus} />
                </div>
                <div>
                  <div className="text-muted-foreground">归因方式 / 窗口</div>
                  <div>
                    {textOrDash(currentAttribution.attributionMethod)} /{' '}
                    {textOrDash(currentAttribution.attributionWindow)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">模型版本 / 规则版本</div>
                  <div>
                    {textOrDash(currentAttribution.attributionModelVersion)} /{' '}
                    {textOrDash(currentAttribution.ruleVersion)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">匹配时间</div>
                  <div>{formatInstant(currentAttribution.matchedAt)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">Campaign</div>
                  <div>
                    {currentAttribution.campaignId ? (
                      <Link
                        to={`/w/${ws}/campaigns/${currentAttribution.campaignId}`}
                        className="text-primary underline-offset-4 hover:underline"
                      >
                        {currentAttribution.campaignId}
                      </Link>
                    ) : (
                      '—'
                    )}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">Offer</div>
                  <div>
                    {currentAttribution.offerId ? (
                      <Link
                        to={`/w/${ws}/affiliate/offers/${currentAttribution.offerId}`}
                        className="text-primary underline-offset-4 hover:underline"
                      >
                        {currentAttribution.offerId}
                      </Link>
                    ) : (
                      '—'
                    )}
                  </div>
                </div>
              </CardGrid>
              <details className="mt-4 rounded border bg-muted/30 p-2">
                <summary className="cursor-pointer text-xs text-muted-foreground">
                  技术信息（归因记录 / 原始 subid / 外部标识）
                </summary>
                <div className="mt-2 grid gap-2 text-xs sm:grid-cols-2">
                  <div>
                    <div className="text-muted-foreground">归因记录 ID / 广告组 ID</div>
                    <div className="font-mono break-all">
                      {currentAttribution.id} / {textOrDash(currentAttribution.adgroupId)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">内部广告 ID</div>
                    <div className="font-mono break-all">
                      {textOrDash(currentAttribution.internalAdId)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">原始 subid / subid2</div>
                    <div className="font-mono break-all">
                      {textOrDash(currentAttribution.rawSubid)} /{' '}
                      {textOrDash(currentAttribution.rawSubid2)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">外部活动 / 广告组 / 广告 / 点击</div>
                    <div className="font-mono break-all">
                      {[
                        currentAttribution.externalCampaignId,
                        currentAttribution.externalAdgroupId,
                        currentAttribution.externalAdId,
                        currentAttribution.externalClickId,
                      ]
                        .filter(Boolean)
                        .join(' / ') || '—'}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">创建时间</div>
                    <div>{formatDateTime(currentAttribution.createdAt)}</div>
                  </div>
                </div>
              </details>
            </>
          ) : (
            <p className="text-sm text-muted-foreground">
              暂无归因记录：该转化尚未匹配到投放数据（未匹配或待确认）。可稍后重新归因或等待新的回传。
            </p>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">状态历史</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>原状态</TableHead>
                  <TableHead>新状态</TableHead>
                  <TableHead>原因</TableHead>
                  <TableHead>来源事件</TableHead>
                  <TableHead>发生时间</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {statusHistory.length > 0 ? (
                  statusHistory.map((item) => (
                    <TableRow key={item.id}>
                      <TableCell>
                        {item.fromStatus ? <StatusBadge status={item.fromStatus} /> : '—'}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={item.toStatus} />
                      </TableCell>
                      <TableCell>{textOrDash(item.reason)}</TableCell>
                      <TableCell className="font-mono text-xs break-all">
                        {textOrDash(item.sourceWebhookEventId)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatInstant(item.occurredAt)}
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={5}>暂无状态历史</TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
        </CardContent>
      </Card>

      <ConfirmDialog
        open={confirmOpen}
        title="重新归因？"
        description="将按当前规则重新匹配该转化的归因；不会修改回传数据本身。"
        confirmLabel="重新归因"
        danger={false}
        acknowledge={false}
        pending={rematching}
        error={rematchError}
        onCancel={() => {
          if (rematching) return;
          setConfirmOpen(false);
          setRematchError(null);
        }}
        onConfirm={() => {
          void doRematch();
        }}
      />
    </div>
  );
}
