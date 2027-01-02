import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { useForm, useFieldArray } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useQueryClient } from '@tanstack/react-query';
import { createCommissionRule, updateCommissionRule, type CommissionRule } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { RULE_TYPES, ruleTypeLabel } from './options';
import { buildRulePayload, toRuleFormValues } from './payloads';
import { commissionRuleSchema, type CommissionRuleValues } from './schemas';
import { queryKeys } from '@/lib/queryKeys';

interface RuleFormProps {
  workspaceId: string;
  offerId: string;
  /** 传入时为编辑（PUT /commission-rules/{ruleId}）；否则创建（POST /offers/{offerId}/commission-rules） */
  ruleId?: string;
  defaultValues: CommissionRuleValues;
  submitLabel: string;
  onSaved?: (rule: CommissionRule) => void;
  onCancel?: () => void;
}

function messageOf(error: unknown): string | null {
  if (!error || typeof error !== 'object') return null;
  const message = (error as { message?: unknown }).message;
  return typeof message === 'string' && message.length > 0 ? message : null;
}

type TierErrors = Array<
  Partial<Record<'fromAmount' | 'toAmount' | 'rate', { message?: string }>> | undefined
>;

/**
 * 佣金规则表单（创建 + 编辑共用；含 tiers 阶梯动态行）：
 * 类型/费率/币种/生效期间 + 阶梯（仅 TIERED_PERCENTAGE；1–20 档、连续不重叠）。
 * 金额/费率按字符串提交（不做前端浮点运算）。
 */
