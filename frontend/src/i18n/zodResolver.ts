import { zodResolver } from '@hookform/resolvers/zod';
import type { FieldValues, Resolver } from 'react-hook-form';
import type { ZodType } from 'zod';
import { translateValidationMessage } from './validate';

/**
 * zodResolver 的 i18n 包装（i18n v1.4）：校验消息 zh 源（schemas 不变），
 * 校验完成后按当前语言翻译（zh 原样；en 走 translateValidationMessage 规则/精确表）。
 * 在 resolver 调用时读取当前语言 → 同页切换语言后下一次校验即生效。
 */
function mapErrors(errors: unknown): unknown {
  if (Array.isArray(errors)) return errors.map(mapErrors);
  if (errors && typeof errors === 'object') {
    const obj = errors as Record<string, unknown>;
    if (typeof obj.message === 'string' && typeof obj.type === 'string') {
      return { ...obj, message: translateValidationMessage(obj.message) };
    }
    const out: Record<string, unknown> = {};
    for (const [key, value] of Object.entries(obj)) {
      out[key] = mapErrors(value);
    }
    return out;
  }
  return errors;
}

export function localizedZodResolver<T extends FieldValues>(schema: ZodType<T>): Resolver<T> {
  const base = zodResolver(schema as never) as Resolver<T>;
  const wrapped = (values: T, context: unknown, options: unknown) => {
    const result = base(values, context as never, options as never);
    const fix = (resolved: unknown) => {
      const r = resolved as { errors?: unknown } & Record<string, unknown>;
      return { ...r, errors: mapErrors(r.errors ?? {}) };
    };
    return result instanceof Promise ? result.then(fix) : fix(result);
  };
  return wrapped as unknown as Resolver<T>;
}
