import { getCurrentLocale, tFor } from '@/i18n';
export interface CredentialRow {
  key: string;
  value: string;
}

export type CredentialPayloadResult =
  { ok: true; payload: Record<string, string> } | { ok: false; error: string };

/**
 * 凭证写-only 表单的载荷校验（镜像后端 NetworkAccountCredentialService 载荷限制）：
 * JSON object、≤32 个键、键名 ≤64、值 ≤4096、非空；值一律按字符串提交（后端允许 string/number/boolean）。
 * 空行（键与值都为空）忽略；凭证值不进入日志/存储/回显。
 */
export function buildCredentialsPayload(rows: CredentialRow[]): CredentialPayloadResult {
  const payload: Record<string, string> = {};
  let count = 0;
  for (const row of rows) {
    const key = row.key.trim();
    const value = row.value;
    if (key === '' && value === '') continue;
    if (key === '') return { ok: false, error: tFor(getCurrentLocale(), 'cred.nameEmpty') };
    if (value === '')
      return { ok: false, error: tFor(getCurrentLocale(), 'cred.valueEmpty', { key }) };
    if (key.length > 64) return { ok: false, error: tFor(getCurrentLocale(), 'cred.nameTooLong') };
    if (value.length > 4096)
      return { ok: false, error: tFor(getCurrentLocale(), 'cred.valueTooLong', { key }) };
    if (Object.prototype.hasOwnProperty.call(payload, key)) {
      return { ok: false, error: tFor(getCurrentLocale(), 'cred.duplicate', { key }) };
    }
    payload[key] = value;
    count += 1;
  }
  if (count === 0) return { ok: false, error: tFor(getCurrentLocale(), 'cred.minFields') };
  if (count > 32) return { ok: false, error: tFor(getCurrentLocale(), 'cred.maxFields') };
  return { ok: true, payload };
}
