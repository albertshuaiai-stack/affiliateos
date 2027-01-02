import { useRef, useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { useNavigate } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useQueryClient } from '@tanstack/react-query';
import { type Offer } from '@/api/affiliate';
import { createCampaign, type TrafficSource } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { FieldError } from '@/features/campaigns/FieldError';
import { UnsavedChangesGuard } from '@/features/campaigns/UnsavedChangesGuard';
import {
  buildCreateCampaignBody,
  campaignCreateDefaults,
  campaignCreateSchema,
  type CampaignCreateValues,
} from '@/features/campaigns/schemas';
import { TARGET_TYPES, TARGET_TYPE_LABELS } from '@/features/campaigns/options';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { queryKeys } from '@/lib/queryKeys';

export interface CampaignCreateFormProps {
  workspaceId: string;
  offers: Offer[];
  sources: TrafficSource[];
  onCancel: () => void;
}

/** 新建 Campaign 表单（用于 /w/:ws/campaigns/new 独立页）：创建成功 → 进详情并刷新列表。 */
export function CampaignCreateForm({
  workspaceId,
  offers,
  sources,
  onCancel,
}: CampaignCreateFormProps) {
  const { t } = useI18n();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const allowLeaveRef = useRef(false);
  const {
    register,
    handleSubmit,
    reset,
    setValue,
    watch,
    formState: { errors, isDirty },
  } = useForm<CampaignCreateValues>({
    resolver: localizedZodResolver(campaignCreateSchema),
    defaultValues: campaignCreateDefaults,
  });
  const selectedOfferId = watch('offerId');
  const targetType = watch('targetType');
  const selectedOffer = offers.find((offer) => offer.id === selectedOfferId);
  const activeOffers = offers.filter((offer) => offer.status !== 'ARCHIVED');
  const activeSources = sources.filter((source) => source.status === 'ACTIVE');
  const offerCountries = selectedOffer?.countries ?? [];

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      const created = await createCampaign(workspaceId, buildCreateCampaignBody(values));
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(workspaceId) });
      // 创建成功：允许本次主动跳转（ref 同步生效），并清掉表单脏状态
      allowLeaveRef.current = true;
      reset(campaignCreateDefaults);
      navigate(`/w/${workspaceId}/campaigns/${created.id}`, { state: { created: true } });
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : t('campaign.create.failed'));
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('campaign.create.title')}</h2>
        </CardTitle>
        <p className="text-sm text-muted-foreground">{t('campaign.create.desc')}</p>
      </CardHeader>
      <CardContent>
        {activeOffers.length === 0 ? (
          <p className="text-sm text-muted-foreground">{t('campaign.create.noOffers')}</p>
        ) : (
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="grid gap-4 sm:grid-cols-2"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="cc-offer">Offer</Label>
              <Select
                id="cc-offer"
                aria-invalid={errors.offerId ? true : undefined}
                aria-describedby={errors.offerId ? 'cc-offer-error' : undefined}
                {...register('offerId', {
                  onChange: () => {
                    setValue('country', '');
                  },
                })}
              >
                <option value="">{t('campaign.create.offerPlaceholder')}</option>
                {activeOffers.map((offer) => (
                  <option key={offer.id} value={offer.id}>
                    {offer.name}
                    {offer.externalOfferId ? `（${offer.externalOfferId}）` : ''}
                  </option>
                ))}
              </Select>
              <FieldError id="cc-offer-error" message={errors.offerId?.message} />
              {selectedOffer ? (
                <p className="text-xs text-muted-foreground">
                  {t('campaign.create.offerCountries')}
                  {offerCountries.length > 0
                    ? offerCountries.join(', ')
                    : t('campaign.create.anyCountry')}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-name">{t('campaign.create.name')}</Label>
              <Input
                id="cc-name"
                maxLength={160}
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'cc-name-error' : undefined}
                {...register('name')}
              />
              <FieldError id="cc-name-error" message={errors.name?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-code">{t('campaign.create.code')}</Label>
              <Input
                id="cc-code"
                maxLength={60}
                placeholder={t('campaign.create.codePlaceholder')}
                aria-invalid={errors.code ? true : undefined}
                aria-describedby={errors.code ? 'cc-code-error' : undefined}
                {...register('code')}
              />
              <FieldError id="cc-code-error" message={errors.code?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-country">Country</Label>
              {offerCountries.length > 0 ? (
                <Select
                  id="cc-country"
                  aria-invalid={errors.country ? true : undefined}
                  aria-describedby={errors.country ? 'cc-country-error' : undefined}
                  {...register('country')}
                >
                  <option value="">{t('campaign.create.countryPlaceholder')}</option>
                  {offerCountries.map((code) => (
                    <option key={code} value={code}>
                      {code}
                    </option>
                  ))}
                </Select>
              ) : (
                <Input
                  id="cc-country"
                  maxLength={2}
                  placeholder={t('campaign.create.countryInputPlaceholder')}
                  aria-invalid={errors.country ? true : undefined}
                  aria-describedby={errors.country ? 'cc-country-error' : undefined}
                  {...register('country')}
                />
              )}
              <FieldError id="cc-country-error" message={errors.country?.message} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="cc-description">{t('campaign.create.description')}</Label>
              <Textarea
                id="cc-description"
                maxLength={2000}
                aria-invalid={errors.description ? true : undefined}
                aria-describedby={errors.description ? 'cc-description-error' : undefined}
                {...register('description')}
              />
              <FieldError id="cc-description-error" message={errors.description?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-language">{t('campaign.create.language')}</Label>
              <Input
                id="cc-language"
                maxLength={10}
                placeholder="en / zh-CN"
                aria-invalid={errors.language ? true : undefined}
                aria-describedby={errors.language ? 'cc-language-error' : undefined}
                {...register('language')}
              />
              <FieldError id="cc-language-error" message={errors.language?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-budget">{t('campaign.create.budget')}</Label>
              <Input
                id="cc-budget"
                inputMode="decimal"
                placeholder={t('campaign.create.budgetPlaceholder')}
                aria-invalid={errors.dailyBudget ? true : undefined}
                aria-describedby={errors.dailyBudget ? 'cc-budget-error' : undefined}
                {...register('dailyBudget')}
              />
              <FieldError id="cc-budget-error" message={errors.dailyBudget?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-currency">{t('campaign.create.currency')}</Label>
              <Input
                id="cc-currency"
                maxLength={3}
                placeholder={t('campaign.create.currencyPlaceholder')}
                aria-invalid={errors.budgetCurrency ? true : undefined}
                aria-describedby={errors.budgetCurrency ? 'cc-currency-error' : undefined}
                {...register('budgetCurrency')}
              />
              <FieldError id="cc-currency-error" message={errors.budgetCurrency?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-target-type">Target Type</Label>
              <Select
                id="cc-target-type"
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
              <Label htmlFor="cc-target-value">Target Value</Label>
              <Input
                id="cc-target-value"
                inputMode="decimal"
                readOnly={targetType === 'NONE'}
                className={targetType === 'NONE' ? 'bg-muted/50' : undefined}
                placeholder={
                  targetType === 'NONE'
                    ? t('campaign.create.targetMustBeEmpty')
                    : t('campaign.create.targetPlaceholder')
                }
                aria-invalid={errors.targetValue ? true : undefined}
                aria-describedby={errors.targetValue ? 'cc-target-value-error' : undefined}
                {...register('targetValue')}
              />
              <FieldError id="cc-target-value-error" message={errors.targetValue?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-start-date">{t('campaign.create.startDate')}</Label>
              <Input
                id="cc-start-date"
                type="date"
                aria-invalid={errors.startDate ? true : undefined}
                aria-describedby={errors.startDate ? 'cc-start-date-error' : undefined}
                {...register('startDate')}
              />
              <FieldError id="cc-start-date-error" message={errors.startDate?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-end-date">{t('campaign.create.endDate')}</Label>
              <Input
                id="cc-end-date"
                type="date"
                aria-invalid={errors.endDate ? true : undefined}
                aria-describedby={errors.endDate ? 'cc-end-date-error' : undefined}
                {...register('endDate')}
              />
              <FieldError id="cc-end-date-error" message={errors.endDate?.message} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="cc-tags">{t('campaign.create.tags')}</Label>
              <Input
                id="cc-tags"
                placeholder={t('campaign.create.tagsPlaceholder')}
                aria-invalid={errors.tags ? true : undefined}
                aria-describedby={errors.tags ? 'cc-tags-error' : undefined}
                {...register('tags')}
              />
              <FieldError id="cc-tags-error" message={errors.tags?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-adgroup-name">{t('campaign.create.adGroupName')}</Label>
              <Input
                id="cc-adgroup-name"
                maxLength={160}
                placeholder={t('campaign.create.adGroupPlaceholder')}
                aria-invalid={errors.adGroupName ? true : undefined}
                aria-describedby={errors.adGroupName ? 'cc-adgroup-name-error' : undefined}
                {...register('adGroupName')}
              />
              <FieldError id="cc-adgroup-name-error" message={errors.adGroupName?.message} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="cc-traffic-source">{t('campaign.common.trafficSource')}</Label>
              <Select
                id="cc-traffic-source"
                aria-describedby={errors.trafficSourceCode ? 'cc-traffic-source-error' : undefined}
                {...register('trafficSourceCode')}
              >
                {activeSources.length === 0 ? (
                  <option value="GOOGLE_ADS">GOOGLE_ADS</option>
                ) : (
                  activeSources.map((source) => (
                    <option key={source.code} value={source.code}>
                      {source.code} · {source.name}
                    </option>
                  ))
                )}
              </Select>
              <FieldError
                id="cc-traffic-source-error"
                message={errors.trafficSourceCode?.message}
              />
            </div>
            {submitError ? (
              <p role="alert" className="text-sm text-destructive sm:col-span-2">
                {submitError}
              </p>
            ) : null}
            <div className="flex gap-2 sm:col-span-2">
              <Button type="submit" loading={submitting}>
                {t('campaign.create.submit')}
              </Button>
              <Button type="button" variant="outline" onClick={onCancel}>
                {t('campaign.create.cancel')}
              </Button>
            </div>
          </form>
        )}
      </CardContent>
      <UnsavedChangesGuard when={isDirty} allowRef={allowLeaveRef} />
    </Card>
  );
}
