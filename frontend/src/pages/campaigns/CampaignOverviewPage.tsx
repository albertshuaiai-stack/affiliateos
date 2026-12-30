import { useState } from 'react';
import { Link } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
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
    resolver: zodResolver(campaignUpdateSchema),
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
      toast.success('已保存。');
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
        setSubmitError(`${error.message}（已刷新详情，请核对当前状态）`);
      } else {
        setSubmitError(isApiError(error) ? error.message : '保存失败，请稍后重试');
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
            <h2 className="text-base font-semibold">基本信息</h2>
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
              <dt className="text-xs text-muted-foreground">Offer 国家 / 允许域名</dt>
              <dd>
                {offer ? (
                  <>
                    <span>
                      {offer.countries.length > 0 ? offer.countries.join(', ') : '未限制'}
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
              <dt className="text-xs text-muted-foreground">流量源</dt>
              <dd>{campaign.trafficSourceCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Country</dt>
              <dd>{campaign.country}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">语言</dt>
              <dd>{textOrDash(campaign.language)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Daily Budget</dt>
              <dd>{formatBudget(campaign.dailyBudget, campaign.budgetCurrency)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">投放目标</dt>
              <dd>{formatTarget(campaign.targetType, campaign.targetValue)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">开始日期</dt>
              <dd>{textOrDash(campaign.startDate)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">结束日期</dt>
              <dd>{textOrDash(campaign.endDate)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">autoTagging</dt>
              <dd>{campaign.autoTagging ? 'true' : 'false'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">标签</dt>
              <dd>{campaign.tags.length > 0 ? campaignTagsText(campaign.tags) : '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">创建 / 更新</dt>
              <dd>
                {formatDateTime(campaign.createdAt)} / {formatDateTime(campaign.updatedAt)}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">描述</dt>
              <dd className="whitespace-pre-line">{textOrDash(campaign.description)}</dd>
            </div>
          </CardGrid>
          <p className="mt-4 text-xs text-muted-foreground">
            状态历史：当前状态见页首；状态变更由系统审计记录。
          </p>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">编辑 Campaign</h2>
          </CardTitle>
          <p className="text-sm text-muted-foreground">
            保存时只更新改动的内容（名称 / 描述 / 预算 / 目标 / 日期）；标签为整包替换；留空的预算 /
            日期保持原值。
          </p>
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
                <Label htmlFor="ce-name">Campaign 名称</Label>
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
                <Label htmlFor="ce-language-readonly">语言（创建后不可改）</Label>
                <Input
                  id="ce-language-readonly"
                  disabled
                  value={campaign.language ?? ''}
                  readOnly
                />
              </div>
              <div className="space-y-1.5 sm:col-span-2">
                <Label htmlFor="ce-description">描述</Label>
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
                <Label htmlFor="ce-currency">预算币种</Label>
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
                <Label htmlFor="ce-start-date">开始日期</Label>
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
                <Label htmlFor="ce-end-date">结束日期</Label>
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
                <Label htmlFor="ce-tags">标签（整包替换；逗号/空格分隔，最多 20 个）</Label>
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
                  保存
                </Button>
                {!isDirty ? <span className="text-xs text-muted-foreground">无变更</span> : null}
              </div>
            </form>
          ) : (
            <p className="text-sm text-muted-foreground">
              {canManage
                ? `当前状态（${statusLabel(campaign.status)}）不可编辑：仅草稿 / 启用中 / 已暂停可编辑。`
                : '只读：你没有修改权限，不能编辑该 Campaign。'}
            </p>
          )}
        </CardContent>
      </Card>
      <UnsavedChangesGuard when={isDirty} />
    </div>
  );
}
