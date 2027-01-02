import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useQueryClient } from '@tanstack/react-query';
import { updateCampaign } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { useToast } from '@/components/feedback/Toast';
import { FieldError } from '@/features/campaigns/FieldError';
import {
  buildUpdateCampaignBody,
  campaignTagsText,
  campaignUpdateDefaults,
  campaignUpdateSchema,
  type CampaignUpdateValues,
} from '@/features/campaigns/schemas';
import {
  TARGET_TYPES,
  TARGET_TYPE_LABELS,
  campaignEditable,
  formatBudget,
  formatTarget,
} from '@/features/campaigns/options';
import { UnsavedChangesGuard } from '@/features/campaigns/UnsavedChangesGuard';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useCampaignLayout } from './CampaignLayout';

/** Campaign 概览 Tab（4.4；设计 §5.1 G）：基本信息 + Offer 摘要 + 编辑（PUT 部分更新 + tags 整包替换）。 */
export function CampaignOverviewPage() {
  const { t, locale } = useI18n();
  const { ws, campaign, offer } = useCampaignLayout();
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const editable = campaignEditable(campaign.status);
  const [saving, setSaving] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    reset,
    setValue,
    watch,
    formState: { errors, isDirty },
  } = useForm<CampaignUpdateValues>({
    resolver: localizedZodResolver(campaignUpdateSchema),
    defaultValues: campaignUpdateDefaults(campaign),
  });
  const targetType = watch('targetType');

  const onSubmit = handleSubmit(async (values) => {
    setSaving(true);
    setSubmitError(null);
    try {
      const updated = await updateCampaign(ws, campaign.id, buildUpdateCampaignBody(values));
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      reset(campaignUpdateDefaults(updated));
      toast.success(t('affiliate.offer.saved'));
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
        setSubmitError(t('campaign.common.refreshedStateError', { message: error.message }));
      } else {
        setSubmitError(isApiError(error) ? error.message : t('affiliate.common.saveFailed'));
      }
    } finally {
      setSaving(false);
    }
  });

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('affiliate.offer.basic.title')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">Offer</dt>
              <dd>
                <Link
                  to={`/w/${ws}/affiliate/offers/${campaign.offerId}`}
                  className="text-primary underline-offset-4 hover:underline"
                >
                  {campaign.offerName || campaign.offerId}
                </Link>
                {offer ? (
                  <span className="ml-2 text-xs text-muted-foreground">
                    {textOrDash(offer.externalOfferId)} · {offer.status}
                  </span>
                ) : null}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('campaign.overview.field.offerCountries')}
              </dt>
              <dd>
                {offer ? (
                  <>
                    <span>
                      {offer.countries.length > 0
                        ? offer.countries.join(', ')
                        : t('campaign.overview.unlimited')}
                    </span>
                    <div className="font-mono text-xs break-all text-muted-foreground">
                      {offer.landingUrl}
                    </div>
                  </>
                ) : (
                  '—'
                )}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('campaign.common.trafficSource')}
              </dt>
              <dd>{campaign.trafficSourceCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Country</dt>
              <dd>{campaign.country}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('campaign.overview.field.language')}
              </dt>
              <dd>{textOrDash(campaign.language)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Daily Budget</dt>
              <dd>{formatBudget(campaign.dailyBudget, campaign.budgetCurrency)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('campaign.overview.field.target')}
              </dt>
              <dd>{formatTarget(campaign.targetType, campaign.targetValue)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('analytics.common.dateFrom')}</dt>
              <dd>{textOrDash(campaign.startDate)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('analytics.common.dateTo')}</dt>
              <dd>{textOrDash(campaign.endDate)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">autoTagging</dt>
              <dd>{campaign.autoTagging ? 'true' : 'false'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('campaign.overview.field.tags')}</dt>
              <dd>{campaign.tags.length > 0 ? campaignTagsText(campaign.tags) : '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('campaign.overview.field.createdUpdated')}
              </dt>
              <dd>
                {formatDateTime(campaign.createdAt)} / {formatDateTime(campaign.updatedAt)}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.offer.field.description')}
              </dt>
              <dd className="whitespace-pre-line">{textOrDash(campaign.description)}</dd>
            </div>
          </CardGrid>
          <p className="mt-4 text-xs text-muted-foreground">
            {t('campaign.overview.statusHistoryNote')}
          </p>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('campaign.overview.editTitle')}</h2>
          </CardTitle>
          <p className="text-sm text-muted-foreground">{t('campaign.overview.editDesc')}</p>
        </CardHeader>
        <CardContent>
          {canManage && editable ? (
            <form
              onSubmit={(event) => {
                void onSubmit(event);
              }}
              className="grid gap-4 sm:grid-cols-2"
              noValidate
            >
              <div className="space-y-1.5">
                <Label htmlFor="ce-name">{t('campaign.create.name')}</Label>
                <Input
                  id="ce-name"
                  maxLength={160}
                  aria-invalid={errors.name ? true : undefined}
                  aria-describedby={errors.name ? 'ce-name-error' : undefined}
                  {...register('name')}
                />
                <FieldError id="ce-name-error" message={errors.name?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-language-readonly">
                  {t('campaign.overview.languageReadonly')}
                </Label>
                <Input
                  id="ce-language-readonly"
                  disabled
                  value={campaign.language ?? ''}
                  readOnly
                />
              </div>
              <div className="space-y-1.5 sm:col-span-2">
                <Label htmlFor="ce-description">{t('affiliate.offer.field.description')}</Label>
                <Textarea
                  id="ce-description"
                  maxLength={2000}
                  aria-invalid={errors.description ? true : undefined}
                  aria-describedby={errors.description ? 'ce-description-error' : undefined}
                  {...register('description')}
                />
                <FieldError id="ce-description-error" message={errors.description?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-budget">Daily Budget</Label>
                <Input
                  id="ce-budget"
                  inputMode="decimal"
                  aria-invalid={errors.dailyBudget ? true : undefined}
                  aria-describedby={errors.dailyBudget ? 'ce-budget-error' : undefined}
                  {...register('dailyBudget')}
                />
                <FieldError id="ce-budget-error" message={errors.dailyBudget?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-currency">{t('campaign.overview.field.currency')}</Label>
                <Input
                  id="ce-currency"
                  maxLength={3}
                  aria-invalid={errors.budgetCurrency ? true : undefined}
                  aria-describedby={errors.budgetCurrency ? 'ce-currency-error' : undefined}
                  {...register('budgetCurrency')}
                />
                <FieldError id="ce-currency-error" message={errors.budgetCurrency?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-target-type">Target Type</Label>
                <Select
                  id="ce-target-type"
                  {...register('targetType', {
                    onChange: (event) => {
                      if ((event.target as HTMLSelectElement).value === 'NONE') {
                        setValue('targetValue', '');
                      }
                    },
                  })}
                >
                  {TARGET_TYPES.map((type) => (
                    <option key={type} value={type}>
                      {TARGET_TYPE_LABELS[type]}
                    </option>
                  ))}
                </Select>
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-target-value">Target Value</Label>
                <Input
                  id="ce-target-value"
                  inputMode="decimal"
                  readOnly={targetType === 'NONE'}
                  className={targetType === 'NONE' ? 'bg-muted/50' : undefined}
                  aria-invalid={errors.targetValue ? true : undefined}
                  aria-describedby={errors.targetValue ? 'ce-target-value-error' : undefined}
                  {...register('targetValue')}
                />
                <FieldError id="ce-target-value-error" message={errors.targetValue?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-start-date">{t('analytics.common.dateFrom')}</Label>
                <Input
                  id="ce-start-date"
                  type="date"
                  aria-invalid={errors.startDate ? true : undefined}
                  aria-describedby={errors.startDate ? 'ce-start-date-error' : undefined}
                  {...register('startDate')}
                />
                <FieldError id="ce-start-date-error" message={errors.startDate?.message} />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="ce-end-date">{t('analytics.common.dateTo')}</Label>
                <Input
                  id="ce-end-date"
                  type="date"
                  aria-invalid={errors.endDate ? true : undefined}
                  aria-describedby={errors.endDate ? 'ce-end-date-error' : undefined}
                  {...register('endDate')}
                />
                <FieldError id="ce-end-date-error" message={errors.endDate?.message} />
              </div>
              <div className="space-y-1.5 sm:col-span-2">
                <Label htmlFor="ce-tags">{t('campaign.overview.tagsLabel')}</Label>
                <Input
                  id="ce-tags"
                  aria-invalid={errors.tags ? true : undefined}
                  aria-describedby={errors.tags ? 'ce-tags-error' : undefined}
                  {...register('tags')}
                />
                <FieldError id="ce-tags-error" message={errors.tags?.message} />
              </div>
              {submitError ? (
                <p role="alert" className="text-sm text-destructive sm:col-span-2">
                  {submitError}
                </p>
              ) : null}
              <div className="flex items-center gap-2 sm:col-span-2">
                <Button type="submit" loading={saving} disabled={!isDirty}>
                  {t('affiliate.common.save')}
                </Button>
                {!isDirty ? (
                  <span className="text-xs text-muted-foreground">
                    {t('campaign.overview.noChanges')}
                  </span>
                ) : null}
              </div>
            </form>
          ) : (
            <p className="text-sm text-muted-foreground">
              {canManage
                ? t('campaign.overview.notEditable', {
                    status: statusLabel(campaign.status, locale),
                  })
                : t('campaign.overview.readOnly')}
            </p>
          )}
        </CardContent>
      </Card>
      <UnsavedChangesGuard when={isDirty} />
    </div>
  );
}
