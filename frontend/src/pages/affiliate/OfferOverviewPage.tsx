import { useState } from 'react';
import { useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getOffer, updateOffer, type Offer } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { OFFER_STATUS_TRANSITIONS, statusOptions } from '@/features/affiliate/options';
import {
  offerUpdateSchema,
  parseCountryTokens,
  type OfferUpdateValues,
} from '@/features/affiliate/schemas';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';

function offerToFormValues(offer: Offer): OfferUpdateValues {
  return {
    name: offer.name,
    externalOfferId: offer.externalOfferId ?? '',
    description: offer.description ?? '',
    landingUrl: offer.landingUrl,
    trackingUrl: offer.trackingUrl,
    termsUrl: offer.termsUrl ?? '',
    countries: offer.countries.join(', '),
    category: offer.category ?? '',
    currency: offer.currency ?? '',
    status: offer.status as OfferUpdateValues['status'],
  };
}

function OfferEditCard({ workspaceId, offer }: { workspaceId: string; offer: Offer }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<OfferUpdateValues>({
    resolver: zodResolver(offerUpdateSchema),
    defaultValues: offerToFormValues(offer),
  });
  const options = statusOptions(OFFER_STATUS_TRANSITIONS, offer.status);
  const archived = offer.status === 'ARCHIVED';

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      const saved = await updateOffer(workspaceId, offer.id, {
        name: values.name,
        externalOfferId: values.externalOfferId.trim(),
        description: values.description.trim(),
        landingUrl: values.landingUrl,
        trackingUrl: values.trackingUrl,
        termsUrl: values.termsUrl.trim(),
        countries: parseCountryTokens(values.countries),
        category: values.category.trim(),
        currency: values.currency.trim().toUpperCase(),
        status: values.status,
      });
      reset(offerToFormValues(saved));
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      toast.success('已保存。');
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : '保存失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  async function handleArchive(): Promise<void> {
    setArchiving(true);
    setArchiveError(null);
    try {
      const saved = await updateOffer(workspaceId, offer.id, { status: 'ARCHIVED' });
      reset(offerToFormValues(saved));
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      setConfirmOpen(false);
      toast.success('已归档。');
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
    } finally {
      setArchiving(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">编辑 Offer</h2>
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-3">
        <form
          onSubmit={(event) => {
            void onSubmit(event);
          }}
          className="grid gap-4 sm:grid-cols-2"
          noValidate
        >
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-name">Offer 名称</Label>
            <Input
              id="offer-edit-name"
              maxLength={200}
              aria-invalid={errors.name ? true : undefined}
              aria-describedby={errors.name ? 'offer-edit-name-error' : undefined}
              {...register('name')}
            />
            {errors.name ? (
              <p id="offer-edit-name-error" role="alert" className="text-xs text-destructive">
                {errors.name.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-status">状态</Label>
            <Select id="offer-edit-status" {...register('status')}>
              {options.map((option) => (
                <option key={option} value={option}>
                  {statusLabel(option)}
                </option>
              ))}
            </Select>
            <p className="text-xs text-muted-foreground">
              状态说明：启用中的 Offer 可更新为暂停 / 已过期 / 已归档；已归档为最终状态，不能回退。
            </p>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-external">外部 Offer ID</Label>
            <Input id="offer-edit-external" maxLength={255} {...register('externalOfferId')} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-currency">币种</Label>
            <Input
              id="offer-edit-currency"
              aria-describedby={errors.currency ? 'offer-edit-currency-error' : undefined}
              maxLength={3}
              placeholder="USD"
              {...register('currency')}
            />
            {errors.currency ? (
              <p id="offer-edit-currency-error" role="alert" className="text-xs text-destructive">
                {errors.currency.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-landing">Landing URL</Label>
            <Input
              id="offer-edit-landing"
              maxLength={2048}
              aria-invalid={errors.landingUrl ? true : undefined}
              aria-describedby={errors.landingUrl ? 'offer-edit-landing-error' : undefined}
              {...register('landingUrl')}
            />
            {errors.landingUrl ? (
              <p id="offer-edit-landing-error" role="alert" className="text-xs text-destructive">
                {errors.landingUrl.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-tracking">Tracking URL</Label>
            <Input
              id="offer-edit-tracking"
              maxLength={2048}
              aria-invalid={errors.trackingUrl ? true : undefined}
              aria-describedby={errors.trackingUrl ? 'offer-edit-tracking-error' : undefined}
              {...register('trackingUrl')}
            />
            {errors.trackingUrl ? (
              <p id="offer-edit-tracking-error" role="alert" className="text-xs text-destructive">
                {errors.trackingUrl.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-terms">Terms URL</Label>
            <Input
              id="offer-edit-terms"
              maxLength={2048}
              aria-invalid={errors.termsUrl ? true : undefined}
              aria-describedby={errors.termsUrl ? 'offer-edit-terms-error' : undefined}
              {...register('termsUrl')}
            />
            {errors.termsUrl ? (
              <p id="offer-edit-terms-error" role="alert" className="text-xs text-destructive">
                {errors.termsUrl.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-countries">适用国家（ISO-2，逗号分隔）</Label>
            <Input
              id="offer-edit-countries"
              maxLength={200}
              aria-invalid={errors.countries ? true : undefined}
              aria-describedby={errors.countries ? 'offer-edit-countries-error' : undefined}
              {...register('countries')}
            />
            {errors.countries ? (
              <p id="offer-edit-countries-error" role="alert" className="text-xs text-destructive">
                {errors.countries.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="offer-edit-category">分类</Label>
            <Input id="offer-edit-category" maxLength={80} {...register('category')} />
          </div>
          <div className="space-y-1.5 sm:col-span-2">
            <Label htmlFor="offer-edit-description">描述</Label>
            <Textarea
              id="offer-edit-description"
              maxLength={4000}
              rows={3}
              {...register('description')}
            />
          </div>
          {submitError ? (
            <p
              role="alert"
              className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive sm:col-span-2"
            >
              {submitError}
            </p>
          ) : null}
          <div className="flex flex-wrap items-center gap-2 sm:col-span-2">
            <Button type="submit" loading={submitting}>
              保存
            </Button>
            {!archived ? (
              <Button
                type="button"
                variant="destructive"
                onClick={() => {
                  setArchiveError(null);
                  setConfirmOpen(true);
                }}
              >
                归档 Offer
              </Button>
            ) : (
              <span className="text-xs text-muted-foreground">
                已归档（不可恢复；不能用于新建 Campaign）。
              </span>
            )}
          </div>
        </form>
      </CardContent>
      <ConfirmDialog
        open={confirmOpen}
        title="归档 Offer？"
        description="归档后 Offer 不可恢复；已归档的 Offer 不能用于新建 Campaign，既有 Campaign/Mapping 的归因数据仍保留。"
        confirmLabel="归档"
        pending={archiving}
        error={archiveError}
        onConfirm={() => {
          void handleArchive();
        }}
        onCancel={() => {
          if (!archiving) {
            setConfirmOpen(false);
            setArchiveError(null);
          }
        }}
      />
    </Card>
  );
}

/** Offer 概览 Tab（4.3）：只读基本信息 + 编辑/归档（affiliate:manage）。 */
export function OfferOverviewPage() {
  const { ws = '', offerId = '' } = useParams<{ ws: string; offerId: string }>();
  const canManage = useCan('affiliate:manage');
  const query = useQuery({
    queryKey: queryKeys.affiliate.offer(ws, offerId),
    queryFn: () => getOffer(ws, offerId),
  });

  if (query.isPending) return <PageSkeleton label="正在加载 Offer…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="Offer 不存在或已无权访问"
          description="该 Offer 可能不存在，或你没有访问权限。"
          backTo={`/w/${ws}/affiliate/offers`}
          backLabel="返回 Offers"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载 Offer 失败'}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const offer = query.data;

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">基本信息</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">外部 Offer ID</dt>
              <dd className="font-mono text-xs">{textOrDash(offer.externalOfferId)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Program ID</dt>
              <dd className="font-mono text-xs">{offer.programId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">平台账号 ID</dt>
              <dd className="font-mono text-xs">{offer.networkAccountId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">币种</dt>
              <dd>{textOrDash(offer.currency)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">国家</dt>
              <dd>{offer.countries.join(' ') || '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">分类</dt>
              <dd>{textOrDash(offer.category)}</dd>
            </div>
            <div className="sm:col-span-2 lg:col-span-3">
              <dt className="text-xs text-muted-foreground">Landing URL</dt>
              <dd className="break-all font-mono text-xs">{offer.landingUrl}</dd>
            </div>
            <div className="sm:col-span-2 lg:col-span-3">
              <dt className="text-xs text-muted-foreground">Tracking URL</dt>
              <dd className="break-all font-mono text-xs">{offer.trackingUrl}</dd>
            </div>
            <div className="sm:col-span-2 lg:col-span-3">
              <dt className="text-xs text-muted-foreground">Terms URL</dt>
              <dd className="break-all font-mono text-xs">{textOrDash(offer.termsUrl)}</dd>
            </div>
            <div className="sm:col-span-2 lg:col-span-3">
              <dt className="text-xs text-muted-foreground">描述</dt>
              <dd className="whitespace-pre-line">{textOrDash(offer.description)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">来源</dt>
              <dd>{textOrDash(offer.source)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">创建时间</dt>
              <dd className="text-xs">{formatDateTime(offer.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">更新时间</dt>
              <dd className="text-xs">{formatDateTime(offer.updatedAt)}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage ? (
        <OfferEditCard workspaceId={ws} offer={offer} />
      ) : (
        <p className="text-sm text-muted-foreground">只读：你没有修改权限，不能编辑该 Offer。</p>
      )}
    </div>
  );
}