export function RuleForm({
  workspaceId,
  offerId,
  ruleId,
  defaultValues,
  submitLabel,
  onSaved,
  onCancel,
}: RuleFormProps) {
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    watch,
    setValue,
    control,
    formState: { errors },
  } = useForm<CommissionRuleValues>({
    resolver: localizedZodResolver(commissionRuleSchema),
    defaultValues,
  });
  const { fields, append, remove, replace } = useFieldArray({ control, name: 'tiers' });
  const ruleType = watch('ruleType');
  const tiered = ruleType === 'TIERED_PERCENTAGE';
  const tierErrors = (Array.isArray(errors.tiers) ? errors.tiers : []) as TierErrors;
  const tiersGroupError = Array.isArray(errors.tiers) ? null : messageOf(errors.tiers);

  function handleTypeChange(next: CommissionRuleValues['ruleType']): void {
    setValue('ruleType', next);
    if (next === 'TIERED_PERCENTAGE') {
      setValue('rate', '');
      if (fields.length === 0) append({ fromAmount: '', toAmount: '', rate: '' });
    } else {
      replace([]);
    }
  }

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      const payload = buildRulePayload(values);
      const saved = ruleId
        ? await updateCommissionRule(workspaceId, ruleId, payload)
        : await createCommissionRule(workspaceId, offerId, payload);
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      if (ruleId) {
        reset(toRuleFormValues(saved));
        toast.success(t('affiliate.offer.saved'));
      } else {
        reset(defaultValues);
        toast.success(t('affiliate.ruleForm.created', { type: ruleTypeLabel(saved.ruleType) }));
      }
      onSaved?.(saved);
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : t('affiliate.common.saveFailed'));
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <form
      onSubmit={(event) => {
        void onSubmit(event);
      }}
      className="space-y-4"
      noValidate
    >
      <div className="grid gap-4 sm:grid-cols-3">
        <div className="space-y-1.5">
          <Label htmlFor="rule-type">{t('affiliate.ruleForm.type')}</Label>
          <Select
            id="rule-type"
            value={ruleType}
            onChange={(event) =>
              handleTypeChange(event.target.value as CommissionRuleValues['ruleType'])
            }
          >
            {RULE_TYPES.map((type) => (
              <option key={type} value={type}>
                {ruleTypeLabel(type)}（{type}）
              </option>
            ))}
          </Select>
        </div>
        {tiered ? null : (
          <div className="space-y-1.5">
            <Label htmlFor="rule-rate">
              {ruleType === 'PERCENTAGE'
                ? t('affiliate.ruleForm.ratePercent')
                : t('affiliate.ruleForm.rateFixed')}
            </Label>
            <Input
              id="rule-rate"
              inputMode="decimal"
              placeholder={
                ruleType === 'PERCENTAGE'
                  ? t('affiliate.ruleForm.ratePercentPlaceholder')
                  : t('affiliate.ruleForm.rateFixedPlaceholder')
              }
              aria-invalid={errors.rate ? true : undefined}
              aria-describedby={errors.rate ? 'rule-rate-error' : undefined}
              {...register('rate')}
            />
            {errors.rate ? (
              <p id="rule-rate-error" role="alert" className="text-xs text-destructive">
                {errors.rate.message}
              </p>
            ) : null}
          </div>
        )}
        <div className="space-y-1.5">
          <Label htmlFor="rule-currency">{t('affiliate.ruleForm.currency')}</Label>
          <Input
            id="rule-currency"
            maxLength={3}
            placeholder="USD"
            aria-invalid={errors.currency ? true : undefined}
            aria-describedby={errors.currency ? 'rule-currency-error' : undefined}
            {...register('currency')}
          />
          {errors.currency ? (
            <p id="rule-currency-error" role="alert" className="text-xs text-destructive">
              {errors.currency.message}
            </p>
          ) : null}
        </div>
        <div className="space-y-1.5">
          <Label htmlFor="rule-effective-from">{t('affiliate.rule.field.effectiveFrom')}</Label>
          <Input
            id="rule-effective-from"
            type="date"
            aria-invalid={errors.effectiveFrom ? true : undefined}
            aria-describedby={errors.effectiveFrom ? 'rule-effective-from-error' : undefined}
            {...register('effectiveFrom')}
          />
          {errors.effectiveFrom ? (
            <p id="rule-effective-from-error" role="alert" className="text-xs text-destructive">
              {errors.effectiveFrom.message}
            </p>
          ) : null}
        </div>
        <div className="space-y-1.5">
          <Label htmlFor="rule-effective-to">{t('affiliate.ruleForm.effectiveToOptional')}</Label>
          <Input
            id="rule-effective-to"
            type="date"
            aria-invalid={errors.effectiveTo ? true : undefined}
            aria-describedby={errors.effectiveTo ? 'rule-effective-to-error' : undefined}
            {...register('effectiveTo')}
          />
          {errors.effectiveTo ? (
            <p id="rule-effective-to-error" role="alert" className="text-xs text-destructive">
              {errors.effectiveTo.message}
            </p>
          ) : null}
        </div>
      </div>

      {tiered ? (
        <div className="space-y-2 rounded-md border p-3">
          <div className="flex items-center justify-between">
            <p className="text-sm font-medium">{t('affiliate.ruleForm.tiersDesc')}</p>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={fields.length >= 20}
              onClick={() => append({ fromAmount: '', toAmount: '', rate: '' })}
            >
              {t('affiliate.ruleForm.addTier')}
            </Button>
          </div>
          {fields.map((field, index) => {
            const rowErrors = tierErrors[index] ?? {};
            const rowMessages = [
              rowErrors.fromAmount?.message,
              rowErrors.toAmount?.message,
              rowErrors.rate?.message,
            ].filter((message): message is string => Boolean(message));
            return (
              <div key={field.id} className="space-y-1">
                <div className="flex flex-wrap items-end gap-2">
                  <div className="w-36 space-y-1">
                    <Label htmlFor={`rule-tier-from-${index}`}>
                      {t('affiliate.ruleForm.tierFrom', { n: index + 1 })}
                    </Label>
                    <Input
                      id={`rule-tier-from-${index}`}
                      inputMode="decimal"
                      placeholder="≥ 0"
                      {...register(`tiers.${index}.fromAmount`)}
                    />
                  </div>
                  <div className="w-36 space-y-1">
                    <Label htmlFor={`rule-tier-to-${index}`}>
                      {t('affiliate.ruleForm.tierTo', { n: index + 1 })}
                    </Label>
                    <Input
                      id={`rule-tier-to-${index}`}
                      inputMode="decimal"
                      placeholder={t('affiliate.ruleForm.tierToPlaceholder')}
                      {...register(`tiers.${index}.toAmount`)}
                    />
                  </div>
                  <div className="w-32 space-y-1">
                    <Label htmlFor={`rule-tier-rate-${index}`}>
                      {t('affiliate.ruleForm.tierRate', { n: index + 1 })}
                    </Label>
                    <Input
                      id={`rule-tier-rate-${index}`}
                      inputMode="decimal"
                      placeholder="(0, 100]"
                      {...register(`tiers.${index}.rate`)}
                    />
                  </div>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    aria-label={t('affiliate.ruleForm.removeTierAria', { n: index + 1 })}
                    onClick={() => remove(index)}
                  >
                    {t('affiliate.accountDetail.remove')}
                  </Button>
                </div>
                {rowMessages.length > 0 ? (
                  <p role="alert" className="text-xs text-destructive">
                    {rowMessages.join(t('affiliate.ruleForm.join'))}
                  </p>
                ) : null}
              </div>
            );
          })}
          {tiersGroupError ? (
            <p role="alert" className="text-xs text-destructive">
              {tiersGroupError}
            </p>
          ) : null}
          {tierErrors.length === 0 && !tiersGroupError && fields.length === 0 ? (
            <p className="text-xs text-muted-foreground">{t('affiliate.ruleForm.tiersMin')}</p>
          ) : null}
        </div>
      ) : null}

      {submitError ? (
        <p
          role="alert"
          className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
        >
          {submitError}
        </p>
      ) : null}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" loading={submitting}>
          {submitLabel}
        </Button>
        {onCancel ? (
          <Button type="button" variant="outline" onClick={onCancel} disabled={submitting}>
            {t('affiliate.common.cancel')}
          </Button>
        ) : null}
      </div>
    </form>
  );
}
